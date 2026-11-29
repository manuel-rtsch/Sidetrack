package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade

/**
 * What changed in each release, newest first. A row opens its release, which is read on a
 * [ReadingScreen]: the changelog is something to read, so nothing here acts on the user's music.
 */
@Composable
internal fun ChangelogScreen(
    entries: List<ChangelogEntry>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit
) {
    val listState = rememberLazyListState()
    // The rows are the focus stops, so Sidekit's list scrolls by chasing focus, as on Settings and
    // About. The newest release takes focus on entry.
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    SidekitScaffold(
        title = "Changelog",
        actions = sidetrackBack("About", onBack)
    ) { padding ->
        SidekitList(padding, state = listState) {
            entries.forEachIndexed { index, entry ->
                item(key = entry.version) {
                    SidetrackItem(
                        "Version ${entry.version}",
                        Modifier
                            .listFade(listState, index)
                            .then(if (index == 0) Modifier.focusRequester(first) else Modifier),
                        showLinkArrow = true,
                        onClick = { onOpen(entry.version) }
                    )
                }
            }
        }
    }
}

/** One release: its summary and its changes, read on the shared [ReadingScreen]. */
@Composable
internal fun ChangelogEntryScreen(entry: ChangelogEntry?, onBack: () -> Unit) {
    ReadingScreen(
        title = entry?.let { "Sidetrack ${it.version}" }.orEmpty(),
        body = entry?.body.orEmpty(),
        label = "Changelog",
        missingHint = "This release is no longer in the changelog. Open the list again to read another.",
        onBack = onBack,
        backLabel = "Changelog"
    )
}
