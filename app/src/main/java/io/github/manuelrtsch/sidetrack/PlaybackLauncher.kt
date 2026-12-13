package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.playbackEntitled
import io.github.manuelrtsch.sidetrack.data.reconnectPlayback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The seam between the app and the player: starting an item on the service — the one command every
 * path that wants sound funnels through — adopting the process-wide player when a screen is
 * recreated, and what a refused start costs.
 *
 * Nothing is audible until the play call returns or a player event says so, so a start also arms
 * the watch that keeps the now-playing UI from claiming to play forever. A start the service
 * refuses buys one reload on a rebuilt connection ([reconnectPlayback]), spent from the same
 * [UnavailableRetries] budget as the refusal path for a running queue, so a session that is dead
 * in every way cannot spend two retries on one item.
 */
internal class PlaybackLauncher(
    private val store: UiStateStore,
    private val clock: PlaybackClock,
    private val transport: TransportState,
    private val effects: PlaybackEffects,
    private val queue: QueueRepository,
    private val session: ServiceRuntime?,
    private val scope: CoroutineScope,
    private val retries: UnavailableRetries,
    private val cancelPendingSeeks: () -> Unit
) {

    private val service: ServiceId get() = session?.service ?: ServiceId.Local

    /** Starts a real service item; local test fixtures have no URI and keep the local simulation. */
    fun start(
        item: MediaItem,
        positionMs: Long,
        gapless: Boolean = false,
        resuming: Boolean = false
    ) {
        val session = session ?: return
        // A seek still waiting belongs to the item that is being replaced.
        cancelPendingSeeks()
        if (item.service == ServiceId.Local) return
        SidetrackDebug.log(
            "viewModel.startRemote key=${item.key.encode()} positionMs=$positionMs gapless=$gapless resuming=$resuming"
        )
        armStartWatch(item, positionMs, resuming)
        session.playback.setNowPlaying(item, positionMs)
        scope.launch {
            try {
                session.play(item, positionMs, gapless)
                SidetrackDebug.log("viewModel.startRemote returned")
                if (resuming) releaseResumeHold(item, positionMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SidetrackDebug.log("viewModel.startRemote failed", e)
                clock.endStart()
                startAfterRefusal(item, positionMs, gapless, resuming, e)
            }
        }
    }

    /**
     * The audio runs at [positionMs] once the start call returns, so the seek bar starts from that
     * offset instead of waiting for an event: a reconnecting player replays the previous
     * generation's state — typically 0 — and the bar would stick, then snap back.
     */
    fun releaseResumeHold(item: MediaItem, positionMs: Long) {
        clock.confirmStart(positionMs)
        if (store.value.current?.id == item.id) transport.playing()
    }

    /**
     * Retries a refused item on a rebuilt connection, at the offset it was refused at.
     *
     * The reconnect is what a plain reload was missing: librespot answers a load on a dead access
     * point with the same `Unavailable` it answers a removed track with, and the session is not
     * marked invalid until well after that, so the reload was reliably sent into the dead
     * connection and reliably refused. The stall path next door already rebuilds for that reason;
     * this is the same repair for the same cause.
     *
     * Starting where the item was refused rather than at 0 keeps a mid-track refusal from
     * rewinding the track it is trying to save. The store is read again after the rebuild because
     * a reconnect can take seconds and the user may have chosen something else meanwhile.
     */
    fun reloadAfterRefusal(item: MediaItem) {
        val at = clock.value.coerceIn(0L, item.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
        scope.launch {
            val rebuilt = session?.reconnectPlayback() == true
            if (store.value.current?.id != item.id) return@launch
            SidetrackDebug.log("unavailable: reload after reconnect=$rebuilt at $at")
            start(item, at, resuming = at > 0L)
        }
    }

    /**
     * Nothing is audible until the play call or a player event says so, and a start that does
     * neither must not leave the now-playing UI claiming to play forever.
     */
    private fun armStartWatch(item: MediaItem, positionMs: Long, resuming: Boolean) {
        transport.starting {
            clock.endStart()
            store.update {
                it.copy(nowPlayingNotice = null).say(UiText.of(R.string.notice_start_failed))
            }
        }
        clock.beginStart(positionMs, resumeFor = item.id.takeIf { resuming })
    }

    /**
     * A start the service refused, retried once on a rebuilt connection.
     *
     * The refusal path for a *running* queue rebuilds before it retries; a start used to be the one
     * place a refusal was final. That is the shape the field reports had: pressing play answered
     * `TrackUnavailable` (a dead access point answers exactly like a removed track) or
     * `NotConnected` (a session the gateway believes in with no player behind it), the notice said
     * so, and the app sat on "Couldn't play" with nothing left to try. The rebuild is the same
     * repair: a refused item buys one reload, and this one spends it on a fresh connection.
     *
     * The budget is [retries], shared with the refusal path, so a session that is dead in every way
     * cannot spend two retries on one item.
     */
    private suspend fun startAfterRefusal(
        item: MediaItem,
        positionMs: Long,
        gapless: Boolean,
        resuming: Boolean,
        error: Exception
    ) {
        val refusal = (error as? ServiceException)?.failure
        val key = item.key.encode()
        // Recorded durably: a release build has no log to ask for.
        Diagnostics.note("start refused service=${service.value} id=$key failure=$refusal")
        val retryable =
            refusal == ServiceFailure.TrackUnavailable || refusal == ServiceFailure.NotConnected
        if (!retryable || !retries.claim(key)) {
            reportStartFailure(error)
            return
        }
        val session = session ?: run {
            reportStartFailure(error)
            return
        }
        val rebuilt = session.reconnectPlayback() == true
        SidetrackDebug.log("viewModel.startRemote retrying after reconnect=$rebuilt")
        // The rebuild can take seconds, and the user may have chosen something else meanwhile.
        if (store.value.current?.id != item.id) return
        armStartWatch(item, positionMs, resuming)
        try {
            session.play(item, positionMs, gapless)
            SidetrackDebug.log("viewModel.startRemote retry returned")
            if (resuming) releaseResumeHold(item, positionMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SidetrackDebug.log("viewModel.startRemote retry failed", e)
            clock.endStart()
            reportStartFailure(e)
        }
    }

    private fun reportStartFailure(error: Exception) {
        val notice = startFailureNotice(error)
        transport.failed(notice)
        store.update { it.copy(nowPlayingNotice = null).say(notice) }
    }

    /**
     * A refusal at start that is the account's is not about the track: it says so, as the running
     * path does, instead of blaming an item the user will keep trying to play.
     */
    private fun startFailureNotice(error: Exception): UiText = if (session?.playbackEntitled ==
        false &&
        (error as? ServiceException)?.failure == ServiceFailure.TrackUnavailable
    ) {
        UiText.of(R.string.notice_playback_needs_premium)
    } else {
        session.playbackNotice(error)
    }

    /** Adopts the process-wide player and queue after the Sidetrack screen was recreated. */
    fun restore() {
        val session = session ?: return
        val playback = session.playback
        val snapshot = queue.snapshot
        val current = playback.current ?: snapshot.current
        if (current != null && snapshot.current?.id != current.id) {
            queue.restore(snapshot.copy(current = current))
        }
        val restored = queue.snapshot
        // A closed app leaves the item at the offset it reached; a live player owns its position.
        val resume = current?.let(effects::savedPositionFor) ?: 0L
        val position = if (playback.current != null) playback.position else resume
        clock.anchor(position)
        clock.set(position)
        store.update {
            it.copy(
                current = current,
                upcoming = restored.upcoming,
                history = restored.history,
                shuffle = restored.shuffle,
                repeat = restored.repeat,
                origin = restored.origin,
                transport = if (playback.isActive) Transport.Playing else Transport.Idle,
                recent = effects.recentItems(excluding = current)
            )
        }
    }
}
