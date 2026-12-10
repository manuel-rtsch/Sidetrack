package io.github.manuelrtsch.sidetrack.core

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.action.LocalChrome
import hrln.interactive.sidekit.design.components.SidekitCard
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.ui.keyScroll

/**
 * A page of plain text that is read rather than acted on: episode notes, and a release in the
 * changelog. The scaffold is labelled [label], the card carries [title], and [body] is split on
 * blank lines so a long text is measured one paragraph at a time.
 *
 * A restored back stack can arrive without the body; [missingHint] says what to open instead.
 */
@Composable
fun ReadingScreen(
    title: String,
    body: String,
    label: String,
    missingHint: String,
    onBack: () -> Unit,
    backLabel: String = stringResource(R.string.action_back)
) {
    val listState = rememberLazyListState()
    val paragraphs = remember(body) {
        body.split("\n\n").map(String::trim).filter(String::isNotEmpty)
    }
    // Nothing on this page can take focus, so the list does: Sidekit's lists only scroll to chase
    // focus, and without a target of their own the keypad would walk past the text entirely. The
    // list keeps it and steps itself (keyScroll).
    val focus = remember { FocusRequester() }
    val keyStep = with(LocalDensity.current) { READING_KEY_STEP.toPx() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Past either end of the text there is one place left to go, the action bar, and focus search
    // cannot find it from here: the bar is drawn over the list's own bottom edge, so every Down at
    // the last paragraph and Up at the first asks for it by name instead. That is the same door the
    // Options hold uses, and Up on the bar hands focus back to the list (Sidekit's content focus).
    val chrome = LocalChrome.current
    val handOffToActionBar = Modifier.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) {
            val pastEnd = event.key == Key.DirectionDown && !listState.canScrollForward
            val pastStart = event.key == Key.DirectionUp && !listState.canScrollBackward
            if (pastEnd || pastStart) chrome?.focusActionBar()
        }
        false
    }
    SidekitScaffold(
        title = label,
        actions = sidetrackBack(backLabel, onBack)
    ) { padding ->
        SidekitList(
            padding,
            modifier = Modifier
                .keyScroll(listState, keyStep)
                .then(handOffToActionBar)
                .focusRequester(focus)
                .focusable()
                .semantics { contentDescription = label },
            state = listState
        ) {
            item(key = "title") {
                SidekitCard(Modifier.fillMaxWidth().listFade(listState, 0)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SidekitText(
                            title.ifBlank { label },
                            // One step down from the chrome's own title: the page is already
                            // labelled above, so the card reads as a heading, not a second title.
                            style = SidekitTheme.typography.body,
                            maxLines = 3
                        )
                    }
                }
            }
            if (paragraphs.isEmpty()) {
                item(key = "missing") {
                    SidekitText(
                        missingHint,
                        Modifier.padding(horizontal = 18.dp).listFade(listState, 1),
                        style = SidekitTheme.typography.bodySmall,
                        color = SidekitTheme.colors.surfaceA6,
                        maxLines = 3
                    )
                }
            }
            itemsIndexed(
                paragraphs,
                key = { index, _ -> "p$index" },
                contentType = { _, _ -> "paragraph" }
            ) { index, paragraph ->
                SidekitText(
                    paragraph,
                    Modifier
                        .padding(horizontal = 18.dp)
                        .padding(top = if (index == 0) 4.dp else 14.dp)
                        .listFade(listState, index + 1),
                    style = SidekitTheme.typography.bodySmall,
                    color = SidekitTheme.colors.surfaceA6,
                    maxLines = Int.MAX_VALUE
                )
            }
            item(key = "end") {
                // The action bar floats over the list; this lets the last paragraph scroll clear
                // of it instead of ending underneath the Back button.
                Spacer(Modifier.height(120.dp))
            }
        }
    }
}

/** How far one arrow key moves the text: about three lines of body copy. */
private val READING_KEY_STEP = 64.dp
