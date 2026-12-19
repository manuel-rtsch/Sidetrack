package io.github.manuelrtsch.sidetrack.settings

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitCard
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ReadingScreen
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.ignoreFailure

/**
 * What Sidetrack ships, one box per piece of software. It leaves the About page so a nine-entry
 * table does not crowd it; each box is a reading stop of its own, which is also what lets the
 * list fade them like rows instead of treating the whole table as one opaque card.
 *
 * A box whose licence text ships with the app opens it — that is the GPL's "view a copy" in the
 * place the user already looks. [onOpen] names the software, so the reading page resolves the same
 * entry a restored back stack points at.
 */
@Composable
internal fun LicencesScreen(onBack: () -> Unit, onOpen: (String) -> Unit = {}) {
    val listState = rememberLazyListState()
    // The boxes are the focus stops, so Sidekit's list scrolls by chasing focus. The first one
    // takes focus on entry, as on every other list screen.
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { ignoreFailure { first.requestFocus() } }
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
                            .focusable(),
                        onClick = entry.text?.let { { onOpen(entry.software) } }
                    )
                }
            }
        }
    }
}

/**
 * One entry: the software on the left, its licence right-aligned on the top line. The card is the
 * click when its text is readable here, so the whole box — not a chevron — is the target the keypad
 * lands on and the finger presses.
 */
@Composable
private fun LicenceBox(
    entry: Licence,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    SidekitCard(modifier, onClick = onClick) {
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

/**
 * The reading page behind a box: the bundled licence text, verbatim. It is read from the resource
 * every time rather than carried in the route, so the page and the APK cannot disagree.
 */
@Composable
internal fun LicenceTextScreen(software: String, onBack: () -> Unit) {
    val entry = licences.firstOrNull { it.software == software }
    val context = LocalContext.current
    val body = remember(entry?.text) {
        entry?.text?.let { text ->
            reflowLicence(
                context.resources.openRawResource(text.raw).bufferedReader().use { it.readText() }
            )
        }.orEmpty()
    }
    ReadingScreen(
        title = software,
        body = body,
        label = stringResource(R.string.about_licenses),
        missingHint = stringResource(R.string.license_missing),
        onBack = onBack,
        backLabel = stringResource(R.string.about_licenses)
    )
}
