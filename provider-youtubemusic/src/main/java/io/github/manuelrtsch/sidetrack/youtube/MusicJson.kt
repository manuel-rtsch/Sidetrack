package io.github.manuelrtsch.sidetrack.youtube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The handful of moves every renderer walk makes, in one place.
 *
 * YouTube Music publishes no schema and answers in a nest of `…Renderer` objects, so each walk
 * searches by renderer name rather than by path: a path would break the day YouTube wraps a shelf in
 * one more section, and the name is the part that stays.
 */
internal object MusicJson {
    /**
     * A run that is only a separator, not text. YouTube sends a detail column as
     * `artist`, `•`, `album`, `•`, `duration`, and HTML-escapes the runs it sends.
     */
    val SEPARATOR_RUNS = setOf("•", "·", "&", "|")

    /** The duration a row prints, `m:ss` or `h:mm:ss`. */
    val DURATION = Regex("""\d+:\d{2}(:\d{2})?""")

    /** Every object under a renderer name, wherever the tree put it. */
    fun objectsAt(node: JsonElement, renderer: String): List<JsonObject> =
        buildList { collect(node, renderer, this) }

    fun firstAt(node: JsonElement, renderer: String): JsonObject? =
        objectsAt(node, renderer).firstOrNull()

    /**
     * The object holding a list's rows, whichever way it arrived.
     *
     * A first page wraps its rows in a shelf renderer; a continuation arrives under
     * `continuationContents` as a `…Continuation` object with the same `contents` array. Both answer
     * [rows] and carry their own continuation, so the walks do not have to care which they got.
     */
    fun listContainer(node: JsonElement): JsonObject? = LIST_CONTAINERS
        .firstNotNullOfOrNull { firstAt(node, it) }

    /** The queue's container, on either its first or its continued answer. */
    fun queueContainer(node: JsonElement): JsonObject? = QUEUE_CONTAINERS
        .firstNotNullOfOrNull { firstAt(node, it) }

    private val LIST_CONTAINERS = listOf(
        "musicShelfRenderer",
        "musicPlaylistShelfRenderer",
        "musicShelfContinuation",
        "musicPlaylistShelfContinuation"
    )

    private val QUEUE_CONTAINERS = listOf(
        "playlistPanelRenderer",
        "playlistPanelContinuation",
        "playlistPanelVideoContinuation"
    )

    /**
     * The token that continues this shelf. YouTube has spelled it two ways — a
     * `continuationCommand.token` in newer answers, `nextContinuationData.continuation` in the
     * search and radio shelves — and either one continues the page it came with.
     */
    fun continuationOf(node: JsonElement): String? = when (node) {
        is JsonObject -> continuationIn(node) ?: node.values.firstNotNullOfOrNull(::continuationOf)
        is JsonArray -> node.firstNotNullOfOrNull(::continuationOf)
        else -> null
    }

    /** The runs of a text object or of a flex column's text, unescaped. */
    fun runs(text: JsonElement?): List<JsonObject> = (text?.path("runs") as? JsonArray).orEmpty()
        .mapNotNull { it as? JsonObject }

    /**
     * The plain text of a text object: the single string when the answer sent one, otherwise the
     * runs joined. YouTube mixes the two freely — an account's name arrives as `simpleText` from the
     * channel switcher and as `runs` from the popup menu that lists the same account.
     */
    fun textOf(text: JsonElement?): String {
        val single = (text as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (!single.isNullOrBlank()) return unescape(single).trim()
        val simple = text?.path("simpleText").asText()
        if (!simple.isNullOrBlank()) return unescape(simple).trim()
        return runs(text)
            .joinToString("") { run -> run["text"].asText()?.let(::unescape).orEmpty() }
            .trim()
    }

    /**
     * The meaningful runs of a detail line: separators dropped, so `artist • album • 4:56` reads as
     * three values instead of five. Returns the text and the browse id each run links to, when any.
     */
    data class Run(val text: String, val browseId: String?)

    fun detailRuns(text: JsonElement?): List<Run> = runs(text)
        .map { run -> Run(run["text"].asText()?.let(::unescape).orEmpty().trim(), browseIdOf(run)) }
        .filter { it.text.isNotEmpty() && it.text !in SEPARATOR_RUNS }

    /** The first run of a text object that links anywhere, with its browse id. */
    fun linkedRun(text: JsonElement?): Run? = detailRuns(text).firstOrNull { it.browseId != null }

    /**
     * The first string value under [name] anywhere in [node]. Playlists print their entry id in a
     * few different places depending on the row, so it is found by name rather than by path.
     */
    fun stringValueOf(node: JsonElement?, name: String): String? = when (node) {
        is JsonObject -> (node[name] as? JsonPrimitive)?.takeIf {
            it.isString
        }?.content?.takeIf(String::isNotBlank)
            ?: node.values.firstNotNullOfOrNull { stringValueOf(it, name) }

        is JsonArray -> node.firstNotNullOfOrNull { stringValueOf(it, name) }

        else -> null
    }

    /** The `browseId` a run, a row or a two-row card navigates to. */
    fun browseIdOf(node: JsonElement?): String? =
        node.path("navigationEndpoint", "browseEndpoint", "browseId").asText()

    /** The bare playlist id a card navigates to, before the `VL` prefix a page address needs. */
    fun watchPlaylistIdOf(node: JsonElement?): String? =
        node.path("navigationEndpoint", "watchEndpoint", "playlistId").asText()
            ?: node.path("navigationEndpoint", "watchPlaylistEndpoint", "playlistId").asText()

    /** The video id a row plays, from its item data or from the play button's overlay. */
    fun videoIdOf(row: JsonObject): String? = row.path("playlistItemData", "videoId").asText()
        ?: row.path(
            "overlay",
            "musicItemThumbnailOverlayRenderer",
            "content",
            "musicPlayButtonRenderer",
            "playNavigationEndpoint",
            "watchEndpoint",
            "videoId"
        ).asText()
        ?: row.path("navigationEndpoint", "watchEndpoint", "videoId").asText()
        ?: row.path("videoId").asText()

    /** The largest thumbnail a renderer offers, which is what a now-playing backdrop wants. */
    fun artUrlOf(node: JsonElement?): String? {
        val thumbnails = (
            node.path("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")
                ?: node.path(
                    "thumbnailRenderer",
                    "musicThumbnailRenderer",
                    "thumbnail",
                    "thumbnails"
                )
            )
            as? JsonArray
        return thumbnails.orEmpty()
            .mapNotNull { it as? JsonObject }
            .maxByOrNull { it["width"].asText()?.toIntOrNull() ?: 0 }
            ?.path("url")
            .asText()
    }

    /** The first integer in a text, for `17 tracks`, `1.52M` and `2024`. */
    fun firstInt(text: String?): Int? = text?.let { INT.find(it)?.value?.toIntOrNull() }

    /** The first year-shaped number in a text, so a `Single • 2025` subtitle can carry one. */
    fun yearOf(text: String?): Int = YEAR.find(text.orEmpty())?.value?.toIntOrNull() ?: 0

    private val INT = Regex("""\d+""")
    private val YEAR = Regex("""\b(19|20)\d{2}\b""")

    fun plural(text: String): Int? = firstInt(text)

    fun unescape(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    private fun continuationIn(node: JsonObject): String? {
        (node["continuationCommand"] as? JsonObject)?.let { command ->
            (command["token"] ?: command["request"]).asText()?.let { return it }
        }
        val data = (
            node["nextContinuationData"] ?: node["reloadContinuationData"]
                ?: node["nextRadioContinuationData"]
            ) as? JsonObject
        return data?.get("continuation").asText()
    }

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
}

internal fun JsonElement?.asText(): String? = (this as? JsonPrimitive)?.takeIf {
    it !is JsonNull
}?.content

internal fun JsonElement?.path(vararg keys: String): JsonElement? = keys.fold(this) { node, key ->
    (node as? JsonObject)?.get(key)
}
