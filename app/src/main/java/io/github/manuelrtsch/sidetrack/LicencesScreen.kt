package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitCard
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.theme.SidekitTheme

/**
 * What Sidetrack ships, one box per piece of software. It leaves the About page so a six-entry
 * table does not crowd it; each box is a reading stop of its own, which is also what lets the
 * list fade them like rows instead of treating the whole table as one opaque card.
 */
@Composable
internal fun LicencesScreen(onBack: () -> Unit) {
    val listState = rememberLazyListState()
    // The boxes are the focus stops, so Sidekit's list scrolls by chasing focus. The first one
    // takes focus on entry, as on every other list screen.
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    SidekitScaffold(
        title = stringResource(R.string.about_licenses),
        actions = sidetrackBack(stringResource(R.string.about_title), onBack)
    ) { padding ->
        SidekitList(padding, state = listState) {
            licences.forEachIndexed { index, entry ->
                item(key = entry.software) {
                    LicenceBox(
                        entry,
                        Modifier
                            .listFade(listState, index)
                            .fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                            .focusable()
                    )
                }
            }
        }
    }
}

/** One entry: the software on the left, its licence right-aligned on the top line. */
@Composable
private fun LicenceBox(entry: Licence, modifier: Modifier = Modifier) {
    SidekitCard(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SidekitText(
                entry.software,
                Modifier.weight(1f),
                style = SidekitTheme.typography.label,
                maxLines = Int.MAX_VALUE
            )
            SidekitText(
                entry.licence,
                style = SidekitTheme.typography.label,
                color = SidekitTheme.colors.surfaceA6,
                textAlign = TextAlign.End,
                maxLines = Int.MAX_VALUE
            )
        }
    }
}
