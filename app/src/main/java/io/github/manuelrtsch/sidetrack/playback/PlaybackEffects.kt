package io.github.manuelrtsch.sidetrack.playback

import android.os.SystemClock
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.EpisodeMetaRepository
import io.github.manuelrtsch.sidetrack.data.EpisodeProgressRepository
import io.github.manuelrtsch.sidetrack.data.HistoryRepository
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ResumePoint
import io.github.manuelrtsch.sidetrack.playback.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * All play paths end here — row tap, transport button, autoplay fill, player event — so the
 * episode offset is saved on the same rule no matter which path left the item.
 */
internal class PlaybackEffects(
    private val store: UiStateStore,
    private val queue: QueueRepository,
    private val history: HistoryRepository,
    private val episodes: EpisodeProgressRepository,
    private val episodeMeta: EpisodeMetaRepository,
    private val clock: PlaybackClock,
    private val transport: TransportState,
    private val playback: () -> PlaybackController?,
    private val resumePoint: () -> ResumePoint?,
    private val scope: CoroutineScope
) {

    private var lastEpisodeProgressAt = 0L
    private var nowPlayingNoticeJob: Job? = null
    private var queueReplacedJob: Job? = null

    fun applyQueue(
        snapshot: QueueRepository.Snapshot,
        positionMs: Long? = null,
        playing: Boolean? = null,
        syncNowPlaying: Boolean = true,
        recordPrevious: Boolean = true
    ) {
        // Leaving an episode is the last chance to save where it stopped, before the new item
        // resets the seek bar to its own offset.
        val previous = store.value.current
        // Recently played lists what the user moved on from, not what is playing now. The
        // outgoing item enters the history only when the queue switches to a different one, so
        // the first row cannot mirror the now-playing section.
        val left = previous?.takeIf { it.id != snapshot.current?.id }
        if (recordPrevious) left?.let { history.record(it, System.currentTimeMillis()) }
        // The item playing now belongs to Now Playing, not Recently played. Replaying one from
        // that list takes its old entry out until the user moves on to something else.
        val droppedCurrent = snapshot.current?.let { history.removeEntry(it) != null } ?: false
        val historyChanged = (recordPrevious && left != null) || droppedCurrent
        if (previous is Episode && (snapshot.current?.id != previous.id || positionMs != null)) {
            episodes.record(previous.id, clock.value, previous.durationMs)
        }
        // Notes are not part of the queue file; keep them next to the episode that is playing so a
        // restored session can still offer them without another request.
        (snapshot.current as? Episode)?.let(episodeMeta::remember)
        if (snapshot.current?.id != previous?.id) clock.clearSeek()
        if (positionMs != null) {
            clock.clearSeek()
            clock.anchor(positionMs)
            clock.set(positionMs)
        }
        // The queue write states its intent; the transport decides how to spell it (playing,
        // starting, or nothing at all when the write is not about playback).
        transport.intent(playing)
        store.update {
            it.copy(
                current = snapshot.current,
                upcoming = snapshot.upcoming,
                history = snapshot.history,
                shuffle = snapshot.shuffle,
                repeat = snapshot.repeat,
                origin = snapshot.origin,
                recent = if (historyChanged) history.items() else it.recent
            )
        }
        // Lock-screen and external controllers read the queue from the session. Previous items
        // come first so the active id still points at the item playing now.
        playback()?.setSessionQueue(
            snapshot.history.reversed() + listOfNotNull(snapshot.current) + snapshot.upcoming,
            snapshot.current
        )
        if (syncNowPlaying) {
            playback()?.setNowPlaying(snapshot.current, positionMs ?: clock.value)
        }
    }

    /** Cancels the now-playing confirmation, e.g. when the user leaves its screen. */
    fun dismissNowPlayingNotice() {
        nowPlayingNoticeJob?.cancel()
        store.update { it.copy(nowPlayingNotice = null) }
    }

    /**
     * The history rows the screen shows, newest first. The item playing now is not one of them;
     * [excluding] is passed explicitly while restoring, before the store holds the restored
     * item.
     */
    fun recentItems(excluding: MediaItem? = store.value.current): List<MediaItem> {
        if (excluding != null) history.remove(excluding)
        return history.items()
    }

    /** Episode offsets are saved every few seconds while playing, and immediately on pauses/seeks. */
    fun recordEpisodeProgress(force: Boolean = false) {
        val current = store.value.current as? Episode ?: return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastEpisodeProgressAt < EPISODE_PROGRESS_INTERVAL_MS) return
        lastEpisodeProgressAt = now
        episodes.record(current.id, clock.value, current.durationMs)
    }

    /** The offset a restored item was stopped at. Tracks still use the single-session resume point. */
    fun savedPositionFor(item: MediaItem): Long = when (item) {
        is Episode -> episodes.resumePosition(item.id)
        else -> resumePoint()?.takeIf { it.key == item.key }?.positionMs ?: 0L
    }

    fun markEpisodeFinished(item: MediaItem) {
        if (item !is Episode) return
        episodes.record(item.id, item.durationMs, item.durationMs, completed = true)
    }

    /**
     * Shows the now-playing confirmation for a few seconds. The timer lives here rather than in
     * the action bar so the state is cleared even if the user navigates to a screen that does not
     * render the confirmation.
     */
    fun showNowPlayingNotice(item: MediaItem) {
        nowPlayingNoticeJob?.cancel()
        store.update { it.copy(nowPlayingNotice = item) }
        nowPlayingNoticeJob = scope.launch {
            delay(NOW_PLAYING_NOTICE_MS)
            store.update {
                if (it.nowPlayingNotice?.id == item.id) it.copy(nowPlayingNotice = null) else it
            }
        }
    }

    /**
     * Offers the queue the last page Play replaced for a few seconds. The timer lives here
     * because the bar is not rendered on every screen, so the offer expires even while the user is
     * elsewhere; [onExpire] drops the offered queue so a stale snapshot cannot be restored.
     */
    fun showQueueReplaced(onExpire: () -> Unit) {
        queueReplacedJob?.cancel()
        // One message owns the bar, and the queue that can still be recovered is the one that
        // matters: the confirmation would push it out for four of its eight seconds.
        dismissNowPlayingNotice()
        store.update { it.copy(queueReplaced = true) }
        queueReplacedJob = scope.launch {
            delay(QUEUE_REPLACED_UNDO_MS)
            store.update { if (it.queueReplaced) it.copy(queueReplaced = false) else it }
            onExpire()
        }
    }

    /** Drops the offer, e.g. because something else started playing. */
    fun dismissQueueReplaced() {
        queueReplacedJob?.cancel()
        queueReplacedJob = null
        store.update { if (it.queueReplaced) it.copy(queueReplaced = false) else it }
    }

    fun stopAtQueueEnd(notice: UiText? = null, rewind: Boolean = true) {
        // The native player is parked at the end of the item. Left playing, the drain keeps
        // polling an empty source until the stall watchdog fires and reloads the finished track;
        // left at its duration, the next play ends again immediately. Pause it and rewind, unless
        // the item was refused: librespot is still in Loading after a failed load, and a seek
        // there restarts that same load, turning one refusal into an endless retry loop.
        playback()?.let { controller ->
            SidetrackDebug.log("stopAtQueueEnd: pausing at the end of the item")
            controller.updatePosition(0L)
            // Keeps a sleep fade's silent tail rather than restoring unity under the last buffer.
            controller.pauseAtQueueEnd()
            if (rewind) controller.requestSeek(0L)
        }
        clock.set(0L)
        transport.idle()
        if (notice != null) store.update { it.say(notice) }
    }

    /** The offset this item should start at when it becomes current. */
    fun itemStartPosition(item: MediaItem): Long =
        (item as? Episode)?.let { episodes.resumePosition(it.id) } ?: 0L
}
