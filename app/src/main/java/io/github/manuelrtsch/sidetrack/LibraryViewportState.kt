package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import io.github.manuelrtsch.sidetrack.ui.RowGutterState

// The library's reading-position policy: which category is open, which branch it is drawing, and
// that its positions survive process death. The choreography itself is shared with Search in
// CategoryViewports.

/**
 * What [rememberLibraryViewport] hands back to the screen: the focus pieces the list needs while
 * composing rows, and the two input modifiers the filter row and the first row attach.
 */
internal class LibraryViewportState(
    val restoreFocusIndex: Int?,
    val restoreFocus: FocusRequester,
    val switchFilter: (LibraryFilter) -> Unit,
    val holdSwitch: Modifier,
    val firstRowModifier: Modifier
)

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
    rows: TrackRows,
    libraryGutters: RowGutterState,
    filterFocus: Map<LibraryFilter, FocusRequester>,
    moreFocus: LoadMoreFocusState,
    supportedFilters: Set<LibraryFilter>,
    gate: CategoryHoldGate,
    onFilter: (LibraryFilter) -> Unit
): LibraryViewportState {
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
    val chrome = rememberCategoryViewport(
        category = filter,
        branch = branch,
        items = items,
        entries = LibraryFilter.entries,
        supported = supportedFilters,
        viewports = viewports,
        listState = listState,
        rows = rows,
        gutters = libraryGutters,
        moreFocus = moreFocus,
        gate = gate,
        // A row action bar owns the focus while it is open.
        enabled = rows.bar.selection == null,
        focusRequesterFor = { filterFocus.getValue(it) },
        onSwitch = onFilter
    )
    return LibraryViewportState(
        restoreFocusIndex = chrome.restoreFocusIndex,
        restoreFocus = chrome.restoreFocus,
        switchFilter = chrome.switch,
        holdSwitch = chrome.holdSwitch,
        firstRowModifier = chrome.firstRowModifier
    )
}

/**
 * The library's own branches. The filter row is drawn above the status block rather than inside
 * the list, so every branch that is not the list still has a row to hand the cursor back to.
 */
private const val LIBRARY_BRANCH_LOADING = "loading"
private const val LIBRARY_BRANCH_ERROR = "error"
