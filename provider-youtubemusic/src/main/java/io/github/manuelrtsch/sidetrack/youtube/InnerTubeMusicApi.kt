package io.github.manuelrtsch.sidetrack.youtube

import android.util.Log
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.InnerTubeHttpException
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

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
 * Media3 path. A SABR-only answer has no such URL of its own: it arrives as a `sabr:` pseudo URL and
 * a bootstrap, and this class asks [SabrPlayback] for a loopback address that serves the same bytes
 * over HTTP. When even that cannot be opened, [YouTubeStream.source] stays null, with the reason in
 * [YouTubeStream.note], and the catalog refuses the item instead of handing Media3 something it
 * cannot fetch.
 */
class InnerTubeMusicApi private constructor(
    private val http: HttpClient,
    private val tube: InnerTube,
    private val extractor: InnerTubeExtractor,
    private val sabr: SabrPlayback = SabrPlayback(http)
) : MusicApi {

    override suspend fun search(
        query: String,
        scope: SearchScope,
        continuation: String?
    ): YouTubePage<YouTubeRow> {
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

    override suspend fun collection(
        browseId: String,
        continuation: String?
    ): YouTubeCollectionPage =
        MusicBrowseTree.collectionPage(json.parseToJsonElement(browse(browseId, continuation)))

    override suspend fun library(
        section: LibrarySection,
        continuation: String?
    ): YouTubePage<YouTubeRow> {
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
            if (refused.status.value == HTTP_UNAUTHORIZED ||
                refused.status.value == HTTP_FORBIDDEN
            ) {
                Log.w(
                    TAG,
                    "library ${section.name.lowercase()} refused: HTTP ${refused.status.value}"
                )
                throw ServiceException(
                    ServiceFailure.AuthenticationExpired,
                    REFUSED_ACCOUNT,
                    refused
                )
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

    override suspend fun radio(
        station: YouTubeStation,
        continuation: String?
    ): YouTubePage<YouTubeTrack> {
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

    override suspend fun setSaved(videoId: String, saved: Boolean) {
        mutation("like") {
            if (saved) {
                tube.likeVideo(YouTubeClient.WEB_REMIX, videoId)
            } else {
                tube.unlikeVideo(YouTubeClient.WEB_REMIX, videoId)
            }
        }
    }

    override suspend fun setFollowed(channelId: String, followed: Boolean) {
        mutation("subscribe") {
            if (followed) {
                tube.subscribeChannel(YouTubeClient.WEB_REMIX, channelId)
            } else {
                tube.unsubscribeChannel(YouTubeClient.WEB_REMIX, channelId)
            }
        }
    }

    override suspend fun createPlaylist(title: String): String? {
        val body =
            mutation("create a playlist") { tube.createPlaylist(YouTubeClient.WEB_REMIX, title) }
        return json.parseToJsonElement(body.runCatching { this }.getOrElse { "" })
            .let { (it as? JsonObject)?.get("playlistId")?.asText() }
            ?.takeIf(String::isNotBlank)
    }

    override suspend fun addToPlaylist(playlistId: String, videoId: String) {
        mutation("add to the playlist") {
            tube.addToPlaylist(YouTubeClient.WEB_REMIX, playlistId, videoId)
        }
    }

    override suspend fun removeFromPlaylist(
        playlistId: String,
        videoId: String,
        setVideoId: String
    ) {
        mutation("remove from the playlist") {
            tube.removePlaylistSong(YouTubeClient.WEB_REMIX, playlistId, setVideoId, videoId)
        }
    }

    override suspend fun renamePlaylist(playlistId: String, title: String) {
        mutation("rename the playlist") {
            tube.renamePlaylist(YouTubeClient.WEB_REMIX, playlistId, title)
        }
    }

    override suspend fun deletePlaylist(playlistId: String) {
        mutation("delete the playlist") { tube.deletePlaylist(YouTubeClient.WEB_REMIX, playlistId) }
    }

    /**
     * One write, and the three answers it can get.
     *
     * The mutation calls answer without checking the status — a refused edit is a 200 with an error
     * body often enough that the library leaves the decision to the caller — so this is where a
     * refusal becomes the provider's vocabulary: a refused cookie is an expiry, "the service said no"
     * is [ServiceFailure.NotAllowed] with what it said, and anything unreadable is a plain failure.
     */
    private suspend fun mutation(operation: String, body: suspend () -> HttpResponse): String {
        val response = try {
            body()
        } catch (e: CancellationException) {
            throw e
        } catch (e: InnerTubeHttpException) {
            if (e.status.value == HTTP_UNAUTHORIZED || e.status.value == HTTP_FORBIDDEN) {
                throw ServiceException(ServiceFailure.AuthenticationExpired, REFUSED_ACCOUNT, e)
            }
            throw ServiceException(
                ServiceFailure.NotAllowed,
                "YouTube Music refused to $operation (HTTP ${e.status.value})",
                e
            )
        }
        if (response.status.value == HTTP_UNAUTHORIZED || response.status.value == HTTP_FORBIDDEN) {
            throw ServiceException(ServiceFailure.AuthenticationExpired, REFUSED_ACCOUNT)
        }
        val text = runCatching { response.bodyAsText() }.getOrDefault("")
        if (!response.status.isSuccess()) {
            throw ServiceException(
                ServiceFailure.NotAllowed,
                "YouTube Music refused to $operation (HTTP ${response.status.value})"
            )
        }
        // A 200 whose body names an error is a refusal: the service understood and said no.
        val error = runCatching {
            (json.parseToJsonElement(text) as? JsonObject)?.get("error")?.toString()
        }.getOrNull()
        if (error != null) {
            throw ServiceException(
                ServiceFailure.NotAllowed,
                "YouTube Music refused to $operation: ${error.take(EXCERPT)}"
            )
        }
        return text
    }

    override suspend fun resolve(videoId: String, quality: AudioQuality): YouTubeStream =
        extract(videoId, quality, ContentHints(wantVideo = false))

    /**
     * The same extraction with SABR asked for first.
     *
     * The live check needs this: the ordinary request answers a direct URL for the account and
     * client the app uses, so a SABR-only track is rare enough that the proxy would otherwise only be
     * exercised on the day it broke. Nothing in the app asks for it — a forced SABR answer is not a
     * better one — so it stays out of [MusicApi] and out of the catalog.
     */
    internal suspend fun resolveWithSabr(
        videoId: String,
        quality: AudioQuality = AudioQuality.High
    ): YouTubeStream = extract(videoId, quality, ContentHints(wantVideo = false, sabrFirst = true))

    private suspend fun extract(
        videoId: String,
        quality: AudioQuality,
        hints: ContentHints
    ): YouTubeStream {
        val stream = try {
            extractor.extract(
                videoId = videoId,
                hints = hints,
                audioQuality = quality.ofExtractor()
            )
        } catch (refused: StreamResolveException) {
            // The extractor refuses by throwing, and the catalog would read that as a network failure:
            // the reason is a fact about the track, so it is named before it leaves this layer.
            Log.w(TAG, "resolve $videoId refused: ${refused.reason} ${refused.message}")
            throw refused.toServiceFailure()
        } ?: return YouTubeStream(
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
        val audio = stream.toExtractedAudio()
        // Only an extraction that picked SABR needs the loopback proxy; a direct or HLS answer is a
        // URL Media3 fetches itself, and opening a socket for it would be a proxy nothing reads.
        val sabrUrl = if (audio.needsSabrProxy) sabr.urlFor(stream.sabrBootstrap) else null
        return audio.toYouTubeStream(sabrUrl)
    }

    /** One browse request, as text: every page here is a renderer tree, not a typed model. */
    private suspend fun browse(browseId: String, continuation: String?): String = tube.browse(
        YouTubeClient.WEB_REMIX,
        browseId = browseId.takeIf {
            continuation ==
                null
        },
        continuation = continuation
    )
        .bodyAsText()

    override fun close() {
        sabr.close()
        tube.close()
        http.close()
    }

    companion object {
        private const val TAG = "SidetrackYouTube"

        /** The two statuses YouTube answers when it will not accept the session's cookie. */
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403

        /** How much of a service's own refusal travels with the failure. */
        private const val EXCERPT = 160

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
        fun create(
            session: YouTubeSession? = null,
            http: HttpClient = client()
        ): InnerTubeMusicApi {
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

/**
 * The settings' three tiers onto what the extractor can actually ask for.
 *
 * YouTube Music serves two Opus tiers — a low one and the "high" 256 kbps one — plus an muxed MP4
 * answer. There is no 320 tier, so [AudioQuality.VeryHigh] pins the highest that exists and
 * [AudioQuality.High] leaves the pick to the extractor, which is the default the adapter shipped
 * with; [AudioQuality.Normal] is the only one that asks for less.
 */
internal fun AudioQuality.ofExtractor(): com.metrolist.innertubex.extraction.AudioQuality =
    when (this) {
        AudioQuality.Normal -> com.metrolist.innertubex.extraction.AudioQuality.LOW
        AudioQuality.High -> com.metrolist.innertubex.extraction.AudioQuality.AUTO
        AudioQuality.VeryHigh -> com.metrolist.innertubex.extraction.AudioQuality.HIGH
    }

private fun ExtractedStream.toExtractedAudio(): ExtractedAudio = ExtractedAudio(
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
)
