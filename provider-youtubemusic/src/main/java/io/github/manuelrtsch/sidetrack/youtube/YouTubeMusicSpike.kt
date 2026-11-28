package io.github.manuelrtsch.sidetrack.youtube

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import kotlin.time.Clock
import kotlinx.serialization.json.Json

/**
 * The search filters YouTube Music offers. They travel as an opaque base64 protobuf in `params`;
 * without one the shelf mixes songs, videos and uploads, and whose detail column reads
 * "Video • channel" rather than "artist • album • duration".
 */
enum class SearchFilter(private val params: String?) {
    All(null),
    Songs("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    Videos("EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"),
    Albums("EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"),
    Artists("EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"),
    Playlists("EgWKAQIoAWoKEAkQChAFEAMQBA%3D%3D");

    internal val requestParams: String? get() = params
}

/** What one `resolve` found: either a [source] Media3 can start, or the reason it could not. */
data class SpikeStream(
    val videoId: String,
    val source: PlaybackSource?,
    val transport: String,
    val mimeType: String?,
    val codecs: String?,
    val bitrate: Int?,
    val clientName: String,
    val expiresInSeconds: Long?,
    val note: String = ""
)

/**
 * The spike in one class: search YouTube Music anonymously and turn one video id into a
 * `PlaybackSource`.
 *
 * It is deliberately not a `MusicServiceProvider`. Nothing here is registered in `KnownServices`,
 * no `ServiceId` was added to `:core`, and no sign-in exists: the point of the spike is to measure
 * the two halves that the estimate was least sure about — walking the renderer tree, and getting a
 * URL that `Media3PlaybackEngine` can actually start — before committing to the rest.
 *
 * `PlaybackSource` is a URL plus headers, so direct and HLS answers drop straight in. A SABR-only
 * answer has no URL to hand over: it needs a `DataSource` over `SabrAudioStream`, which is the work
 * the spike exists to size, not to hide.
 */
class YouTubeMusicSpike private constructor(
    private val http: HttpClient,
    private val tube: InnerTube,
    private val extractor: InnerTubeExtractor
) : AutoCloseable {
    suspend fun search(query: String, limit: Int = 10, filter: SearchFilter = SearchFilter.Songs): List<SpikeTrack> {
        val body = tube.search(YouTubeClient.WEB_REMIX, query = query, params = filter.requestParams).bodyAsText()
        return MusicSearchTree.tracks(json.parseToJsonElement(body), limit)
    }

    suspend fun resolve(videoId: String): SpikeStream {
        val stream = extractor.extract(
            videoId = videoId,
            hints = ContentHints(wantVideo = false),
            audioQuality = AudioQuality.HIGH
        ) ?: return SpikeStream(videoId, null, "none", null, null, null, "none", null, "no playable stream")
        return stream.toSpikeStream()
    }

    override fun close() {
        tube.close()
        http.close()
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** The client InnerTubeX expects the host to own; one pool for browse, player and media. */
        fun client(): HttpClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 30_000
            }
            // Nothing here deserializes by type, but InnerTubeX's request bodies are @Serializable
            // and need the plugin installed on the client to be written.
            install(ContentNegotiation) { json(json) }
            followRedirects = false
        }

        fun create(): YouTubeMusicSpike {
            val http = client()
            val tube = InnerTube(http)
            val cipher = YouTubeCipherService(http)
            val extractor = InnerTubeExtractor(
                configParser = YtConfigParserImpl(http, tube, cipherService = cipher),
                cipherService = cipher,
                innerTube = tube
            )
            return YouTubeMusicSpike(http, tube, extractor)
        }
    }
}

private fun ExtractedStream.toSpikeStream(): SpikeStream {
    val sabr = sabrBootstrap != null
    val hls = audioUrl.contains(".m3u8")
    val transport = when {
        audioUrl.isBlank() -> "none"
        hls -> "HLS"
        sabr -> "direct (SABR also offered)"
        requireBoundedRange -> "direct (bounded range)"
        else -> "direct"
    }
    val source = audioUrl.takeIf(String::isNotBlank)?.let { url ->
        PlaybackSource(id = videoId, uri = url, headers = headers)
    }
    return SpikeStream(
        videoId = videoId,
        source = source,
        transport = transport,
        mimeType = mimeType,
        codecs = codecs,
        bitrate = bitrate,
        clientName = clientName,
        expiresInSeconds = expiresAt?.let { expires ->
            (expires - Clock.System.now()).inWholeSeconds
        },
        note = if (audioUrl.isBlank() && sabr) "SABR-only: needs a DataSource over SabrAudioStream" else ""
    )
}
