package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import io.github.manuelrtsch.sidetrack.youtube.InnerTubeMusicApi
import io.github.manuelrtsch.sidetrack.youtube.YouTubeRow
import io.github.manuelrtsch.sidetrack.youtube.YouTubeStream
import io.github.manuelrtsch.sidetrack.youtube.YouTubeTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The measurement harness, on the phone. Three states: the terms, the rows a search answered with,
 * and what one resolved video id produced. **Debug builds only** — Settings offers the row behind
 * `BuildConfig.DEBUG`.
 *
 * The provider is registered now, so this screen no longer exists to prove the service works: it
 * exists because transport, client, MIME, bitrate, URL lifetime and headers are the numbers the
 * adapter is judged on, and nothing the product would show carries them.
 *
 * There is no text entry on purpose. The keypad is what has to prove the walk and the extraction,
 * not a field: typing would add a keyboard, focus handling and a T9 path to a screen whose only job
 * is to say whether InnerTubeX answers on this network. The terms below are the ones the
 * integration test measured.
 */
@Composable
internal fun YouTubeSpikeScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    // One client for the page: the spike owns an OkHttp pool, a cipher service and a config parser,
    // and rebuilding them per press would pay for the player bootstrap on every tap.
    val api = remember { InnerTubeMusicApi.create() }
    DisposableEffect(api) { onDispose { api.close() } }
    var state by remember { mutableStateOf<YouTubeSpikeState>(YouTubeSpikeState.Terms) }

    fun run(what: String, block: suspend () -> YouTubeSpikeState) {
        state = YouTubeSpikeState.Busy(what)
        scope.launch {
            // The spike is blocking HTTP all the way down: keep it off the main thread, and keep a
            // thrown codec or HTTP failure on the page rather than in the log only.
            val next = withContext(Dispatchers.IO) {
                runCatching { block() }.getOrElse { failure ->
                    YouTubeSpikeState.Failed(failure::class.simpleName.orEmpty(), failure.message.orEmpty())
                }
            }
            state = next
        }
    }

    val search = { term: String ->
        run("Searching “$term”…") {
            val rows = api.search(term, SearchScope.Tracks).items
                .mapNotNull { (it as? YouTubeRow.Song)?.track }
                .take(SPIKE_LIMIT)
            YouTubeSpikeState.Rows(term, rows)
        }
    }
    val resolve = { rows: YouTubeSpikeState.Rows, track: YouTubeTrack ->
        run("Resolving “${track.title}”…") {
            YouTubeSpikeState.Resolved(rows, track, api.resolve(track.videoId))
        }
    }
    // Up one step, not out of the page: a result goes back to its rows, a row list to the terms,
    // the way the search screen keeps its typed term behind a result list. Only the terms hand
    // Back to the navigation.
    val up = {
        state = (state as? YouTubeSpikeState.Resolved)?.rows ?: YouTubeSpikeState.Terms
    }
    PromptBack(live = state !is YouTubeSpikeState.Terms, onDismiss = up)

    val current = state
    if (current is YouTubeSpikeState.Resolved) {
        // A resolved stream is read, not acted on, and its media URL is far longer than a row:
        // the same reading page the changelog and the episode notes use, so the URL wraps and the
        // keypad scrolls it.
        ReadingScreen(
            title = current.track.title,
            body = streamReport(current.track, current.stream),
            label = "YouTube Music",
            missingHint = SPIKE_NO_STREAM,
            onBack = up,
            backLabel = "Results"
        )
        return
    }

    val listState = rememberLazyListState()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    SidekitScaffold(
        title = "YouTube Music",
        actions = sidetrackBack("Settings", onBack)
    ) { padding ->
        SidekitList(padding, state = listState) {
            var slot = 0
            fun row(key: String, content: @Composable (Modifier) -> Unit) {
                val index = slot++
                item(key = key) {
                    content(
                        Modifier
                            .listFade(listState, index)
                            .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                    )
                }
            }

            when (current) {
                YouTubeSpikeState.Terms, is YouTubeSpikeState.Busy, is YouTubeSpikeState.Failed -> {
                    if (current is YouTubeSpikeState.Busy) {
                        // No onClick: nothing to press while the request is out, and a row that
                        // looks pressable but is not is what the keypad cannot tell apart.
                        row("busy") { modifier -> SidetrackItem(current.what, modifier) }
                    }
                    if (current is YouTubeSpikeState.Failed) {
                        row("failed") { modifier ->
                            SidetrackItem(current.kind, modifier, secondary = current.reason.ifBlank { "No message" })
                        }
                    }
                    SPIKE_TERMS.forEach { term ->
                        row(term) { modifier ->
                            SidetrackItem(
                                "Search",
                                modifier,
                                secondary = term,
                                showLinkArrow = true,
                                showLinkArrowWithSecondary = true,
                                onClick = { search(term) }
                            )
                        }
                    }
                }

                is YouTubeSpikeState.Rows -> {
                    row("query") { modifier ->
                        SidetrackItem(
                            "Search",
                            modifier,
                            secondary = current.term,
                            showLinkArrow = true,
                            showLinkArrowWithSecondary = true,
                            onClick = up
                        )
                    }
                    if (current.rows.isEmpty()) {
                        row("empty") { modifier -> SidetrackItem("No songs came back", modifier) }
                    }
                    current.rows.forEach { track ->
                        row(track.videoId) { modifier ->
                            SidetrackItem(
                                track.title,
                                modifier,
                                // The detail column's duration is left to the report: on a row this
                                // narrow it was the third run that got ellipsised away.
                                secondary = listOf(track.artist, track.album)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" • ")
                                    .ifBlank { null },
                                showLinkArrow = true,
                                showLinkArrowWithSecondary = true,
                                onClick = { resolve(current, track) }
                            )
                        }
                    }
                }

                is YouTubeSpikeState.Resolved -> Unit
            }
        }
    }
}

/**
 * Everything one resolve measured, as prose the reading page can wrap. Ordered the way the
 * questions come up: did it answer, what did it hand back, and how long is it good for.
 */
internal fun streamReport(track: YouTubeTrack, stream: YouTubeStream): String {
    val rows = listOfNotNull(
        "Transport: ${stream.transport}",
        "Client: ${stream.clientName}",
        "MIME: ${stream.mimeType ?: "none"}",
        "Codecs: ${stream.codecs ?: "none"}",
        "Bitrate: ${stream.bitrate?.let(::bitrate) ?: "none"}",
        "URL lifetime: ${stream.expiresInSeconds?.let(::lifetime) ?: "unknown"}",
        "Headers: ${stream.source?.headers?.takeIf { it.isNotEmpty() }
            ?.entries?.joinToString(", ") { (k, v) -> "$k: $v" } ?: "none"}",
        "Video id: ${stream.videoId}"
    )
    val readable = listOf(
        listOf(track.artist, track.album, track.durationText.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" • "),
        rows.joinToString("\n"),
        stream.source?.uri?.let { "Media URL\n\n$it" },
        stream.note.ifBlank { null }
    ).filterNotNull()
    return readable.joinToString("\n\n")
}

/** The extractor measures bits per second; the spike report keeps the number in kbps. */
private fun bitrate(bitsPerSecond: Int): String = if (bitsPerSecond >= 10_000) "${bitsPerSecond / 1_000} kbps" else "$bitsPerSecond kbps"

/** Hours for the life of a media URL, minutes below that: the numbers this measures are 6 h and up. */
private fun lifetime(seconds: Long): String = when {
    seconds <= 0 -> "expired"
    seconds < 3_600 -> "${seconds / 60} min"
    else -> "${seconds / 3_600} h ${(seconds % 3_600) / 60} min"
}

private const val SPIKE_NO_STREAM = "This video id resolved to no playable stream. The note above says why."

/** How many song rows a search asks for: two screens on the SP-01, enough to see the paging edge. */
private const val SPIKE_LIMIT = 8

private val SPIKE_TERMS = listOf(
    "boards of canada roygbiv",
    "toto africa",
    "radiohead weird fishes",
    "kendrick lamar humble"
)

/** What the page can be showing, plus the two ways a request can end. */
internal sealed interface YouTubeSpikeState {
    data object Terms : YouTubeSpikeState
    data class Busy(val what: String) : YouTubeSpikeState
    data class Rows(val term: String, val rows: List<YouTubeTrack>) : YouTubeSpikeState

    data class Resolved(
        /** The rows this was resolved from, so leaving one result returns to its list. */
        val rows: Rows,
        val track: YouTubeTrack,
        val stream: YouTubeStream
    ) : YouTubeSpikeState

    data class Failed(val kind: String, val reason: String) : YouTubeSpikeState
}
