package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.LibraryUiState
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocusState
import io.github.manuelrtsch.sidetrack.core.TrackRows
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.ui.ListCursorState
import io.github.manuelrtsch.sidetrack.ui.RowGutterState

// The library's reading-position policy: which category is open, which branch it is drawing, and
// that its positions survive process death. The choreography itself is shared with Search in
// CategoryViewports, and both screens hand it back in the same shape.

/**
 * Remembers one viewport per category across a switch and across process death.
 *
 * The focused row is keyed by the row, not its old index: saving or removing a row above the
 * cursor must not move the cursor to a different item when the category comes back. A switch
 * from the list records the exact position; a switch from the category row keeps the last
 * settled viewport instead of the temporary top the user climbed through.
 */
@Composable
internal fun rememberLibraryViewport(
    library: LibraryUiState,
    listState: LazyListState,
    cursor: ListCursorState,
    rows: TrackRows,
    libraryGutters: RowGutterState,
    filterFocus: Map<LibraryFilter, FocusRequester>,
    moreFocus: LoadMoreFocusState,
    supportedFilters: Set<LibraryFilter>,
    gate: CategoryHoldGate,
    onFilter: (LibraryFilter) -> Unit
): CategoryViewportState<LibraryFilter> {
    val filter = library.filter
    val items = library.libraryItems
    val loading = items.isEmpty() && library.libraryLoading
    val viewports = rememberSaveable(saver = CategoryViewportsSaver) {
        mutableStateMapOf<LibraryFilter, CategoryViewport>()
    }
    // Switching category swaps this screen between the status body and the list, which re-creates
    // the filter row: the branch the body is drawing is what the viewport restores from.
    val branch = when {
        loading -> LIBRARY_BRANCH_LOADING
        items.isEmpty() && library.libraryError != null -> LIBRARY_BRANCH_ERROR
        items.isEmpty() -> CATEGORY_BRANCH_EMPTY
        else -> CATEGORY_BRANCH_LIST
    }
    return rememberCategoryViewport(
        category = filter,
        branch = branch,
        items = items,
        entries = LibraryFilter.entries,
        supported = supportedFilters,
        viewports = viewports,
        listState = listState,
        cursor = cursor,
        rows = rows,
        gutters = libraryGutters,
        moreFocus = moreFocus,
        gate = gate,
        focusRequesters = filterFocus,
        onSwitch = onFilter
    )
}

/**
 * The library's own branches. The filter row is drawn above the status block rather than inside
 * the list, so every branch that is not the list still has a row to hand the cursor back to.
 */
private const val LIBRARY_BRANCH_LOADING = "loading"
private const val LIBRARY_BRANCH_ERROR = "error"
