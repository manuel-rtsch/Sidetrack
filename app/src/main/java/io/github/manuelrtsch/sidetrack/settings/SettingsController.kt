package io.github.manuelrtsch.sidetrack.settings

import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.HistoryEntry
import io.github.manuelrtsch.sidetrack.data.HistoryRepository
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.cacheSizeBytes
import io.github.manuelrtsch.sidetrack.data.clearAudioCache
import io.github.manuelrtsch.sidetrack.data.setAudioQuality
import io.github.manuelrtsch.sidetrack.data.setGapless
import io.github.manuelrtsch.sidetrack.data.setNormalization
import io.github.manuelrtsch.sidetrack.playback.PlaybackEffects
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Playback preferences, cache housekeeping and the Clear history / Undo pair.
 *
 * These all write through the same screen state and the same active runtime, and Clear history
 * has to keep the removed entries around until the Undo offer expires. Keeping them together
 * means the ViewModel only maps screens to destinations.
 */
internal class SettingsController(
    private val store: UiStateStore,
    private val session: ServiceRuntime?,
    private val history: HistoryRepository,
    private val queue: QueueRepository,
    private val effects: PlaybackEffects,
    private val clearArtworkCache: () -> Unit,
    private val scope: CoroutineScope,
    private val tasks: TaskRegistry
) {

    private var clearedHistory: List<HistoryEntry> = emptyList()

    /** The in-flight size read, so a fast re-open cannot land an older number last. */
    private var cacheSizeJob: Job? = null

    fun setAudioQuality(quality: AudioQuality) {
        if (quality == store.value.audioQuality) return
        store.update { it.copy(audioQuality = quality) }
        session?.setAudioQuality(quality)
    }

    fun toggleNormalization() {
        val enabled = !store.value.normalization
        store.update { it.copy(normalization = enabled) }
        session?.setNormalization(enabled)
    }

    fun toggleGapless() {
        val enabled = !store.value.gapless
        store.update { it.copy(gapless = enabled) }
        session?.setGapless(enabled)
    }

    fun toggleAutoplay() {
        val enabled = !store.value.autoplay
        store.update { it.copy(autoplay = enabled) }
        session?.setAutoplay(enabled)
    }

    fun clearHistory(): Boolean {
        clearedHistory = history.clear()
        val snapshot = queue.clearHistory()
        effects.applyQueue(snapshot, syncNowPlaying = false)
        val cleared = clearedHistory.isNotEmpty()
        // A real clear is confirmed by the Undo offer and the dropping count; an empty list would
        // otherwise look like a dead key.
        store.update {
            if (cleared) {
                it.copy(
                    recent = emptyList()
                )
            } else {
                it.say(UiText.of(R.string.notice_nothing_to_clear))
            }
        }
        return cleared
    }

    /** Puts the last cleared history back, timestamps included, so Undo restores the real order. */
    fun undoClearHistory() {
        if (clearedHistory.isEmpty()) return
        history.restoreAll(clearedHistory)
        clearedHistory = emptyList()
        store.update { it.copy(recent = history.items(), notice = null) }
    }

    /**
     * Both halves touch the cache directory, so they run off the main thread. The row keeps its
     * old number until the refresh lands instead of blocking the frame on a tree walk.
     *
     * The clear is a write like any other: it runs through the registry, so a second press while
     * one is in flight is refused, and a directory that cannot be cleared becomes a notice instead
     * of an uncaught exception. The size is refreshed either way — a failed clear may still have
     * removed some of it, and the row must not keep a number nobody can vouch for.
     */
    fun clearCache() {
        tasks.start(TaskKey.Action(TaskKey.Action.Kind.ClearCache)) {
            try {
                withContext(Dispatchers.IO) { clearArtworkCache() }
                session?.clearAudioCache()
                // Nothing follows: the question named the act, and the row's number falls to zero
                // in front of the user. Only a failure has something new to say.
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.update { it.say(UiText.of(R.string.notice_cache_clear_failed)) }
            } finally {
                refreshCacheSize()
            }
        }
    }

    /** Startup does not read the cache; the Settings screen asks for this when it opens. */
    fun refreshCacheSize() {
        cacheSizeJob?.cancel()
        cacheSizeJob = scope.launch {
            val bytes = session?.cacheSizeBytes() ?: 0L
            store.update { it.copy(cacheSizeBytes = bytes) }
        }
    }
}
