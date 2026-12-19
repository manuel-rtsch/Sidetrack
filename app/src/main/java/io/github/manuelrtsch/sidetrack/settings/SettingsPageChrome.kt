package io.github.manuelrtsch.sidetrack.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.noticeBar
import io.github.manuelrtsch.sidetrack.ignoreFailure

/**
 * A Settings-style page: one entry point under Settings, a Back action that names the page it
 * returns to, and the notice bar that can replace it. The pages that only read preferences pass
 * their title and content; the two that ask a confirmation question build their own actions and
 * keep the scaffold for themselves.
 */
@Composable
internal fun SettingsPage(
    title: Int,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onDismissNotice: () -> Unit,
    backLabel: String = "",
    content: @Composable (PaddingValues) -> Unit
) {
    val resources = LocalContext.current.resources
    val label = backLabel.ifEmpty { resources.getString(R.string.settings_title) }
    val baseActions = remember(label, onBack) {
        listOf(SideAction.back("back", label, onBack))
    }
    val actions =
        noticeBar(chrome.notice, onDismissNotice, baseActions, chrome.noticeKind, resources)
    SidekitScaffold(
        title = resources.getString(title),
        actions = actions,
        content = content
    )
}

/**
 * The state a Settings-style list needs: one [LazyListState] the rows fade against and one
 * [FocusRequester] on the row that takes the wheel, requested once the page is up.
 */
@Composable
internal fun rememberScreenRows(): ScreenRows {
    val listState = rememberLazyListState()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { ignoreFailure { first.requestFocus() } }
    return ScreenRows(listState, first)
}

/**
 * Registers rows on a [ScreenRows] list. [listFade] keys off the row's real index, and a
 * capability-gated row shifts every index after it, so advance a counter as each row is
 * registered instead of hard-coding slots.
 */
internal class ScreenRows(val state: LazyListState, val first: FocusRequester) {
    private var rowIndex = 0

    fun LazyListScope.row(key: String, content: @Composable (Modifier) -> Unit) {
        val index = rowIndex++
        item(key = key) { content(Modifier.listFade(state, index)) }
    }
}
