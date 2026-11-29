package io.github.manuelrtsch.sidetrack.youtube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Walks the renderer tree a YouTube Music search answers with.
 *
 * InnerTubeX hands back a typed `SearchResponse`, but its payload is still a `JsonObject`: YouTube
 * Music publishes no schema, so every consumer walks renderers. This is the walk that reaches a
 * playable row; the album, artist and playlist pages need their own renderers, and paging needs
 * [continuation] to be threaded through the catalog (docs/dev/providers/youtubemusic.md).
 */
object MusicSearchTree {
    private const val ROW = "musicResponsiveListItemRenderer"
    private const val CONTINUATION = "continuationCommand"

    /**
     * A run that is only a separator, not text. YouTube sends the detail column as
     * `artist`, `•`, `album`, `•`, `duration`, and it HTML-escapes the runs it sends.
     */
    private val SEPARATOR_RUNS = setOf("•", "·", "&", "|")

    fun tracks(root: JsonElement, limit: Int = 20): List<YouTubeTrack> = rows(root, ROW)
        .mapNotNull(::toTrack)
        .filter { it.videoId.isNotEmpty() && it.title.isNotEmpty() }
        .distinctBy { it.videoId }
        .take(limit)

    /** The token that asks for the next page, or null when the shelf ended. */
    fun continuation(root: JsonElement): String? = firstContinuationToken(root)

    private fun toTrack(row: JsonObject): YouTubeTrack? {
        val columns = (row["flexColumns"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .map(::columnRuns)
        val title = columns.firstOrNull().orEmpty().joinToString("").trim()
        // The second column is "artist • album • duration" as separate runs when YouTube knows all
        // three, and just the artist when it does not.
        val details = columns.getOrNull(1).orEmpty()
            .map(String::trim)
            .filter { it.isNotEmpty() && it !in SEPARATOR_RUNS }
        val duration = details.lastOrNull()?.takeIf { it.matches(DURATION) }
        return YouTubeTrack(
            videoId = videoIdOf(row).orEmpty(),
            title = title,
            artist = details.firstOrNull().orEmpty(),
            album = details.getOrNull(1)?.takeIf { it !== duration }.orEmpty(),
            durationText = duration,
            artUrl = artUrlOf(row)
        )
    }

    private val DURATION = Regex("""\d+:\d{2}(:\d{2})?""")

    private fun columnRuns(column: JsonObject): List<String> = column["musicResponsiveListItemFlexColumnRenderer"]
        ?.path("text", "runs")
        .let { it as? JsonArray }
        .orEmpty()
        .mapNotNull { run -> (run as? JsonObject)?.get("text").asText()?.let(::unescape) }

    /** The largest thumbnail the row offers, which is what a now-playing backdrop wants. */
    private fun artUrlOf(row: JsonObject): String? = (row.path("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray)
        .orEmpty()
        .mapNotNull { it as? JsonObject }
        .maxByOrNull { it["width"].asText()?.toIntOrNull() ?: 0 }
        ?.path("url")
        .asText()

    private fun videoIdOf(row: JsonObject): String? = row.path("playlistItemData", "videoId").asText()
        ?: row.path(
            "overlay",
            "musicItemThumbnailOverlayRenderer",
            "content",
            "musicPlayButtonRenderer",
            "playNavigationEndpoint",
            "watchEndpoint",
            "videoId"
        ).asText()

    private fun rows(node: JsonElement, key: String): List<JsonObject> = buildList { collect(node, key, this) }

    private fun collect(node: JsonElement, key: String, into: MutableList<JsonObject>) {
        when (node) {
            is JsonObject -> node.forEach { (name, value) ->
                if (name == key) (value as? JsonObject)?.let(into::add)
                collect(value, key, into)
            }

            is JsonArray -> node.forEach { collect(it, key, into) }

            else -> Unit
        }
    }

    private fun firstContinuationToken(node: JsonElement): String? = when (node) {
        is JsonObject -> node.path(CONTINUATION, "token").asText()
            ?: node.values.firstNotNullOfOrNull(::firstContinuationToken)

        is JsonArray -> node.firstNotNullOfOrNull(::firstContinuationToken)

        else -> null
    }

    private fun unescape(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    private fun JsonElement?.asText(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonElement?.path(vararg keys: String): JsonElement? = keys.fold(this) { node, key -> (node as? JsonObject)?.get(key) }
}
