package io.github.manuelrtsch.sidetrack.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.LocalChrome
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitCompactItem
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitSwipeRow
import hrln.interactive.sidekit.design.components.SidekitTextField
import hrln.interactive.sidekit.design.components.SwipeRevealGroup
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.components.rememberSwipeRevealGroup
import hrln.interactive.sidekit.design.components.rememberT9Active
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.input.KeypadModule
import hrln.interactive.sidekit.design.input.LocalKeypad
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.sdk.ui.PauseUndoWhileHidden
import hrln.interactive.sidekit.sdk.ui.UndoWindowLifecycle
import hrln.interactive.sidekit.sdk.ui.rememberUndoWindow
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.SearchResults
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.LoadSurface
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.DismissOnScroll
import io.github.manuelrtsch.sidetrack.core.EmptyMessage
import io.github.manuelrtsch.sidetrack.core.MediaRowActions
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.PromptBack
import io.github.manuelrtsch.sidetrack.core.RegisterRowFocus
import io.github.manuelrtsch.sidetrack.core.RowFocusRegistry
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.SearchUiState
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.TerminalRow
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.asString
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.core.editSearchAction
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.listEndPadding
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.noResults
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.rememberTrackRows
import io.github.manuelrtsch.sidetrack.core.resolve
import io.github.manuelrtsch.sidetrack.core.restoreAction
import io.github.manuelrtsch.sidetrack.core.restoreBar
import io.github.manuelrtsch.sidetrack.core.retryAction
import io.github.manuelrtsch.sidetrack.core.rowActionBarActions
import io.github.manuelrtsch.sidetrack.core.rowActions
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.core.searchAction
import io.github.manuelrtsch.sidetrack.core.searchScopeSummary
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.library.CategoryHoldGate
import io.github.manuelrtsch.sidetrack.library.CategoryMediaList
import io.github.manuelrtsch.sidetrack.library.CategoryPageState
import io.github.manuelrtsch.sidetrack.library.ContentFilterRow
import io.github.manuelrtsch.sidetrack.library.consumeCategoryHoldRepeats
import io.github.manuelrtsch.sidetrack.ui.InfoLine
import io.github.manuelrtsch.sidetrack.ui.InfoLineText
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState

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
    val keypad = LocalKeypad.current
    val term = typed.trim()
    val canSearch = term.length >= 2
    // One submit path for the Search action, a keypad's Enter / OK and the letterless gamepad's A.
    // The term is capped where the controller stores it; the field is rewritten to the same cap so
    // what is on screen is what was searched.
    val focusManager = LocalFocusManager.current
    val sidekitChrome = LocalChrome.current
    // Row requesters, so removing a term can hand the cursor to its neighbour before the row
    // disappears instead of letting Compose fall back to the search field.
    val historyFocus = remember { RowFocusRegistry() }
    // The keyboard owns the panel while it is up, and the results page would arrive behind it: it
    // hid itself only after the panel was already taken, which left the page blank for the length of
    // the keyboard's exit. So the field hides the keyboard first and leaves once it has gone. The
    // field keeps its focus (a clear would count as a dismissal and keep the keyboard away when the
    // user comes back to edit), so nothing else asks the IME to leave.
    var pendingSearch by remember { mutableStateOf<String?>(null) }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(pendingSearch, keyboardVisible) {
        val term = pendingSearch ?: return@LaunchedEffect
        if (keyboardVisible) return@LaunchedEffect
        pendingSearch = null
        onSearch(term)
    }
    val submit = {
        if (canSearch) {
            val term = typed.trim().take(SEARCH_QUERY_MAX_LENGTH)
            field.setTextAndPlaceCursorAtEnd(term)
            if (keyboardVisible) {
                keyboardController?.hide()
                pendingSearch = term
            } else {
                onSearch(term)
            }
        } else {
            // Enter or A below two letters has nothing to search, so it drops the keyboard
            // instead of doing nothing: the screen keeps no actions while the keyboard is up.
            focusManager.clearFocus()
        }
    }
    // Done always leaves the field: the bar returns with Search (or a keypad's Enter / OK submits
    // without leaving). Done is not a search on its own, whether or not the IME was up.
    val done = { focusManager.clearFocus() }
    // A too-short term is told to the field: the hint that would explain it is what the IME covers.
    val tooShort = searchFieldStateDescription(typed)
    // Spelled out only once the placeholder is gone: the empty field's placeholder already reads as
    // "Search", and labelling it too made TalkBack say the word twice.
    val fieldLabel = if (typed.isEmpty()) null else resources.getString(R.string.action_search)
    // Keep an abandoned draft, so returning to change categories shows the typed text, not the
    // last submitted term.
    LaunchedEffect(typed) { onDraftQuery(typed) }
    val searchFocus = remember { FocusRequester() }
    // Only a term to refine or a keypad that types takes the keyboard; a dismissal lasts the visit,
    // so clearing the history never reopens it over the Undo that was just offered.
    val keypadTypes = rememberT9Active()
    val autoFocus = searchFieldAutoFocus(search.query, keypadTypes, focusDismissed)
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
    // Clearing the history is an edit to the whole list, so it lives in Options beside the queue's
    // own clear rather than as a bar button that reads like clearing the field. It still steps
    // aside with the bar when a notice owns it.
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
                if (canSearch) add(searchAction(submit, resources))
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
                clearHistory,
                onNowPlaying = onNowPlaying
            )
        },
        header = {
            Box(
                Modifier.fillMaxWidth().height(SidekitTheme.spacing.headerHeight)
                    .padding(
                        horizontal = SidekitTheme.spacing.itemPadding
                    ).padding(top = SidekitTheme.spacing.headerPaddingTop)
            ) {
                SidekitTextField(
                    field,
                    Modifier.fillMaxWidth().semantics {
                        if (fieldLabel != null) contentDescription = fieldLabel
                        if (tooShort != null) stateDescription = tooShort.resolve(resources)
                    }
                        // Coming back to the field asks for the keyboard; leaving it puts it away.
                        .onFocusChanged { focus ->
                            if (focus.hasFocus) {
                                onRestoreFocus()
                            } else if (typed.isNotEmpty()) {
                                onDismissFocus()
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            // The typing keypads own Enter: their OK takes the suggestion and submits.
                            if (event.type != KeyEventType.KeyDown ||
                                event.nativeKeyEvent.repeatCount != 0
                            ) {
                                false
                            } else if (isSearchSubmitKey(event.key, keypad?.module)) {
                                submit()
                                true
                            } else {
                                false
                            }
                        },
                    textStyle = SidekitTheme.typography.title,
                    placeholder = resources.getString(R.string.action_search),
                    // This screen already gives the keyboard the whole page and keeps the category
                    // row; let it own that layout instead of stacking the keyboard focus bar on it.
                    keyboardFocusBar = false,
                    focusRequester = searchFocus,
                    // Only while focused: after Up / Down the keypad navigates the page, so typing
                    // must not take focus back.
                    focusOnKeypad = false,
                    singleLine = true,
                    // Decided above; see searchFieldAutoFocus for why history wins on an empty field.
                    autoFocus = autoFocus,
                    onDone = done,
                    onEnter = submit
                )
            }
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
                            historyFocus,
                            Modifier.listFade(listState, index + 2),
                            onOpen = {
                                field.setTextAndPlaceCursorAtEnd(term)
                                // Picking a remembered term is not typing: the results are next.
                                onDismissFocus()
                                onSearch(term)
                            },
                            onRemove = {
                                swipes.closeAll()
                                // Move the cursor off the action before its row leaves the tree:
                                // otherwise focus search falls back to the edit field and raises
                                // the keyboard. The row below takes the place, else the one above,
                                // and the bar takes it when the history is now empty.
                                val neighbour =
                                    history.getOrNull(index + 1) ?: history.getOrNull(index - 1)
                                if (!historyFocus.request(neighbour?.let { "history:$it" })) {
                                    sidekitChrome?.focusActionBar()
                                }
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
 * The line under "Search in" while there is no history to show, or null when there is nothing to
 * say. With the on-screen keyboard up the hint would sit under the IME, cut in half: the body is
 * only as tall as the keyboard leaves it. A keypad never puts the keyboard over the page.
 */
internal fun searchHint(typed: String, keyboardVisible: Boolean): UiText? = when {
    keyboardVisible -> null
    typed.isBlank() -> UiText.of(R.string.search_hint_minimum)
    typed.trim().length < 2 -> UiText.of(R.string.search_hint_keep_typing)
    else -> UiText.of(R.string.search_hint_done)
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

/**
 * What the field says about a term that is not searchable yet, or null when it is. The rule lives on
 * the field because the drawn hint is not read with the text, and is absent behind the keyboard.
 * Only while violated: an empty field keeps the placeholder's plain "Search".
 */
internal fun searchFieldStateDescription(typed: String): UiText? = if (typed.isNotBlank() &&
    typed.trim().length < 2
) {
    UiText.of(R.string.search_hint_too_short)
} else {
    null
}

/**
 * Whether the landing field takes the keyboard on entry: a term worth refining, or a keypad that
 * types. Everything else leaves the history readable, and a dismissal lasts the visit.
 */
internal fun searchFieldAutoFocus(
    query: String,
    keypadTypes: Boolean,
    dismissed: Boolean
): Boolean = !dismissed && (query.isNotEmpty() || keypadTypes)

/**
 * Keys that submit the field. T9 and QWERTY own Enter while they type, so only the letterless
 * keypads are handled here.
 */
internal fun isSearchSubmitKey(key: Key, module: KeypadModule?): Boolean {
    if (module?.typesOnKeypad == true) return false
    return when (key) {
        Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> true
        Key.ButtonA -> module == KeypadModule.GamePad
        Key.MediaPlayPause -> module == KeypadModule.Sundial
        else -> false
    }
}

/**
 * One remembered term: tap to search it again, swipe (or focus with the keypad) to reveal Remove.
 * The SDK's compact item on the SDK's swipe row, so it behaves like every other removable row.
 */
@Composable
private fun SearchHistoryRow(
    term: String,
    group: SwipeRevealGroup,
    rows: RowFocusRegistry,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onRemove: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    RegisterRowFocus(rows, "history:$term", focusRequester)
    SidekitSwipeRow(
        key = "history:$term",
        group = group,
        modifier = modifier,
        onDelete = onRemove,
        deleteLabel = LocalContext.current.resources.getString(R.string.action_remove),
        rowHeight = SidekitTheme.spacing.compactRowHeight
    ) {
        SidekitCompactItem(
            term,
            Modifier.focusRequester(focusRequester),
            icon = SidekitIcon.Search,
            onClick = onOpen
        )
    }
}

/**
 * The results list puts the query line in slot zero, above the category row. The two are separate
 * focus stops, so Down from the line lands on the row and Up from the row returns to it; the
 * results begin one slot below the row.
 */
private const val SEARCH_CATEGORY_ROW_INDEX = 1

/**
 * Room between the query line and the category row under it. The line already ends in 8 dp of its
 * own, which with the list's 3 dp gap read as one block with the tiles; the row is a change of
 * kind — a word, then five buttons — and needs the seam to say so.
 */
private val SearchCategoryRowGap = 6.dp

/**
 * The results page for the submitted query. The term heads the info line above the results and
 * cannot be edited here: Back returns to the field holding it, and so does the info line's tap and
 * the bar's Edit action. Toggling a category searches again. No options: a search's answer owes the
 * Options key nothing — Now playing answers to the keypad shortcut.
 */
@Composable
internal fun SearchResultsScreen(
    search: SearchUiState,
    saved: SavedUiState,
    chrome: ChromeUiState,
    supportedScopes: Set<SearchScope> = SearchScope.entries.toSet(),
    onBack: () -> Unit,
    onAddToQueue: (Track) -> Unit,
    onEnsureSavedTrack: (Track) -> Unit,
    onLoadMore: (SearchScope) -> Unit,
    onRetry: () -> Unit,
    onEditSearch: () -> Unit,
    onNowPlaying: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onSaveTo: ((Track) -> Unit)? = null,
    onUndoQueueReplace: () -> Unit = {},
    /** What the result rows say about playback; see [SearchScreen]. */
    playback: PlaybackUiState = PlaybackUiState(),
    /** The verbs a result row offers; see [MediaRowActions]. */
    rowActions: MediaRowActions = MediaRowActions(),
    /**
     * Whether the on-screen keyboard is up. The submit that opens this page is pressed on the field
     * that owns it, so the page arrives while the keyboard is still closing; the bar waits for it,
     * see below. Tests pass it explicitly: WindowInsets cannot be faked.
     */
    keyboardVisible: Boolean = WindowInsets.isImeVisible
) {
    val resources = LocalContext.current.resources
    val results = search.searchResults
    val rows = rememberTrackRows(
        saved,
        onEnsureSavedTrack,
        onAddToQueue,
        onSaveTo = onSaveTo
    )
    // The category the page opens on is one it can actually show: starting on a scope the user has
    // switched off made the first frame an empty list the viewport corrected a frame later.
    val includedScopes = remember(supportedScopes, search.searchScopes) {
        includedSearchScopes(supportedScopes, search.searchScopes).toSet()
    }
    // The category row alone cannot say why a type is missing: a filtered search names what it
    // reads as the info line's second row.
    val filterSummary = remember(supportedScopes, search.searchScopes, resources) {
        if (supportedScopes.any { it !in search.searchScopes }) {
            searchScopeSummary(supportedScopes, search.searchScopes, resources) {
                it.label.resolve(resources)
            }
        } else {
            null
        }
    }
    var scope by rememberSaveable {
        mutableStateOf(
            SearchScope.entries.firstOrNull {
                it in includedScopes
            } ?: SearchScope.Tracks
        )
    }
    val query = search.query.trim()
    val hasQuery = query.length >= 2
    val loading = hasQuery && search.searchPending && results.isEmpty
    val failed = hasQuery && !search.searchPending && search.searchError != null && results.isEmpty
    // The results are read-only, so the page's own verb is the term: the bar carries the way back to
    // the field. A failed page keeps the two-button rule instead — Back and Try again — because a
    // third dead end beside the failure is exactly what that rule forbids.
    val baseActions = remember(failed, onRetry, onEditSearch) {
        listOf(sidetrackBack(resources.getString(R.string.action_back), onBack).first()) +
            if (failed) {
                listOf(
                    retryAction(onRetry, resources)
                )
            } else {
                listOf(editSearchAction(resources, onEditSearch))
            }
    }
    val actions = rowActionBarActions(
        rows.bar,
        sidetrackActions(
            chrome,
            onDismissNotice,
            onNowPlaying,
            onDismissNowPlaying,
            baseActions,
            onUndoQueueReplace,
            resources = resources
        ),
        resources = resources
    )
    val filterFocus = remember { SearchScope.entries.associateWith { FocusRequester() } }
    val moreFocus = rememberLoadMoreFocus()
    // One gutter state for every result row, so their action squares behave like the library's.
    val searchGutters = rememberRowGutterState()
    // The gate outlives any one row: a held arrow may rebuild the list before the key comes up.
    // The screen root uses it to swallow the repeats and the release.
    val holdGate = remember { CategoryHoldGate() }
    val showFilters = hasQuery && !loading && !failed
    // The first category is fetched before the others. A tab opened while its first page is still
    // on the way has no page yet, which is not the same as a category with no matches.
    val scopePending = scope !in search.loadedScopes && search.searchPending
    // A failure replaces the list, so drop an in-flight page: a retry must not read its result set
    // as a page that just arrived.
    LaunchedEffect(failed) { if (failed) moreFocus.reset() }
    // No title and no options: the term lives in the info line above the results, not in a header
    // of its own, and the top-right corner is space the reader gets back.
    SidekitScaffold(
        title = null,
        modifier = Modifier
            .dismissRowActionsOnVerticalKey(rows.bar)
            .consumeCategoryHoldRepeats(holdGate),
        // The page opens straight from the field's Enter, so the keyboard is still on its way out
        // when the bar and the loading record would draw over it. The keyboard leaves first; the
        // page comes back after it, the same rule the field's own screen follows while typing.
        actions = if (keyboardVisible) emptyList() else actions
    ) { padding ->
        // The record in the middle of a page the keyboard has not finished leaving is drawn in what
        // is left above the keyboard, then jumps to the centre: a blank panel for the length of the
        // keyboard's exit is the quieter trade.
        if (keyboardVisible) return@SidekitScaffold
        val listState = rememberLazyListState()
        rows.bar.DismissOnScroll(listState)
        // One cursor for the results list: the query line in slot zero, the category row next, and
        // the rows below them. Both lines above the run are chrome, so a hold stops on the first
        // result and a fresh press climbs.
        val cursor = rememberListCursor(
            padding = padding,
            listState = listState,
            gutters = listOf(searchGutters),
            topChrome = 2
        )
        val viewport = rememberSearchViewport(
            query = search.query,
            scope = scope,
            setScope = { scope = it },
            supportedScopes = supportedScopes,
            includedScopes = includedScopes,
            showFilters = showFilters,
            scopePending = scopePending,
            failed = failed,
            results = results,
            listState = listState,
            cursor = cursor,
            rows = rows,
            searchGutters = searchGutters,
            moreFocus = moreFocus,
            scopeFocus = filterFocus,
            gate = holdGate,
            categoryRowIndex = SEARCH_CATEGORY_ROW_INDEX
        )
        // A new query opens from the top; a scope change is handled by the viewport, which also
        // keeps the cursor on the category row.
        LaunchedEffect(search.query) {
            moreFocus.reset()
            listState.scrollToItem(0)
        }
        if (!hasQuery) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyMessage(
                    resources.getString(R.string.search_hint_minimum),
                    hint = resources.getString(R.string.search_go_back)
                )
            }
            return@SidekitScaffold
        }
        if (failed || loading) {
            LoadSurface(
                loading = loading,
                loadingTitle = resources.getString(R.string.search_searching, query),
                modifier = Modifier.fillMaxSize().padding(padding),
                error = if (failed) search.searchError else null,
                errorTitle = resources.getString(R.string.search_failed)
            )
            return@SidekitScaffold
        }
        CategoryMediaList(
            padding = padding,
            listState = listState,
            cursor = cursor,
            rows = rows,
            gutters = searchGutters,
            saved = saved,
            playback = playback,
            actions = rowActions,
            items = results.itemsFor(scope),
            page = CategoryPageState(
                hasMore = scope in search.searchHasMore,
                morePending = scope in search.searchMorePending,
                moreFailed = search.searchMoreError(scope) != null,
                moreLabel = scope.more.asString(),
                onLoadMore = { onLoadMore(scope) }
            ),
            moreFocus = moreFocus,
            holdSwitch = viewport.holdSwitch,
            // The query line is its own list item, so Up/Down can stop on it separately from the
            // category row below and the list's 3 dp gap keeps its focus ring off that row. It
            // still scrolls and fades with the page.
            leadingRow = { modifier ->
                // Past tense above the results: a search glyph stands in for the word "Results"
                // and the query reads beside it — the page's subject earns the line's style and
                // width. Where categories were left out, the summary drops to a second row, as
                // does the tap to the chooser.
                InfoLine(
                    text = InfoLineText(
                        query,
                        filterSummary?.let {
                            resources.getString(R.string.search_results_from, it)
                        }.orEmpty()
                    ),
                    modifier = modifier,
                    stacked = filterSummary != null,
                    // The line is a stop, so Up from the category row lands on it instead of
                    // stopping at the list's top edge. It opens the same field as the bar's Edit
                    // action, but only takes focus once the list is live: before the first key
                    // press the platform's default focus has to stay on the first enabled
                    // category, and a focusable line above the row would take that landing.
                    focusStop = cursor.focused,
                    creditLeading = {
                        SidekitIconImage(
                            SidekitIcon.Search,
                            contentDescription = null,
                            size = 36.dp,
                            tint = SidekitTheme.colors.light,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    },
                    onClick = if (rows.bar.selection == null) onEditSearch else null,
                    onClickLabel = resources.getString(R.string.action_edit_search)
                )
            },
            // Like the library, the category row is a list item, so it scrolls away with the
            // content.
            categoryRow = { modifier ->
                ContentFilterRow(
                    filters = SearchScope.entries,
                    selected = scope,
                    icon = { it.icon },
                    label = { it.label.resolve(resources) },
                    onSelect = viewport.switch,
                    focusRequesters = filterFocus,
                    modifier = modifier.padding(top = SearchCategoryRowGap),
                    // A row action bar owns the focus while it is open: leaving the category
                    // buttons focusable let touch-mode exit select one and dispose that very row.
                    acceptsFocus = rows.bar.selection == null,
                    // An unanswerable category stays for the row's shape but takes no click and no
                    // focus: it would only ever show an empty list.
                    enabled = { it in supportedScopes && it in search.searchScopes },
                    disabledLabel = {
                        resources.getString(
                            if (it in
                                supportedScopes
                            ) {
                                R.string.toggle_off
                            } else {
                                R.string.filter_not_available
                            }
                        )
                    }
                )
            },
            // Search is about finding a result; the duration is not part of that decision and
            // costs the title a large part of the row.
            empty = { modifier ->
                if (scopePending) {
                    EmptyMessage(
                        resources.getString(R.string.search_searching, query),
                        modifier
                    )
                } else {
                    EmptyMessage(
                        scope.noResults(query).asString(),
                        modifier,
                        hint = resources.getString(R.string.search_try_another)
                    )
                }
            },
            showDuration = false,
            // A result list is the one place the page cannot say whether a row is saved or
            // followed, so each row wears its own answer.
            showMembership = true
        )
    }
}

internal fun SearchResults.itemsFor(scope: SearchScope): List<Any> = when (scope) {
    SearchScope.Tracks -> tracks
    SearchScope.Artists -> artists
    SearchScope.Albums -> albums
    SearchScope.Playlists -> playlists
    SearchScope.Shows -> shows
}

internal fun SearchResults.sizeFor(scope: SearchScope): Int = itemsFor(scope).size

/** The same five glyphs as the Library row: the two rows are one decision. */
private val SearchScope.icon: SidekitIcon
    get() = when (this) {
        SearchScope.Tracks -> SidekitIcon.MusicNote2Fill
        SearchScope.Playlists -> SidekitIcon.QueueMusicFill
        SearchScope.Albums -> SidekitIcon.AlbumFill
        SearchScope.Artists -> SidekitIcon.ArtistFill
        SearchScope.Shows -> SidekitIcon.MicFill
    }

/** Lets the user choose which search categories are queried without hiding them in Options. */
@Composable
fun SearchScopesScreen(
    search: SearchUiState,
    chrome: ChromeUiState,
    supportedScopes: Set<SearchScope> = SearchScope.entries.toSet(),
    onBack: () -> Unit,
    onToggleScope: (SearchScope) -> Unit,
    onNowPlaying: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    val resources = LocalContext.current.resources
    val baseActions =
        remember {
            listOf(sidetrackBack(resources.getString(R.string.action_search), onBack).first())
        }
    val actions =
        sidetrackActions(
            chrome,
            onDismissNotice,
            onNowPlaying,
            onDismissNowPlaying,
            baseActions,
            onUndoQueueReplace,
            resources = LocalContext.current.resources
        )
    SidekitScaffold(
        title = resources.getString(R.string.search_in),
        actions = actions,
        options = sidetrackOptions(resources, onNowPlaying = onNowPlaying)
    ) { padding ->
        val listState = rememberLazyListState()
        SidekitList(padding, state = listState) {
            item(key = "label") {
                SectionLabel(resources.getString(R.string.search_categories))
            }
            SearchScope.entries.forEachIndexed { index, scope ->
                item(key = scope.name) {
                    // An unanswerable category is shown, not hidden: the list keeps its shape on
                    // every service, and "Not available" explains it instead of a gap.
                    val available = scope in supportedScopes
                    val included = available && scope in search.searchScopes
                    // Never turn the last category off: the page has no list without one. The row
                    // stays focusable so its checked, disabled state is still announced.
                    val locked = included &&
                        search.searchScopes.count { it in supportedScopes } == 1
                    SidetrackItem(
                        scope.label.asString(),
                        modifier = Modifier.listFade(listState, index + 1)
                            .semantics { if (locked || !available) disabled() },
                        secondary = when {
                            !available -> resources.getString(R.string.filter_not_available)
                            locked -> resources.getString(R.string.search_scope_required)
                            included -> resources.getString(R.string.toggle_on)
                            else -> resources.getString(R.string.toggle_off)
                        },
                        secondaryToEnd = true,
                        icon = if (included) SidekitIcon.Check else null,
                        toggleable = included,
                        toggleRole = Role.Checkbox,
                        onClick = { if (available && !locked) onToggleScope(scope) }
                    )
                }
            }
            // The last scope row is the page's end: give the list its one shared breath of air,
            // the same half row every terminal footer carries.
            item(key = "endPadding") { Spacer(Modifier.listEndPadding()) }
        }
    }
}
