package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.SearchResults
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import kotlinx.coroutines.CancellationException

/**
 * YouTube Music's read side behind Sidetrack's neutral catalog contracts.
 *
 * **Search only.** The catalog has no library, so the reads it does not have keep the neutral
 * answers [MediaCatalog] already defines; the capability set is what keeps the UI from asking. The
 * album, artist and playlist pages do not exist yet either. A search answers with the first page of
 * song rows and says so — `hasMore = false` rather than a promise the walk cannot keep, because
 * continuations are not threaded through yet.
 *
 * Playback is real: a video id resolves to a `PlaybackSource` on every play, so a queue entry whose
 * URL expired an hour ago still starts.
 */
class YouTubeMusicCatalog(
    private val api: () -> MusicApi?
) : MediaCatalog {
    override val capabilities: ServiceCapabilities = ServiceCapabilities.YouTubeMusic

    /** The session this build has, or the failure the caller should report. */
    private fun client(): MusicApi = api()
        ?: throw ServiceException(ServiceFailure.NotConnected, "Connect YouTube Music in Settings")

    override suspend fun search(query: String, scopes: Set<SearchScope>, offset: Int, limit: Int): SearchResults {
        val term = query.trim()
        // Song rows are the only kind the walk can produce, and a second page needs a continuation
        // token the adapter does not keep: an offset past the first page has nothing to answer with.
        if (term.isEmpty() || SearchScope.Tracks !in scopes || offset != 0) return SearchResults()
        val rows = call("Couldn't search YouTube Music") {
            client().search(term, maxOf(limit, CATALOG_PAGE_SIZE).coerceAtMost(MAX_ROWS))
        }
        return SearchResults(tracks = rows.map { it.toTrack() })
    }

    override suspend fun resolvePlaybackSource(item: MediaItem): PlaybackSource {
        val stream = call("Couldn't resolve this track") { client().resolve(item.id) }
        // A SABR-only extraction hands back no URL. Offering the row and failing at the player
        // would read as a bug in playback; naming the reason here reads as what it is.
        return stream.source ?: throw ServiceException(ServiceFailure.TrackUnavailable, stream.refusal)
    }

    /** One place where a request failure becomes a provider-neutral category. */
    private suspend fun <T> call(message: String, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ServiceException) {
        throw e
    } catch (e: Exception) {
        throw ServiceException(ServiceFailure.Network, message, e)
    }

    private fun YouTubeTrack.toTrack(): Track = Track(
        id = videoId,
        title = title,
        artist = artist,
        // A search row names the artist but carries no channel id, so the name is the only identity
        // the row can offer. The artist page needs the real id, and arrives with it (Slice B).
        artistId = artist,
        // Likewise the album's browse id: the row has its name, not its address.
        albumId = "",
        artRes = 0,
        durationMs = durationMsOf(durationText),
        playable = true,
        artUrl = artUrl,
        service = ServiceId.YouTubeMusic
    )

    private companion object {
        /** The search shelf answers with about twenty rows; ask for one page, not a number above it. */
        const val MAX_ROWS = 100

        /**
         * `m:ss` or `h:mm:ss` back into milliseconds. A row that omits the duration becomes 0,
         * which the player reads as "unknown" instead of "already over".
         */
        fun durationMsOf(text: String?): Long {
            val parts = text?.trim()?.split(':') ?: return 0L
            if (parts.size !in 2..3) return 0L
            val numbers = parts.map { it.toLongOrNull() ?: return 0L }
            return numbers.fold(0L) { total, part -> total * 60 + part } * 1_000
        }
    }
}
