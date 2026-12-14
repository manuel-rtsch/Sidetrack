package io.github.manuelrtsch.sidetrack.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.rememberCompactRows

/**
 * The things that decide how much of a screen the app spends: how tall a row is and how tall
 * the action bar is. The *Now Playing* choice used to live here too; it now sits on the Appearance
 * parent screen, below the header fade, because it decides how much of the Now Playing screen the
 * cover spends rather than how much of a list screen a row takes.
 *
 * None is the host's. The chrome used to live here too, as a *Header* choice between compact and
 * full; that is now fixed (one title line), so the header row is gone. The *Action bar height* row
 * is the one piece of chrome behaviour left: whether the bar may shrink for the keypad and grow
 * back for a wrapped label, or stays finger-sized all the time. What remains is Sidetrack's own and
 * stays editable on a host-backed install.
 *
 * Each row names its subject and its value: *Row height* is Compact or Spacious (80 or 100 dp,
 * with a 64 or 80 dp cover) and *Action bar height* is Adaptive or Always tall. "Compact" alone
 * could not say which of the two it made compact, which is what this page exists to fix.
 */
@Composable
fun SidetrackLayoutScreen(onBack: () -> Unit, backLabel: String? = null) {
    val context = LocalContext.current.applicationContext
    val resources = context.resources
    val compactRows = rememberCompactRows()
    val adaptiveBar = rememberAdaptiveActionBar()
    val settings = remember(context) { SidetrackLocalSettings(context) }
    val list = rememberLazyListState()

    SidekitScaffold(
        resources.getString(R.string.layout),
        actions = listOf(
            SideAction.back(
                "back",
                backLabel ?: resources.getString(R.string.settings_appearance),
                onBack
            )
        )
    ) { padding ->
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        var row = 0
        fun LazyListScope.layoutRow(key: String, content: @Composable (Modifier) -> Unit) {
            val index = row++
            item(key = key) {
                content(
                    Modifier.listFade(list, index).then(
                        if (key ==
                            "rowHeight"
                        ) {
                            Modifier.focusRequester(first)
                        } else {
                            Modifier
                        }
                    )
                )
            }
        }
        SidekitList(padding, state = list) {
            layoutRow("rowHeight") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.appearance_layout_rows),
                    modifier,
                    secondary = resources.getString(
                        if (compactRows) {
                            R.string.appearance_layout_compact
                        } else {
                            R.string.appearance_layout_rows_spacious
                        }
                    ),
                    secondaryToEnd = true,
                    toggleable = compactRows,
                    onClick = { settings.compactRows = !compactRows }
                )
            }
            layoutRow("actionBar") { modifier ->
                // Not a row density but the same question for the bar: does it follow the input,
                // or keep one height? Adaptive is the default and the reason the keypad gets a
                // shorter bar at all.
                SidetrackItem(
                    resources.getString(R.string.appearance_layout_action_bar),
                    modifier,
                    secondary = resources.getString(
                        if (adaptiveBar) {
                            R.string.appearance_layout_action_bar_adaptive
                        } else {
                            R.string.appearance_layout_action_bar_tall
                        }
                    ),
                    secondaryToEnd = true,
                    toggleable = adaptiveBar,
                    onClick = { settings.adaptiveActionBar = !adaptiveBar }
                )
            }
        }
    }
}
