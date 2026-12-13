package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.sdk.ui.PauseUndoWhileHidden
import hrln.interactive.sidekit.sdk.ui.UndoWindowLifecycle
import hrln.interactive.sidekit.sdk.ui.rememberUndoWindow
import io.github.manuelrtsch.sidetrack.ui.rememberSwipeRevealGroup

/**
 * The search landing screen: type a term, choose where to look, or pick a recent search.
 *
 * Submitting hands the query to [SearchResultsScreen]; Back returns here with the term still in the
 * field. The history lives below "Search in" and scrolls with the page.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    search: SearchUiState,
    chrome: ChromeUiState,
    supportedScopes: Set<SearchScope> = SearchScope.entries.toSet(),
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    onClear: () -> Unit,
    onRemoveHistory: (String) -> Unit,
    onScopes: () -> Unit,
    onNowPlaying: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onDraftQuery: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    onRestoreHistory: (List<String>) -> Unit = {},
    focusDismissed: Boolean = false,
    /**
     * Whether the on-screen keyboard is up. The screen yields everything but the field and the
     * category row to it. Tests pass it explicitly: WindowInsets cannot be faked.
     */
    keyboardVisible: Boolean = WindowInsets.isImeVisible,
    onDismissFocus: () -> Unit = {},
    onRestoreFocus: () -> Unit = {},
    onUndoQueueReplace: () -> Unit = {},
    /**
     * What the result rows say about playback. A search result is a place a track can be found in,
     * so it carries the same marker a library row does.
     */
    playback: PlaybackUiState = PlaybackUiState()
) {
    val resources = LocalContext.current.resources
    val field = rememberTextFieldState(search.query)
    val typed = field.text.toString()
    val term = typed.trim()
    val canSearch = term.length >= 2
    // One submit path for the Search action, the IME's Done and the letterless keypads.
    val focusManager = LocalFocusManager.current
    val submit = {
        if (canSearch) {
            field.setTextAndPlaceCursorAtEnd(term)
            onSearch(term)
        } else {
            // Done below two letters has nothing to search, so it drops the keyboard instead of
            // doing nothing: the screen keeps no actions while the keyboard is up.
            focusManager.clearFocus()
        }
    }
    // Keep an abandoned draft, so returning to change categories shows the typed text, not the
    // last submitted term.
    LaunchedEffect(typed) { onDraftQuery(typed) }
    // One press and one Undo, like the app's other list-wide deletions.
    var clearedHistory by remember { mutableStateOf<List<String>?>(null) }
    val undoWindow = rememberUndoWindow { clearedHistory = null }
    UndoWindowLifecycle(undoWindow) { clearedHistory = null }
    // The bar is not what is drawn while the IME owns the screen, so the window must pause rather
    // than run out unseen behind it.
    PauseUndoWhileHidden(undoWindow, shown = !keyboardVisible, pending = clearedHistory != null)
    // One line, rebuilt only when the answer changes: typing into the field recomposes this whole
    // body on every character, and the categories it reads are not what the keystroke changed.
    val scopeSummary = remember(supportedScopes, search.searchScopes, resources) {
        searchScopeSummary(supportedScopes, search.searchScopes, resources) {
            it.label.resolve(resources)
        }
    }
    // Clear belongs to the screen's own bar, and steps aside with it when a notice owns the bar.
    val notice = chrome.notice != null || chrome.nowPlayingNotice != null || chrome.queueReplaced
    val clearHistory = if (typed.isEmpty() && !keyboardVisible && !notice &&
        search.searchHistory.isNotEmpty()
    ) {
        SideAction(
            "clearHistory",
            resources.getString(R.string.action_clear),
            SidekitIcon.DeleteForever,
            tone = ActionTone.Destructive,
            contentDescription = resources.getString(R.string.a11y_clear_search_history),
            onClick = {
                clearedHistory = search.searchHistory
                undoWindow.start()
                onClearHistory()
            }
        )
    } else {
        null
    }
    val undo = clearedHistory?.let { previous ->
        restoreAction(
            "restoreSearchHistory",
            UiText.of(R.string.action_restore_search_history),
            UiText.of(R.string.a11y_restore_search_history_description),
            LocalContext.current.resources
        ) {
            undoWindow.cancel()
            clearedHistory = null
            onRestoreHistory(previous)
        }
    }
    // Refusing the offer ends its window; the clear it offered to take back stays.
    val dismissUndo = {
        undoWindow.cancel()
        clearedHistory = null
    }
    PromptBack(live = clearedHistory != null, onDismiss = dismissUndo)
    // Clearing the field is an edit, not a way out, so it belongs with the other edits in Options
    // rather than as a close square the bar uses for "take this away". It is also the only bar
    // entry that would have shared a slot with a square of the same glyph: Sidekit appends a
    // screen's trailing zone to whichever bar is showing, so under Options the two ✕ sat side by
    // side. The keyboard's Backspace still clears without leaving the field.
    val clearQuery = if (typed.isNotEmpty() && !notice) {
        SideAction(
            key = "clearQuery",
            label = UiText.of(R.string.action_clear_query).asString(),
            icon = SidekitIcon.Backspace,
            tone = ActionTone.Destructive,
            contentDescription = UiText.of(R.string.a11y_clear_search_field).asString(),
            onClick = {
                field.setTextAndPlaceCursorAtEnd("")
                onClear()
            }
        )
    } else {
        null
    }
    val back = sidetrackBack(resources.getString(R.string.action_back), onBack).first()
    val actions = when {
        keyboardVisible -> emptyList()

        undo != null -> restoreBar(undo, LocalContext.current.resources, dismissUndo)

        else -> sidetrackActions(
            chrome,
            onDismissNotice,
            onNowPlaying,
            onDismissNowPlaying,
            buildList {
                add(back)
                when {
                    canSearch -> add(
                        SideAction(
                            "search",
                            resources.getString(R.string.action_search),
                            SidekitIcon.Search,
                            motion = ActionMotion.Forward
                        ) {
                            submit()
                        }
                    )

                    clearHistory != null -> add(clearHistory)
                }
            },
            onUndoQueueReplace = onUndoQueueReplace,
            resources = LocalContext.current.resources
        )
    }
    // One row may be swiped open at a time, like the queue.
    val swipes = rememberSwipeRevealGroup()
    SidekitScaffold(
        title = null,
        actions = actions,
        // Destructive sorts last, so the clear sits after Now playing rather than beside it.
        options = if (keyboardVisible) {
            emptyList()
        } else {
            sidetrackOptions(
                resources,
                clearQuery,
                onNowPlaying = onNowPlaying
            )
        },
        header = {
            SearchFieldHeader(
                field = field,
                typed = typed,
                query = search.query,
                submit = submit,
                focusDismissed = focusDismissed,
                onDismissFocus = onDismissFocus,
                onRestoreFocus = onRestoreFocus
            )
        }
    ) { padding ->
        val listState = rememberLazyListState()
        val history = search.searchHistory
        SidekitList(padding, state = listState) {
            item(key = "scopes") {
                TerminalRow(
                    resources.getString(R.string.search_in),
                    modifier = Modifier.listFade(listState, 0),
                    secondary = scopeSummary,
                    // The remembered searches below are Sidekit compact items, indented 30 dp; this
                    // row is their label/value peer, not a media row, so its value keeps that inset
                    // on the trailing edge too.
                    endPadding = SidekitTheme.spacing.itemPadding,
                    onClick = onScopes
                )
            }
            if (history.isNotEmpty()) {
                if (!keyboardVisible) {
                    item(key = "historyLabel") {
                        SectionLabel(
                            resources.getString(R.string.search_history),
                            Modifier.listFade(listState, 1)
                        )
                    }
                    itemsIndexed(history, key = { _, term -> "history:$term" }) { index, term ->
                        SearchHistoryRow(
                            term,
                            swipes,
                            Modifier.listFade(listState, index + 2),
                            onOpen = {
                                field.setTextAndPlaceCursorAtEnd(term)
                                // Picking a remembered term is not typing: the results are next.
                                onDismissFocus()
                                onSearch(term)
                            },
                            onRemove = {
                                swipes.closeAll()
                                onRemoveHistory(term)
                            }
                        )
                    }
                }
            } else {
                val hint = searchHint(typed, keyboardVisible)
                if (hint != null) {
                    item(key = "hint") {
                        EmptyMessage(hint.resolve(resources), Modifier.listFade(listState, 1))
                    }
                }
            }
        }
    }
}

/**
 * The categories a search reads: the ones the service can answer and the user has left switched on,
 * in the row's own order.
 */
internal fun includedSearchScopes(
    supported: Set<SearchScope>,
    chosen: Set<SearchScope>
): List<SearchScope> = SearchScope.entries.filter {
    it in
        supported &&
        it in chosen
}
