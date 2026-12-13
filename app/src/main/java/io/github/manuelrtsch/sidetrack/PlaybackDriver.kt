package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.playback.PlaybackEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * What plays next, and when the screen believes the player: the queue's lifecycle — starting an
 * item on the service, reacting to the player's events, ending a track (repeat, autoplay, end of
 * queue) and the transport commands that drive all of it.
 *
 * It owns no UI state: writes go through [effects] and position claims through [clock]. The
 * machinery lives in the collaborators it is built from — [PlaybackLauncher] is the app-player
 * seam, [PlaybackSeeks] bundles every seek, [PlaybackAdvance] moves the queue, [PlaybackAutoplay]
 * fills it when it runs out, [PlaybackRefusals] decides what the service's "no" costs, and
 * [QueueReplaceOffer] keeps the outgoing queue — so each rule can be read on its own.
 */
internal class PlaybackDriver(
    private val store: UiStateStore,
    private val clock: PlaybackClock,
    private val transport: TransportState,
    private val effects: PlaybackEffects,
    private val notifier: Notifier,
    private val queue: QueueRepository,
    private val session: ServiceRuntime?,
    private val catalog: MediaCatalog,
    private val ensureTrackSaved: (Track) -> Unit,
    private val scope: CoroutineScope
) {

    /** The one reload each attempt gets when the service refuses its item; see [onPlaybackUnavailable]. */
    private val unavailableRetries = UnavailableRetries()

    /** The outgoing queue a page Play replaced, and the offer to take it back. */
    private val offer = QueueReplaceOffer(store, clock, effects, queue)

    private val seeks: PlaybackSeeks =
        PlaybackSeeks(store, clock, effects, session, scope) { item, at ->
            startRemote(item, at, resuming = at > 0L)
        }

    private val launcher: PlaybackLauncher = PlaybackLauncher(
        store,
        clock,
        transport,
        effects,
        queue,
        session,
        scope,
        unavailableRetries,
        cancelPendingSeeks = { seeks.cancel() }
    )

    private val advance: PlaybackAdvance = PlaybackAdvance(
        store,
        clock,
        transport,
        effects,
        notifier,
        queue,
        session,
        offer,
        seeks,
        launcher
    ) { item -> autoplay.similar(item) }

    private val autoplay: PlaybackAutoplay =
        PlaybackAutoplay(store, catalog, queue, effects, session, scope) {
            advance.advance(auto = true, forceContextLoop = false)
        }

    private val refusals: PlaybackRefusals =
        PlaybackRefusals(store, session, effects, unavailableRetries, launcher) {
            advance.advance(auto = true, forceContextLoop = false, refused = true)
        }

    private val events = PlaybackEvents(
        clock = clock,
        transport = transport,
        session = session,
        queue = queue,
        effects = effects,
        store = store,
        onEnded = { advance.onPlaybackEnded() },
        onUnavailable = { transient -> refusals.onPlaybackUnavailable(transient) },
        onStarted = {
            unavailableRetries.reset()
            refusals.reset()
        }
    )

    /**
     * Play from here: the page's Play tile. Like [playShuffled] it replaces what is queued.
     * [origin] is the collection page it came from; see `QueueRepository.play`.
     */
    fun play(items: List<MediaItem>, index: Int, origin: MediaKey? = null) {
        if (index !in items.indices) return
        val item = items[index]
        if (!readyToPlay(item)) return
        if (store.value.current?.id == item.id) {
            if (!store.value.isPlaying) togglePlayPause()
            store.update { it.copy(notice = null) }
            return
        }
        val before = queue.snapshot
        replaceQueue(before, queue.play(items, index, origin))
    }

    /**
     * Shuffle Play on a page: the queue chooses the row, so the snapshot names the item. It
     * replaces the queue exactly as [play] does, offer included — a shuffle is as easy to take back
     * as a page start.
     */
    fun playShuffled(items: List<MediaItem>, origin: MediaKey? = null) {
        val before = queue.snapshot
        val next = queue.playShuffled(items, origin)
        if (next == before) {
            // Nothing on the page could start, so the refusal is announced rather than swallowed.
            (items.firstOrNull { !it.playable } ?: items.firstOrNull())?.let(::readyToPlay)
            return
        }
        replaceQueue(before, next)
    }

    /**
     * Starts a queue the user did not have before, keeping the outgoing one for a few seconds. A
     * first play has nothing to lose, and neither has a replay, so neither raises the offer.
     */
    private fun replaceQueue(before: QueueRepository.Snapshot, next: QueueRepository.Snapshot) {
        offer.replace(before, next) { snapshot, item, offered ->
            beginPlayback(snapshot, item, notify = !offered)
        }
    }

    /** Withdraws the queue-replaced offer without putting anything back. */
    fun discardQueueReplaceOffer() = offer.discard()

    /** Puts back the queue the last page Play replaced; see [QueueReplaceOffer.undo]. */
    fun undoQueueReplaced() = offer.undo { item, positionMs ->
        startRemote(item, positionMs, resuming = positionMs > 0L)
    }

    /**
     * The catalog decides this, before any transport is involved, so the refusal is logged here:
     * the announcement alone left no trace of which row the user tried to play.
     */
    fun readyToPlay(item: MediaItem): Boolean {
        if (!item.playable) {
            SidetrackDebug.log(
                "play refused: playable=false service=${item.service} id=${item.id} " +
                    "title=${item.title} creator=${item.creator} uri=${item.uri}"
            )
            notifier.say(UiText.of(R.string.notice_not_on_account))
            return false
        }
        return true
    }

    fun beginPlayback(snapshot: QueueRepository.Snapshot, item: MediaItem, notify: Boolean = true) {
        if (item is Track) ensureTrackSaved(item)
        val resume = effects.itemStartPosition(item)
        effects.applyQueue(snapshot, positionMs = resume, playing = true)
        store.update { it.copy(notice = null) }
        if (notify) effects.showNowPlayingNotice(item)
        startRemote(item, resume, resuming = resume > 0L)
    }

    fun togglePlayPause() {
        val s = store.value
        val item = s.current ?: return
        val play = !s.isPlaying
        // The keypad, an on-screen button and the notification action all land here, so this says
        // which way the transport was asked to go without claiming which of the three asked.
        SidetrackDebug.log(
            "transport toggle: ${if (play) "play" else "pause"} from playing=${s.isPlaying}"
        )
        // A paused seek has been delivered by now; let the next event realign the bar again.
        clock.clearSeek()
        effects.recordEpisodeProgress(force = true)
        clock.anchor(clock.value)
        if (play) transport.playing() else transport.paused()
        if (session == null || item.service == ServiceId.Local) return
        scope.launch {
            try {
                // A seek the user made must not be overtaken by this command, or the player would
                // pause — or resume — at an offset the bar is no longer showing.
                seeks.flush()
                if (play && session.playback.current == null) {
                    // A restored queue outlives the native player: start the item from the offset it
                    // stopped at instead of resuming a source that no longer exists.
                    val resume = effects.savedPositionFor(item)
                    startRemote(item, resume, resuming = resume > 0L)
                } else if (play) {
                    if (!session.resume()) {
                        transport.paused()
                        return@launch
                    }
                } else {
                    session.pause()
                }
                session.playback.updateState(play, clock.value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                transport.failed(session.playbackNotice(e))
                store.update { it.say(session.playbackNotice(e)) }
            }
        }
    }

    fun next() = advance.next()

    fun previous() = advance.previous()

    fun jumpTo(index: Int) = advance.jumpTo(index)

    /** The tick that carries a playing item to its end, and what the queue does after that. */
    fun tick() = advance.tick()

    /** The service refused the current item; see [PlaybackRefusals] for what a refusal costs. */
    fun onPlaybackUnavailable(transient: Boolean) = refusals.onPlaybackUnavailable(transient)

    /** Seeks to [positionMs], clamped to the item; see [PlaybackSeeks] for the bundling. */
    fun seekTo(positionMs: Long) = seeks.seekTo(positionMs)

    /** Podcast rewind. [seekTo] clamps to the item's duration and never goes below zero. */
    fun skipBack(milliseconds: Long = PODCAST_SKIP_MS) = seeks.skipBack(milliseconds)

    /** Podcast fast-forward. [seekTo] clamps to the item's duration. */
    fun skipForward(milliseconds: Long = PODCAST_SKIP_MS) = seeks.skipForward(milliseconds)

    /** Starts a real service item; see [PlaybackLauncher] for what a refused start costs. */
    fun startRemote(
        item: MediaItem,
        positionMs: Long,
        gapless: Boolean = false,
        resuming: Boolean = false
    ) = launcher.start(item, positionMs, gapless, resuming)

    /** librespot is the source of truth while it plays: position events keep the bar honest. */
    fun handlePlaybackEvent(event: PlaybackEvent) = events.handle(event)

    /** Plays one item on its own, recording [origin] when a page's play button started it. */
    fun playItem(item: MediaItem, origin: MediaKey? = null) = play(listOf(item), 0, origin)

    /**
     * The row tap: plays one item now and keeps the tail the user built with Queue. The item that
     * was playing moves to history, because it did play, so Next carries on with what was lined up
     * and Previous returns to it. Every list row is this gesture — album, playlist, artist, radio,
     * episode; the page's own Play tile is the anchor that takes the page instead ([play]), because
     * a tap on a row asks for that item, not for the page's queue.
     */
    fun playNow(item: MediaItem) {
        if (!readyToPlay(item)) return
        offer.discard()
        if (store.value.current?.id == item.id) {
            if (!store.value.isPlaying) togglePlayPause()
            store.update { it.copy(notice = null) }
            return
        }
        beginPlayback(queue.playNow(item), item)
    }

    fun playEpisode(episode: Episode, origin: MediaKey? = null) = playItem(episode, origin)

    /**
     * Adds the pages behind a collection that is already playing: the page on screen starts the
     * queue immediately, so a long playlist does not spin before its first note and one failing
     * page cannot stop playback. [QueueRepository.extendContext] drops a load that lands too late.
     */
    fun extendCollection(page: List<MediaItem>, complete: List<MediaItem>) {
        val before = queue.snapshot
        val after = queue.extendContext(page, complete)
        if (after != before) effects.applyQueue(after, syncNowPlaying = false)
    }

    /** Adopts the process-wide player and queue after the Sidetrack screen was recreated. */
    fun restore() = launcher.restore()
}
