package io.github.manuelrtsch.sidetrack.youtube

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test

/**
 * Opt-in fixture capture: re-records `src/test/resources/youtube` from the live service.
 *
 * The hermetic tests assert against real answers, and a real answer is only worth asserting against
 * while it is current. Running this walks every read the provider makes, trims each response to two
 * rows per shelf — the rest is thumbnails and menus no walk reads — and writes it back, so
 * `git diff src/test/resources` says exactly what YouTube changed. Opt in with
 * `-PsidetrackIntegration --info`.
 *
 * It is also how the shapes were found in the first place: the renderer names and browse ids the
 * walks use were read off these dumps, not recalled.
 */
class FixtureCaptureIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `captures trimmed fixtures`() = runBlocking {
        val http = InnerTubeMusicApi.client()
        val tube = InnerTube(http)
        val dir = java.io.File("src/test/resources/youtube").apply { mkdirs() }
        suspend fun save(name: String, block: suspend () -> String) {
            try {
                val body = block()
                val trimmed = trim(json.parseToJsonElement(body))
                val text = Json {
                    prettyPrint = true
                }.encodeToString(JsonElement.serializer(), trimmed)
                java.io.File(dir, "$name.json").writeText(text)
                println("[fixture] $name: ${text.length} bytes")
            } catch (e: Exception) {
                println("[fixture] $name FAILED: ${e.message}")
            }
        }
        try {
            save("search-songs") {
                tube.search(
                    YouTubeClient.WEB_REMIX,
                    query = QUERY,
                    params = SearchFilter.Songs.requestParams
                ).bodyAsText()
            }
            val songs = tube.search(
                YouTubeClient.WEB_REMIX,
                query = QUERY,
                params = SearchFilter.Songs.requestParams
            ).bodyAsText()
            val token = continuationToken(json.parseToJsonElement(songs))
            if (token !=
                null
            ) {
                save("search-songs-page2") {
                    tube.search(YouTubeClient.WEB_REMIX, continuation = token).bodyAsText()
                }
            }
            save("search-albums") {
                tube.search(
                    YouTubeClient.WEB_REMIX,
                    query = QUERY,
                    params = SearchFilter.Albums.requestParams
                ).bodyAsText()
            }
            save("search-artists") {
                tube.search(
                    YouTubeClient.WEB_REMIX,
                    query = QUERY,
                    params = SearchFilter.Artists.requestParams
                ).bodyAsText()
            }
            save("search-playlists") {
                tube.search(
                    YouTubeClient.WEB_REMIX,
                    query = QUERY,
                    params = SearchFilter.Playlists.requestParams
                ).bodyAsText()
            }
            save("album") { tube.browse(YouTubeClient.WEB_REMIX, browseId = ALBUM).bodyAsText() }
            save("playlist") {
                tube.browse(YouTubeClient.WEB_REMIX, browseId = PLAYLIST).bodyAsText()
            }
            save("artist") { tube.browse(YouTubeClient.WEB_REMIX, browseId = ARTIST).bodyAsText() }
            save("radio") {
                tube.next(
                    YouTubeClient.WEB_REMIX,
                    videoId = RADIO_VIDEO,
                    playlistId = "RDAMVM$RADIO_VIDEO"
                ).bodyAsText()
            }
        } finally {
            tube.close()
            http.close()
        }
    }

    /** Drops the parts of a response no walk reads, and keeps three rows per shelf. */
    private fun trim(node: JsonElement): JsonElement = when (node) {
        is JsonObject -> JsonObject(
            node.mapNotNull { (name, value) ->
                when {
                    name in NOISE -> null

                    name == "thumbnails" && value is JsonArray ->
                        name to
                            JsonArray(value.takeLast(1))

                    name.contains("SupportedConfigs") -> null

                    name in KEEP_ALL && value is JsonArray -> name to JsonArray(value.map(::trim))

                    // The artist page's station lives in a button's endpoint; the walk reads it,
                    // so it survives the noise filter the other buttons do not.
                    name == "startRadioButton" -> name to value

                    name == "accessibilityData" -> null

                    else -> name to trim(value)
                }
            }.toMap()
        )

        // Rows and runs are the walk's own subject: trimming them would cut the very columns, and
        // the very continuation, that the tests exist to pin.
        is JsonArray -> JsonArray(if (node.isEmpty()) node else node.take(2).map(::trim))

        else -> node
    }

    private fun firstRowVideoId(node: JsonElement): String? {
        fun walk(current: JsonElement): String? = when (current) {
            is JsonObject -> current["videoId"]?.text()
                ?: current.forEach { (_, value) -> walk(value)?.let { return it } }.let { null }

            is JsonArray -> current.firstNotNullOfOrNull(::walk)

            else -> null
        }
        return walk(node)
    }

    /** The token any continuation shape carries, so a page-2 fixture can be recorded too. */
    private fun continuationToken(node: JsonElement): String? = when (node) {
        is JsonObject -> (node["continuationCommand"] as? JsonObject)?.let {
            it["token"]?.text()
                ?: it["request"]?.text()
        }
            ?: ((node["nextContinuationData"] ?: node["reloadContinuationData"]) as? JsonObject)
                ?.let { it["continuation"]?.text() }
            ?: node.values.firstNotNullOfOrNull(::continuationToken)

        is JsonArray -> node.firstNotNullOfOrNull(::continuationToken)

        else -> null
    }

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf {
        it.isString
    }?.content

    private companion object {
        const val QUERY = "toto africa"

        /** The artist page's Albums tab, as WEB_REMIX sends it today. */
        val SHOWN = listOf(
            "musicShelfRenderer",
            "continuations",
            "musicPlaylistShelfRenderer",
            "musicCarouselShelfRenderer",
            "musicCarouselShelfBasicHeaderRenderer",
            "musicTwoRowItemRenderer",
            "musicImmersiveHeaderRenderer"
        )

        const val CAP = 2500

        const val ALBUM = "MPREb_EXDQDMlS89A"

        const val PLAYLIST = "VLPL8G3dOf_m8s4KWt1ULWx_-AJBUWyotwSa"

        const val ARTIST = "UCewH1MBbYlEZMWx3ZUNywyg"

        const val RADIO_VIDEO = "QAo_Ycocl1E"

        val KEEP_ALL = setOf("runs", "flexColumns", "continuations")

        val NOISE = setOf(
            "trackingParams",
            "menu",
            "modalWithTitleAndButtonRenderer",
            "notificationTextRenderer",
            "buttonRenderer",
            "chipCloudRenderer",
            "chipCloudChipRenderer",
            "menuNavigationItemRenderer",
            "menuServiceItemRenderer",
            "toggleMenuServiceItemRenderer",
            "menuServiceItemDownloadRenderer",
            "sortFilterSubMenuRenderer",
            "optionSelectableItemRenderer",
            "musicDescriptionShelfRenderer",
            "musicSideAlignedItemRenderer",
            "clickTrackingParams",
            "thumbnailOverlay",
            "likeButtonRenderer",
            "microformatDataRenderer",
            "musicInlineBadgeRenderer",
            "browseEndpointContextMusicConfig",
            "playlistPanelVideoWrapperRenderer"
        )
    }
}
