package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.RESTART_THRESHOLD_MS
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.playback.POSITION_TICK_MS

/**
 * What plays next: the transport commands that move the queue (Next, Previous, a jump to a row),
 * what a finished track earns — repeat, autoplay, end of queue — the tick that carries a playing
 * item to its end, and the start of whatever the queue decides on.
 *
 * The queue's own rules live in [QueueRepository]; this only asks it to move and starts what comes
 * back, so the two never disagree about which item the bar is on.
 */
internal class PlaybackAdvance(
    private val store: UiStateStore,
    private val clock: PlaybackClock,
    private val transport: TransportState,
    private val effects: PlaybackEffects,
    private val notifier: Notifier,
    private val queue: QueueRepository,
    private val session: ServiceRuntime?,
    private val offer: QueueReplaceOffer,
    private val seeks: PlaybackSeeks,
    private val launcher: PlaybackLauncher,
    /** Autoplay ran the queue out: the catalog's fresh tracks are queued and started through this. */
    private val similar: (MediaItem) -> Unit
) {

    fun next() {
        offer.discard()
        val before = store.value.current
        val snapshot = queue.next(auto = false)
        if (snapshot.current === before) {
            // The repository has nothing to move to, which is the last item of the queue unless
            // repeat is on. Staying silent made a working key look broken; a press on a finished
            // queue is still a request for the next track.
            if (before != null) {
                SidetrackDebug.log("next refused: end of queue id=${before.id}")
                notifier.say(UiText.of(R.string.notice_end_of_queue))
            }
            return
        }
        applyAndStart(snapshot, auto = false)
    }

    fun previous() {
        offer.discard()
        val s = store.value
        if (s.current == null) return
        // A podcast's Previous means the previous episode; rewinding belongs to the
        // [PODCAST_SKIP_MS] controls, so the [RESTART_THRESHOLD_MS] rule does not apply here.
        if (s.current is Episode) {
            val snapshot = queue.previous(0L)
            if (snapshot.current !== s.current) {
                applyAndStart(snapshot, auto = false)
            } else {
                seeks.seekTo(0L)
            }
            return
        }
        if (clock.value > RESTART_THRESHOLD_MS) {
            seeks.rewind()
            return
        }
        val snapshot = queue.previous(clock.value)
        if (snapshot.current !== s.current) {
            applyAndStart(snapshot, auto = false)
        } else {
            seeks.rewind()
        }
    }

    fun jumpTo(index: Int) {
        offer.discard()
        val s = store.value
        val snapshot = queue.jumpTo(index)
        if (snapshot.current !== s.current) {
            applyAndStart(snapshot, auto = false, confirm = true)
        }
    }

    fun onPlaybackEnded() {
        val snapshot = store.value
        val current = snapshot.current ?: return
        effects.markEpisodeFinished(current)
        // The sleep timer wins over repeat and autoplay: this is where the queue must stop.
        if (session?.playback?.consumeEndOfTrackTimer() == true) {
            // The native player is already at the end, so leaving it there makes the drain read the
            // finished track as a stalled connection.
            effects.stopAtQueueEnd()
            return
        }
        if (endOfEpisode(current)) return
        if (snapshot.repeat == RepeatMode.Track) {
            clock.set(0L)
            launcher.start(current, 0L)
        } else {
            advance(auto = true, forceContextLoop = snapshot.repeat == RepeatMode.Context)
        }
    }

    /**
     * Ends a finished episode. Episodes have no shuffle or repeat control, so a mode left over from
     * a song must not rewind the show or loop it: with nothing queued behind, the queue stops.
     */
    private fun endOfEpisode(current: MediaItem): Boolean {
        if (current !is Episode) return false
        advance(auto = true, forceContextLoop = false)
        return true
    }

    fun tick() {
        val s = store.value
        val current = s.current ?: return
        if (!s.isPlaying) return
        val nextPosition = clock.value + POSITION_TICK_MS
        if (nextPosition < current.durationMs) {
            clock.set(nextPosition)
            effects.recordEpisodeProgress()
        } else if (!endOfEpisode(current)) {
            when (s.repeat) {
                RepeatMode.Track -> clock.set(0L)
                RepeatMode.Context -> advance(auto = true, forceContextLoop = true)
                RepeatMode.Off -> advance(auto = true, forceContextLoop = false)
            }
        }
    }

    fun advance(auto: Boolean, forceContextLoop: Boolean, refused: Boolean = false) {
        // Playback moved on by itself, so the replaced queue is no longer what the bar talks about.
        offer.discard()
        val s = store.value
        val current = s.current ?: return
        if (auto && !refused) effects.markEpisodeFinished(current)
        val hasNext = s.upcoming.isNotEmpty()
        if (!hasNext && forceContextLoop) {
            // The list is longer than the queue holds, so it cycles back to its first item.
            applyAndStart(queue.next(auto = true), auto = auto, refused = refused)
            return
        }
        if (!hasNext && !auto) return
        if (!hasNext) {
            if (store.value.autoplay) similar(current) else effects.stopAtQueueEnd()
            return
        }
        val snapshot = queue.next(auto = true)
        if (snapshot.current !== current) {
            applyAndStart(snapshot, auto = auto, refused = refused)
        } else {
            clock.set(0L)
            transport.idle()
        }
    }

    /**
     * Moves the queue to [snapshot] and starts its current item from the offset it earned; a
     * snapshot with nothing to play only restates the queue and parks the bar.
     *
     * [refused] marks a move the service caused by refusing the item: it did not finish, so it is
     * not an episode to file as finished and not a track for the history the user actually played.
     * [confirm] tells the bar the item was chosen deliberately.
     */
    private fun applyAndStart(
        snapshot: QueueRepository.Snapshot,
        auto: Boolean,
        refused: Boolean = false,
        confirm: Boolean = false
    ) {
        val next = snapshot.current
        val resume = next?.let(effects::itemStartPosition) ?: 0L
        effects.applyQueue(
            snapshot,
            positionMs = resume,
            playing = next?.playable == true,
            recordPrevious = !refused
        )
        if (confirm) next?.takeIf { it.playable }?.let(effects::showNowPlayingNotice)
        next?.let {
            launcher.start(
                it,
                resume,
                gapless = auto && store.value.gapless,
                resuming = resume > 0L
            )
        }
    }
}
