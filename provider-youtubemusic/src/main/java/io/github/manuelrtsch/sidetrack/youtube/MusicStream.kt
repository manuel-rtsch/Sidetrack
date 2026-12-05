package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.playback.PlaybackSource

/**
 * One extraction, in the provider's own words rather than InnerTubeX's.
 *
 * The mapper below is the whole point of this type: it is the place where "what the extractor handed
 * back" becomes "what Media3 is asked to fetch", and that decision was wrong once — a `sabr:` pseudo
 * URL was passed through as if it were a direct one — so it is a pure function with tests instead of
 * five lines buried in the client.
 *
 * [sabrUrl] is not part of the extraction: it is the loopback address [SabrPlayback] minted for this
 * play when the extractor chose SABR. Keeping it out of the extraction is what lets the mapper stay a
 * pure function while the socket it names is opened by the caller.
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

/**
 * Whether the extractor picked SABR rather than a URL.
 *
 * It answers a `sabr:` pseudo URL, measured on the live endpoint, and that is the only signal that
 * the track needs the loopback proxy: an extraction that also offered SABR alongside a direct URL is
 * a direct URL, and one with no URL at all resolved nothing.
 */
internal val ExtractedAudio.needsSabrProxy: Boolean
    get() = url.isNotBlank() && url.substringBefore(':').lowercase() !in PLAYABLE_SCHEMES

internal fun ExtractedAudio.toYouTubeStream(sabrUrl: String? = null): YouTubeStream {
    val scheme = url.substringBefore(':').lowercase()
    val direct = scheme in PLAYABLE_SCHEMES
    val uri = if (direct) url else sabrUrl
    val transport = when {
        uri == null && url.isBlank() -> "none"
        uri == null -> "SABR ($scheme)"
        direct && url.contains(".m3u8") -> "HLS"
        direct && sabrOffered -> "direct (SABR also offered)"
        direct && requireBoundedRange -> "direct (bounded range)"
        direct -> "direct"
        else -> "SABR (loopback)"
    }
    return YouTubeStream(
        videoId = videoId,
        // A `PlaybackSource` is a URL Media3 fetches over HTTP. A direct or HLS answer is that URL;
        // SABR is a stream the player cannot speak, served instead from the loopback proxy. With
        // neither, there is nothing to hand over, so the item is refused with a reason rather than
        // offered and failed at the player.
        source = uri?.let { PlaybackSource(id = videoId, uri = it, headers = headers) },
        transport = transport,
        mimeType = mimeType,
        codecs = codecs,
        bitrate = bitrate,
        clientName = clientName,
        expiresInSeconds = expiresInSeconds,
        note = when {
            uri != null -> ""
            url.isNotBlank() || sabrOffered -> SABR_REFUSAL
            else -> ""
        }
    )
}

internal const val SABR_REFUSAL = "SABR-only: the loopback proxy could not be opened"
