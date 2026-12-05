package io.github.manuelrtsch.sidetrack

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
import hrln.interactive.sidekit.sdk.theme.rememberSidekitThemeConfig

/**
 * How much of the screen the lists get, in the two places the space comes from.
 *
 * The rows are two different decisions that shared one page under two words that could not tell
 * them apart: "Compact layout" was Sidekit's chrome — a shorter header and action bar, about a
 * row's worth of body space — while "Compact rows" was Sidetrack's own media rows, 80 dp instead
 * of 100 with a 64 dp cover instead of 80. Both were called compact, and neither said which part of
 * the screen it made compact. On the layout page each row now names its subject and its value:
 * *Header* is Compact or Full, *Rows* is Compact or Spacious.
 *
 * The header row disappears when a Sidekit host is installed, because a host-owned theme store
 * ignores the write; the row density is Sidetrack's own either way, so it stays. That is why the
 * page exists for both installs and only one row is conditional.
 */
@Composable
fun SidetrackLayoutScreen(
    hostBacked: Boolean,
    onBack: () -> Unit,
    backLabel: String? = null
) {
    val context = LocalContext.current.applicationContext
    val resources = context.resources
    val compactRows = rememberCompactRows()
    val list = rememberLazyListState()
    val store = remember(context, hostBacked) { themeStore(context, hostBacked) }
    val theme = rememberSidekitThemeConfig(store)
    // With a host the header row is not composed, so the rows row takes the focus instead.
    val firstKey = if (hostBacked) "rows" else "header"

    SidekitScaffold(
        resources.getString(R.string.layout),
        actions = listOf(SideAction.back("back", backLabel ?: resources.getString(R.string.settings_appearance), onBack))
    ) { padding ->
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        var row = 0
        fun LazyListScope.layoutRow(key: String, content: @Composable (Modifier) -> Unit) {
            val index = row++
            item(key = key) {
                content(Modifier.listFade(list, index).then(if (key == firstKey) Modifier.focusRequester(first) else Modifier))
            }
        }
        SidekitList(padding, state = list) {
            if (!hostBacked) {
                layoutRow("header") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.appearance_layout_header),
                        modifier,
                        secondary = resources.getString(
                            if (theme.compact) R.string.appearance_layout_compact else R.string.appearance_layout_header_full
                        ),
                        secondaryToEnd = true,
                        toggleable = theme.compact,
                        onClick = { store.writeCompact(!theme.compact) }
                    )
                }
            }
            layoutRow("rows") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.appearance_layout_rows),
                    modifier,
                    secondary = resources.getString(
                        if (compactRows) R.string.appearance_layout_compact else R.string.appearance_layout_rows_spacious
                    ),
                    secondaryToEnd = true,
                    toggleable = compactRows,
                    onClick = { SidetrackLocalSettings(context).compactRows = !compactRows }
                )
            }
        }
    }
}
