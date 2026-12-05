package io.github.manuelrtsch.sidetrack.youtube

import android.util.Log
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeHttpException
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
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
 *
 * Only [Songs] is used today: the others are the scopes whose destination pages do not exist yet
 * (docs/dev/providers/youtubemusic.md).
 */
enum class SearchFilter(private val params: String?) {
    All(null),
    Songs("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    Videos("EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D"),
    Albums("EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"),
    Artists("EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"),
    Playlists("EgWKAQIoAWoKEAkQChAFEAMQBA%3D%3D");

    internal val requestParams: String? get() = params

    companion object {
        /** The filter a search scope asks for, or null for a scope YouTube Music cannot answer. */
        fun of(scope: SearchScope): SearchFilter? = when (scope) {
            SearchScope.Tracks -> Songs
            SearchScope.Albums -> Albums
            SearchScope.Artists -> Artists
            SearchScope.Playlists -> Playlists
            SearchScope.Shows -> null
        }
    }
}

/**
 * [MusicApi] over InnerTubeX: one `search` request, one player extraction.
 *
 * InnerTubeX ships no HTTP engine and installs no content negotiation, so the host owns the
 * `HttpClient`. It carries one connection pool for browse, player and the media request, and the
 * adapter keeps exactly one open per signed-in session.
 *
 * `PlaybackSource` is a URL plus headers, so direct and HLS answers drop straight into the shared
 * Media3 path. A SABR-only answer has no URL to hand over: it needs a `DataSource` over
 * `SabrAudioStream`, which is why [YouTubeStream.source] is nullable and the catalog refuses the
 * item instead of handing Media3 something it cannot fetch.
 */
class InnerTubeMusicApi private constructor(
    private val http: HttpClient,
    private val tube: InnerTube,
    private val extractor: InnerTubeExtractor
) : MusicApi {

    override suspend fun search(query: String, scope: SearchScope, continuation: String?): YouTubePage<YouTubeRow> {
        val filter = SearchFilter.of(scope) ?: return YouTubePage()
        // A continuation request carries the token and nothing else: the query and the filter are
        // already inside it, which is why the shelved answer needs no second parameter.
        val body = if (continuation != null) {
            tube.search(YouTubeClient.WEB_REMIX, continuation = continuation)
        } else {
            tube.search(YouTubeClient.WEB_REMIX, query = query, params = filter.requestParams)
        }.bodyAsText()
        return MusicSearchTree.page(json.parseToJsonElement(body), scope)
    }

    override suspend fun collection(browseId: String, continuation: String?): YouTubeCollectionPage = MusicBrowseTree.collectionPage(json.parseToJsonElement(browse(browseId, continuation)))

    override suspend fun library(section: LibrarySection, continuation: String?): YouTubePage<YouTubeRow> {
        val browseId = MusicLibraryTree.browseIdOf(section) ?: return YouTubePage()
        val body = try {
            tube.browse(
                client = YouTubeClient.WEB_REMIX,
                browseId = browseId.takeIf { continuation == null },
                continuation = continuation
            ).bodyAsText()
        } catch (refused: InnerTubeHttpException) {
            // A cookie YouTube has stopped accepting answers 401 or 403, which is not a network
            // failure: the catalog turns it into an expiry and forgets the credential.
            if (refused.status.value == HTTP_UNAUTHORIZED || refused.status.value == HTTP_FORBIDDEN) {
                Log.w(TAG, "library ${section.name.lowercase()} refused: HTTP ${refused.status.value}")
                throw ServiceException(ServiceFailure.AuthenticationExpired, REFUSED_ACCOUNT, refused)
            }
            throw refused
        } catch (transport: Throwable) {
            Log.w(
                TAG,
                "library ${section.name.lowercase()} browse failed: " +
                    "${transport::class.simpleName}: ${transport.message}"
            )
            throw transport
        }
        val page = MusicLibraryTree.page(json.parseToJsonElement(body), section)
        // An empty section is a fact about the account; a section whose container was not found is a
        // shape that moved. The two are told apart here, because a stale walk looks exactly like an
        // empty library in the UI.
        if (page.items.isEmpty()) {
            Log.d(
                TAG,
                "library ${section.name.lowercase()} answered ${body.length} chars," +
                    " shelf=${body.contains("musicShelf")} grid=${body.contains("grid")}"
            )
        }
        return page
    }

    override suspend fun artist(browseId: String): YouTubeArtistPage? {
        val body = browse(browseId, null)
        val page = MusicBrowseTree.artistPage(json.parseToJsonElement(body), browseId)
        if (page == null) {
            // An artist page names the artist in its header; an answer without one is a shape that
            // moved, which reads in the UI exactly like an artist that does not exist.
            Log.w(TAG, "artist $browseId answered no artist header in ${body.length} chars")
        }
        return page
    }

    override suspend fun radio(station: YouTubeStation, continuation: String?): YouTubePage<YouTubeTrack> {
        // A continuation carries the station already; only the first request has to name it.
        val body = tube.next(
            client = YouTubeClient.WEB_REMIX,
            videoId = station.videoId.takeIf { continuation == null },
            playlistId = station.playlistId.takeIf { continuation == null },
            params = station.params.takeIf { continuation == null },
            continuation = continuation
        ).bodyAsText()
        return MusicBrowseTree.radioPage(json.parseToJsonElement(body))
    }

    override suspend fun resolve(videoId: String): YouTubeStream {
        val stream = extractor.extract(
            videoId = videoId,
            hints = ContentHints(wantVideo = false),
            audioQuality = AudioQuality.HIGH
        ) ?: return YouTubeStream(
            videoId = videoId,
            source = null,
            transport = "none",
            mimeType = null,
            codecs = null,
            bitrate = null,
            clientName = "none",
            expiresInSeconds = null,
            note = "no playable stream"
        )
        return stream.toYouTubeStream()
    }

    /** One browse request, as text: every page here is a renderer tree, not a typed model. */
    private suspend fun browse(browseId: String, continuation: String?): String = tube.browse(YouTubeClient.WEB_REMIX, browseId = browseId.takeIf { continuation == null }, continuation = continuation)
        .bodyAsText()

    override fun close() {
        tube.close()
        http.close()
    }

    companion object {
        private const val TAG = "SidetrackYouTube"

        /** The two statuses YouTube answers when it will not accept the session's cookie. */
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403

        private const val REFUSED_ACCOUNT =
            "YouTube Music no longer accepts this account. Connect it again in Settings; everything else keeps working."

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

        /**
         * One client for one session: a cookie session carries its account into every request,
         * and an anonymous one keeps the visitor YouTube hands out. The session is applied before
         * the extractor is built, so a player request cannot run against the previous identity.
         */
        fun create(session: YouTubeSession? = null, http: HttpClient = client()): InnerTubeMusicApi {
            val tube = InnerTube(http)
            if (session != null) {
                tube.replaceSession(
                    cookie = session.cookie,
                    visitorData = session.visitorData,
                    dataSyncId = session.dataSyncId,
                    authUser = session.authUser,
                    useLoginForBrowse = session.hasAccount
                )
            }
            val cipher = YouTubeCipherService(http)
            val extractor = InnerTubeExtractor(
                configParser = YtConfigParserImpl(http, tube, cipherService = cipher),
                cipherService = cipher,
                innerTube = tube
            )
            return InnerTubeMusicApi(http, tube, extractor)
        }
    }
}

private fun ExtractedStream.toYouTubeStream(): YouTubeStream = ExtractedAudio(
    videoId = videoId,
    url = audioUrl,
    headers = headers,
    mimeType = mimeType,
    codecs = codecs,
    bitrate = bitrate,
    clientName = clientName,
    expiresInSeconds = expiresAt?.let { expires -> (expires - Clock.System.now()).inWholeSeconds },
    sabrOffered = sabrBootstrap != null,
    requireBoundedRange = requireBoundedRange
).toYouTubeStream()
