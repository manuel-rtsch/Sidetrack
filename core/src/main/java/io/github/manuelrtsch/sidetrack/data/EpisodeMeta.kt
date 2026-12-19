package io.github.manuelrtsch.sidetrack.data

import androidx.core.util.AtomicFile
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.ignoreFailure
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.CoroutineScope

/**
 * The parts of an episode that the queue file cannot afford to carry.
 *
 * A description is several kilobytes of HTML, and the queue file holds the whole upcoming list,
 * so persisting episodes inside it would turn every track change into a large rewrite. A show's
 * page fetches episode metadata again anyway; this cache only exists so the item restored into
 * Now Playing still knows its notes, its publishing number and its explicit marker.
 */
data class EpisodeMeta(
    val episodeId: String,
    val description: String,
    val episodeNumber: Int?,
    val explicit: Boolean,
    val updatedAtMs: Long,
    val service: ServiceId = ServiceId.Local
)

/** Persists [EpisodeMeta] by episode id. */
interface EpisodeMetaStore {
    fun read(): Map<String, EpisodeMeta>
    fun write(entries: Map<String, EpisodeMeta>)
}

/** A small, bounded, write-behind cache of episode metadata. */
class EpisodeMetaRepository(
    private val load: () -> Map<String, EpisodeMeta> = { emptyMap() },
    private val save: (Map<String, EpisodeMeta>) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    /** Null writes inline; the app passes a background scope so the queue never waits on disk. */
    saveScope: CoroutineScope? = null
) {
    private var entries: Map<String, EpisodeMeta> =
        prune(runCatching(load).getOrDefault(emptyMap()))
    private val saver = saveScope?.let { scope ->
        ConflatedSaver<Map<String, EpisodeMeta>>(scope) { next -> save(next) }
    }

    fun get(episodeId: String): EpisodeMeta? = entries[episodeId]

    /** Remembers an episode the player is showing. Cheap to call on every item change. */
    fun remember(episode: Episode) {
        if (episode.id.isEmpty()) return
        val previous = entries[episode.id]
        if (previous != null &&
            previous.description == episode.description &&
            previous.episodeNumber == episode.episodeNumber &&
            previous.explicit == episode.explicit
        ) {
            return
        }
        val next = entries + (
            episode.id to EpisodeMeta(
                episodeId = episode.id,
                // `writeUTF` tops out below 64 KiB, and a description longer than this is more
                // than the reading screen can ever need from a restored episode.
                description = episode.description.take(MAX_DESCRIPTION_CHARS),
                episodeNumber = episode.episodeNumber,
                explicit = episode.explicit,
                updatedAtMs = now(),
                service = episode.service
            )
            )
        entries = prune(next)
        val snapshot = entries
        if (saver != null) saver.submit(snapshot) else ignoreFailure { save(snapshot) }
    }

    /** Fills a restored episode's notes and identity from the cache. */
    fun hydrate(item: MediaItem?): MediaItem? {
        val episode = item as? Episode ?: return item
        if (episode.description.isNotEmpty() && episode.episodeNumber != null &&
            episode.explicit
        ) {
            return item
        }
        val meta = entries[episode.id] ?: return item
        return episode.copy(
            description = episode.description.ifEmpty { meta.description },
            episodeNumber = episode.episodeNumber ?: meta.episodeNumber,
            explicit = episode.explicit || meta.explicit
        )
    }

    /** Hydrates the lists a restored session can start playing from. */
    fun hydrate(snapshot: QueueRepository.Snapshot): QueueRepository.Snapshot = snapshot.copy(
        current = hydrate(snapshot.current),
        upcoming = snapshot.upcoming.map { hydrate(it) ?: it },
        history = snapshot.history.map { hydrate(it) ?: it }
    )

    fun clearAll() {
        if (entries.isEmpty()) return
        entries = emptyMap()
        val snapshot = entries
        if (saver != null) saver.submit(snapshot) else ignoreFailure { save(snapshot) }
    }

    private fun prune(entries: Map<String, EpisodeMeta>): Map<String, EpisodeMeta> {
        if (entries.size <= META_CACHE_MAX_ENTRIES) return entries
        return entries.values
            .sortedByDescending { it.updatedAtMs }
            .take(META_CACHE_MAX_ENTRIES)
            .associateByTo(LinkedHashMap(META_CACHE_MAX_ENTRIES * 2)) { it.episodeId }
    }

    private companion object {
        /** Descriptions are large, so the in-memory cache stays smaller than progress. */
        const val META_CACHE_MAX_ENTRIES = 200
        const val MAX_DESCRIPTION_CHARS = 8_000
    }
}

/** Binary metadata cache, replaced atomically like the queue, history and resume stores. */
class FileEpisodeMetaStore(file: File) : EpisodeMetaStore {
    private val file = AtomicFile(file)

    override fun read(): Map<String, EpisodeMeta> =
        EpisodeFileFrame.read(file, MAGIC, EpisodeFileFrame.MAX_ENTRIES, "episode metadata") {
                input,
                service,
                id
            ->
            EpisodeMeta(
                episodeId = id,
                description = readNullableString(input),
                episodeNumber = input.readInt().takeIf { it > 0 },
                explicit = input.readBoolean(),
                updatedAtMs = input.readLong(),
                service = service
            )
        }

    override fun write(entries: Map<String, EpisodeMeta>) = EpisodeFileFrame.write(
        file = file,
        magic = MAGIC,
        maxEntries = EpisodeFileFrame.MAX_ENTRIES,
        entries = entries,
        id = EpisodeMeta::episodeId,
        service = EpisodeMeta::service,
        updatedAt = EpisodeMeta::updatedAtMs,
        body = { data, entry ->
            writeNullableString(data, entry.description)
            data.writeInt(entry.episodeNumber ?: 0)
            data.writeBoolean(entry.explicit)
            data.writeLong(entry.updatedAtMs)
        }
    )

    private fun writeNullableString(data: DataOutputStream, value: String) {
        data.writeBoolean(value.isNotEmpty())
        if (value.isNotEmpty()) data.writeUTF(value)
    }

    private fun readNullableString(input: DataInputStream): String =
        if (input.readBoolean()) input.readUTF() else ""

    private companion object {
        const val MAGIC = 0x534B544D // "SKTM"
    }
}
