package io.github.manuelrtsch.sidetrack.search

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import io.github.manuelrtsch.sidetrack.SearchResults
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocusState
import io.github.manuelrtsch.sidetrack.core.TrackRows
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.library.CATEGORY_BRANCH_EMPTY
import io.github.manuelrtsch.sidetrack.library.CATEGORY_BRANCH_LIST
import io.github.manuelrtsch.sidetrack.library.CATEGORY_BRANCH_TOP
import io.github.manuelrtsch.sidetrack.library.CategoryHoldGate
import io.github.manuelrtsch.sidetrack.library.CategoryViewport
import io.github.manuelrtsch.sidetrack.library.CategoryViewportState
import io.github.manuelrtsch.sidetrack.library.rememberCategoryViewport
import io.github.manuelrtsch.sidetrack.ui.ListCursorState
import io.github.manuelrtsch.sidetrack.ui.RowGutterState

// The search page's reading-position policy: positions are dropped when the query changes, the
// selection is corrected when a category has nothing to show, and a page that opens on cached
// results hands the cursor to the category row. The choreography is shared with the library in
// CategoryViewports, which also hands both screens the same shape back.

/**
 * Remembers one reading position per category, discarded whenever the query changes because a new
 * query is a fresh browse. The focused row is keyed by the row, not its index, so an item inserted
 * above it does not move the cursor to a stranger.
 *
 * A switch from the category row keeps the cursor on the row so Left/Right can keep stepping; a
 * held arrow from a row body restores that category's settled position.
 */
@Composable
internal fun rememberSearchViewport(
    query: String,
    scope: SearchScope,
    setScope: (SearchScope) -> Unit,
    supportedScopes: Set<SearchScope>,
    includedScopes: Set<SearchScope>,
    showFilters: Boolean,
    /** The open category's first page is still on the way; its empty list is not a verdict yet. */
    scopePending: Boolean,
    failed: Boolean,
    results: SearchResults,
    listState: LazyListState,
    cursor: ListCursorState,
    rows: TrackRows,
    searchGutters: RowGutterState,
    moreFocus: LoadMoreFocusState,
    scopeFocus: Map<SearchScope, FocusRequester>,
    gate: CategoryHoldGate,
    /** The query line owns list slot zero, so the category row is the next slot. */
    categoryRowIndex: Int = 1
): CategoryViewportState<SearchScope> {
    val viewports = remember(query) { mutableStateMapOf<SearchScope, CategoryViewport>() }
    // The results page has no search field to hand the cursor down from. When the first page
    // arrives (or the page opens with results already cached), the category row takes it instead.
    var entryFocusPending by remember { mutableStateOf(true) }

    val items = results.itemsFor(scope)
    val branch = when {
        !showFilters || failed -> CATEGORY_BRANCH_TOP
        items.isEmpty() -> CATEGORY_BRANCH_EMPTY
        else -> CATEGORY_BRANCH_LIST
    }
    val chrome = rememberCategoryViewport(
        category = scope,
        branch = branch,
        items = items,
        entries = SearchScope.entries,
        supported = includedScopes,
        viewports = viewports,
        listState = listState,
        cursor = cursor,
        rows = rows,
        gutters = searchGutters,
        moreFocus = moreFocus,
        gate = gate,
        focusRequesters = scopeFocus,
        onSwitch = setScope,
        categoryRowIndex = categoryRowIndex
    )

    // A query may return nothing in the selected category, and toggling categories can remove the
    // selected one entirely. Move the selection rather than letting the row and the list disagree;
    // the scope-change effect in the viewport puts the cursor on the row it chose. A category whose
    // first page has not arrived yet is not empty, so it is never skipped while its request runs.
    LaunchedEffect(query, includedScopes, results, scopePending) {
        if (scope !in includedScopes) {
            SearchScope.entries.firstOrNull { it in includedScopes }
                ?.let { if (it != scope) setScope(it) }
        } else if (!scopePending && results.sizeFor(scope) == 0) {
            SearchScope.entries.firstOrNull {
                it in supportedScopes && it in includedScopes && results.sizeFor(it) > 0
            }?.let { if (it != scope) setScope(it) }
        }
    }

    LaunchedEffect(showFilters, failed) {
        if (!showFilters || failed || !entryFocusPending) return@LaunchedEffect
        entryFocusPending = false
        chrome.requestRowFocus()
    }

    return chrome
}
