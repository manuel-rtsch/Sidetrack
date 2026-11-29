package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.playback.PlaybackSource

/**
 * One extraction, in the provider's own words rather than InnerTubeX's.
 *
 * The mapper below is the whole point of this type: it is the place where "what the extractor handed
 * back" becomes "what Media3 is asked to fetch", and that decision was wrong once — a `sabr:` pseudo
 * URL was passed through as if it were a direct one — so it is a pure function with tests instead of
 * five lines buried in the client.
 */
internal data class ExtractedAudio(
    val videoId: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null,
    val codecs: String? = null,
    val bitrate: Int? = null,
    val clientName: String = "none",
    val expiresInSeconds: Long? = null,
    val sabrOffered: Boolean = false,
    val requireBoundedRange: Boolean = false
)

/** The scheme a [PlaybackSource] can actually be fetched with, which is the only one worth handing over. */
private val PLAYABLE_SCHEMES = setOf("http", "https")

internal fun ExtractedAudio.toYouTubeStream(): YouTubeStream {
    val scheme = url.substringBefore(':').lowercase()
    val playable = scheme in PLAYABLE_SCHEMES
    val transport = when {
        url.isBlank() -> "none"
        !playable -> "SABR ($scheme)"
        url.contains(".m3u8") -> "HLS"
        sabrOffered -> "direct (SABR also offered)"
        requireBoundedRange -> "direct (bounded range)"
        else -> "direct"
    }
    return YouTubeStream(
        videoId = videoId,
        // A `PlaybackSource` is a URL Media3 fetches over HTTP. SABR is not that: it is a stream the
        // player would have to speak, so it is refused with a reason rather than handed over broken.
        source = PlaybackSource(id = videoId, uri = url, headers = headers).takeIf { playable },
        transport = transport,
        mimeType = mimeType,
        codecs = codecs,
        bitrate = bitrate,
        clientName = clientName,
        expiresInSeconds = expiresInSeconds,
        note = when {
            playable -> ""
            url.isNotBlank() || sabrOffered -> SABR_REFUSAL
            else -> ""
        }
    )
}

internal const val SABR_REFUSAL = "SABR-only: needs a DataSource over SabrAudioStream"
