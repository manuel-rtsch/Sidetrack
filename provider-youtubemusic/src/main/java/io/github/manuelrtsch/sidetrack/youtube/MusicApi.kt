package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.playback.PlaybackSource

/**
 * One playable row a YouTube Music search answered with.
 *
 * The renderer holds no album id, no channel id and no duration in milliseconds, only the text it
 * shows, so this is what a row can actually say. [durationText] stays as text until the mapping
 * layer turns it into a number: a catalog that guessed seconds from a bare `4:06` upstream of the
 * provider contract would be the wrong place to be wrong.
 */
data class YouTubeTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationText: String?,
    val artUrl: String? = null
)

/** What one extraction found: either a [source] Media3 can start, or the reason it could not. */
data class YouTubeStream(
    val videoId: String,
    val source: PlaybackSource?,
    val transport: String,
    val mimeType: String?,
    val codecs: String?,
    val bitrate: Int?,
    val clientName: String,
    val expiresInSeconds: Long?,
    val note: String = ""
) {
    /** Why this stream cannot be played, for the failure the catalog reports instead. */
    val refusal: String get() = note.ifBlank { "YouTube Music returned no playable stream for this track" }
}

/**
 * The reads the adapter needs from YouTube Music.
 *
 * This interface is the seam that makes the provider testable: the mapping layer and the catalog
 * are written against it, and `InnerTubeMusicApi` is the only implementation that touches the
 * network or InnerTubeX. Everything that is hard to assert — the renderer walk, the extraction —
 * therefore has a fake on one side and a live opt-in test on the other.
 */
interface MusicApi : AutoCloseable {
    suspend fun search(query: String, limit: Int = 20): List<YouTubeTrack>

    suspend fun resolve(videoId: String): YouTubeStream

    /** Releases the client, its connection pool and the player-config cache. */
    override fun close()
}
