package io.github.manuelrtsch.sidetrack.data

import androidx.core.util.AtomicFile
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.ignoreFailure
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a local podcast resume point needs to know about one episode. */
data class EpisodeProgress(
    val episodeId: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long,
    val completed: Boolean,
    val service: ServiceId = ServiceId.Local
) {
    /** How much of the episode is behind the listener, clamped for the row's progress line. */
    fun fraction(): Float {
        if (completed) return 1f
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    }
}

/** An episode resumes from its saved offset only after this much progress. */
const val EPISODE_MIN_RESUME_MS = 5_000L

/** Persists podcast progress by episode id. */
interface EpisodeProgressStore {
    fun read(): Map<String, EpisodeProgress>
    fun write(entries: Map<String, EpisodeProgress>)
}

/**
 * Local-only episode progress. It is deliberately separate from the single-session resume file:
 * a show can remember where several episodes were left off, and finishing an episode can clear
 * its resume point without touching anything else.
 */
class EpisodeProgressRepository(
    private val load: () -> Map<String, EpisodeProgress> = { emptyMap() },
    private val save: (Map<String, EpisodeProgress>) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * Where [save] runs. Null writes inline, which keeps tests deterministic; the app hands in a
     * background scope so a five-second checkpoint never touches the main thread.
     */
    saveScope: CoroutineScope? = null
) {
    private var entries: Map<String, EpisodeProgress> =
        prune(runCatching(load).getOrDefault(emptyMap()))
    private val _progress = MutableStateFlow(displayOf(entries))
    val progress: StateFlow<Map<String, EpisodeProgress>> = _progress.asStateFlow()
    private val saver = saveScope?.let { scope ->
        ConflatedSaver<Map<String, EpisodeProgress>>(scope) { next -> save(next) }
    }

    fun get(episodeId: String): EpisodeProgress? = entries[episodeId]

    /**
     * Records a playback position. Episodes are considered finished when they are within half a
     * minute of the end, which skips outro credits without making short episodes finish instantly.
     */
    fun record(
        episodeId: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean? = null,
        service: ServiceId = ServiceId.Local
    ) {
        if (episodeId.isEmpty()) return
        val duration = durationMs.coerceAtLeast(0L)
        val position = if (duration >
            0L
        ) {
            positionMs.coerceIn(0L, duration)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        val finished = completed ?: isComplete(position, duration)
        val previous = entries[episodeId]
        if (previous == null && position == 0L && !finished) return
        if (
            previous != null &&
            previous.positionMs == position &&
            previous.durationMs == duration &&
            previous.completed == finished
        ) {
            return
        }
        commit(
            entries +
                (
                    episodeId to
                        EpisodeProgress(episodeId, position, duration, now(), finished, service)
                    )
        )
    }

    /** The offset playback should start at, or zero when there is nothing useful to resume. */
    fun resumePosition(episodeId: String): Long {
        val entry = entries[episodeId] ?: return 0L
        if (entry.completed) return 0L
        return entry.positionMs.takeIf { it >= EPISODE_MIN_RESUME_MS } ?: 0L
    }

    fun isComplete(episodeId: String): Boolean = entries[episodeId]?.completed == true

    fun clear(episodeId: String) {
        if (episodeId !in entries) return
        commit(entries - episodeId)
    }

    fun clearAll() {
        if (entries.isEmpty()) return
        commit(emptyMap())
    }

    private fun isComplete(positionMs: Long, durationMs: Long): Boolean {
        if (positionMs <= 0L || durationMs <= 0L) return false
        val threshold = maxOf(durationMs - COMPLETION_SLACK_MS, durationMs * 95L / 100L)
        return positionMs >= threshold
    }

    private fun commit(next: Map<String, EpisodeProgress>) {
        entries = prune(next)
        // The UI only prints whole minutes and draws a 4 dp line, so publishing an entry for every
        // five-second tick would recompose the show page for a change nobody can see.
        val displayed = displayOf(entries)
        if (displayed != _progress.value) _progress.value = displayed
        val snapshot = entries
        if (saver != null) saver.submit(snapshot) else ignoreFailure { save(snapshot) }
    }

    /** Keeps the newest [PROGRESS_CACHE_MAX_ENTRIES] episodes so the file and the map stay bounded. */
    private fun prune(entries: Map<String, EpisodeProgress>): Map<String, EpisodeProgress> {
        if (entries.size <= PROGRESS_CACHE_MAX_ENTRIES) return entries
        return entries.values
            .sortedByDescending { it.updatedAtMs }
            .take(PROGRESS_CACHE_MAX_ENTRIES)
            .associateByTo(LinkedHashMap(PROGRESS_CACHE_MAX_ENTRIES * 2)) { it.episodeId }
    }

    /** The map the UI reads: positions rounded to the display step, completed at the end. */
    private fun displayOf(entries: Map<String, EpisodeProgress>): Map<String, EpisodeProgress> {
        if (entries.isEmpty()) return entries
        return entries.mapValues { (_, entry) ->
            val position = if (entry.completed) {
                entry.durationMs
            } else {
                entry.positionMs / DISPLAY_STEP_MS * DISPLAY_STEP_MS
            }
            if (position == entry.positionMs) entry else entry.copy(positionMs = position)
        }
    }

    private companion object {
        const val COMPLETION_SLACK_MS = 30_000L

        /** Progress records are small, so more fit in memory than the metadata cache. */
        const val PROGRESS_CACHE_MAX_ENTRIES = 500

        /** How much the published progress may move before the UI is told about it. */
        const val DISPLAY_STEP_MS = 15_000L
    }
}

/** Binary progress file, replaced atomically like the queue, history and resume stores. */
class FileEpisodeProgressStore(file: File) : EpisodeProgressStore {
    private val file = AtomicFile(file)

    override fun read(): Map<String, EpisodeProgress> =
        EpisodeFileFrame.read(file, MAGIC, EpisodeFileFrame.MAX_ENTRIES, "episode progress") {
                input,
                service,
                id
            ->
            EpisodeProgress(
                episodeId = id,
                positionMs = input.readLong().coerceAtLeast(0L),
                durationMs = input.readLong().coerceAtLeast(0L),
                updatedAtMs = input.readLong(),
                completed = input.readBoolean(),
                service = service
            )
        }

    override fun write(entries: Map<String, EpisodeProgress>) = EpisodeFileFrame.write(
        file = file,
        magic = MAGIC,
        maxEntries = EpisodeFileFrame.MAX_ENTRIES,
        entries = entries,
        id = EpisodeProgress::episodeId,
        service = EpisodeProgress::service,
        updatedAt = EpisodeProgress::updatedAtMs,
        body = { data, entry ->
            data.writeLong(entry.positionMs)
            data.writeLong(entry.durationMs)
            data.writeLong(entry.updatedAtMs)
            data.writeBoolean(entry.completed)
        }
    )

    private companion object {
        const val MAGIC = 0x534B5450 // "SKTP"
    }
}
