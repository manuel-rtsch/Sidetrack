package io.github.manuelrtsch.sidetrack.settings

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.core.ReadingScreen
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.ignoreFailure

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
    LaunchedEffect(Unit) { ignoreFailure { first.requestFocus() } }
    SidekitScaffold(
        title = stringResource(R.string.about_changelog),
        actions = sidetrackBack(stringResource(R.string.about_title), onBack)
    ) { padding ->
        SidekitList(padding, state = listState) {
            entries.forEachIndexed { index, entry ->
                item(key = entry.version) {
                    SidetrackItem(
                        stringResource(R.string.about_version_of, entry.version),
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
        title = entry?.let { stringResource(R.string.about_version_name, it.version) }.orEmpty(),
        body = entry?.body.orEmpty(),
        label = stringResource(R.string.about_changelog),
        missingHint = stringResource(R.string.changelog_missing),
        onBack = onBack,
        backLabel = stringResource(R.string.about_changelog)
    )
}
