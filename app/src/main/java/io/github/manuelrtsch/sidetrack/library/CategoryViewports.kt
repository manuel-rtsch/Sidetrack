package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocusState
import io.github.manuelrtsch.sidetrack.core.RowFocusRegistry
import io.github.manuelrtsch.sidetrack.core.TrackRows
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.mediaRowKey
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.ui.ListCursorState
import io.github.manuelrtsch.sidetrack.ui.ListItemRequester
import io.github.manuelrtsch.sidetrack.ui.RowGutterState

// The reading-position rules Library and Search share: which row the user had, how a switch
// records the category being left and seeds the next one, and the focus returns keyboard users
// rely on. What stays per screen is the branch naming, whether positions survive a switch, and
// the search-only scope correction; those are policy, the choreography below is not.

/**
 * The row the user had before climbing to the category row. A switch consumes it, so it is cleared
 * on every category change rather than being carried into the next one.
 */
@Composable
internal fun rememberLastFocusedRowKey(
    rows: TrackRows,
    gutters: RowGutterState
): MutableState<String?> {
    // Saved, because it is also what a return resumes with: the row holding the cursor when the
    // screen was left, including while the row's own action bar had the focus.
    val lastFocusedRowKey = rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        snapshotFlow { rows.focus.focusedKey ?: gutters.focusedKey }.collect { key ->
            if (key != null) lastFocusedRowKey.value = key.toString()
        }
    }
    return lastFocusedRowKey
}

/** Index of [key] among a category's rows, or -1 when the row is not in this category any more. */
internal fun List<Any>.indexOfRowKey(key: String?): Int = if (key ==
    null
) {
    -1
} else {
    indexOfFirst { mediaRowKey(it) == key }
}

/**
 * Records the category being left and returns the position the next one resumes at.
 *
 * A quick switch from the list records the exact position. A switch from the category row keeps
 * the last settled viewport instead: the row can only own the cursor while the list sits at the
 * top, and that top is the temporary place the user climbed through, not a reading position.
 */
internal fun <T> recordCategorySwitch(
    viewports: MutableMap<T, CategoryViewport>,
    from: T,
    to: T,
    listState: LazyListState,
    focusedKey: String?,
    focusedIndex: Int,
    lastFocusedRowKey: String?,
    firstContentRowIndex: Int = FIRST_CONTENT_ROW_INDEX
): CategoryViewport? {
    // [focusedIndex] is the live focus; [focusedKey] may be the remembered row instead, and the
    // two must not be conflated: only a row the user can see counts as "switched from the list".
    val focusedVisible = focusedIndex >= 0 &&
        listState.layoutInfo.visibleItemsInfo.any {
            it.index == firstContentRowIndex + focusedIndex
        }
    if (focusedVisible || viewports[from] == null) {
        viewports[from] = listState.captureViewport(focusedKey ?: lastFocusedRowKey)
    }
    return viewports[to]
}

/**
 * A row that has settled under the cursor is a reading position: the user stopped moving through
 * the list. Recording it here keeps the last real position even when the next thing they do is
 * climb all the way up to the category row.
 */
@Composable
internal fun SettledViewportEffect(
    settledKey: String?,
    category: Any?,
    branch: String,
    items: List<Any>,
    listState: LazyListState,
    record: (CategoryViewport) -> Unit
) {
    LaunchedEffect(settledKey, category, branch) {
        val settled = settledKey ?: return@LaunchedEffect
        if (branch != "list") return@LaunchedEffect
        if (items.indexOfRowKey(settled) < 0) return@LaunchedEffect
        record(listState.captureViewport(settled))
    }
}

/**
 * Scrolls to a recorded viewport and answers which body row should take the cursor: the row that
 * had it, or the first row of the saved page when that row is gone.
 */
internal suspend fun LazyListState.restoreViewport(
    viewport: CategoryViewport,
    items: List<Any>
): Int {
    scrollToItem(
        viewport.index.coerceIn(0, items.size),
        viewport.offset.coerceAtLeast(0)
    )
    val focusedIndex = viewport.focusedRowKey?.let { key ->
        items.indexOfRowKey(key).takeIf { it >= 0 }
    }
    return focusedIndex ?: (viewport.index - 1).coerceIn(0, items.lastIndex)
}

/**
 * Asks the registry for [key] across a few frames. A row can only answer once it is composed, and a
 * returning list may draw it a frame or two after its first composition.
 */
private suspend fun RowFocusRegistry.requestAcrossFrames(key: String): Boolean {
    repeat(3) {
        if (request(key)) return true
        withFrameNanos { }
    }
    return false
}

/**
 * The branch names the viewport has to know about. A screen names the branch it is drawing, and
 * the viewport answers with the one rule it has for each: restore a reading position, or hand the
 * cursor back to the category row.
 */
internal const val CATEGORY_BRANCH_LIST = "list"

/** Nothing to show in this category: the rows exist but the page has none. */
internal const val CATEGORY_BRANCH_EMPTY = "empty"

/**
 * The page is not showing its list at all — typing, still searching, or looking at a failure. It
 * owns its own entry focus, so the viewport leaves the cursor alone.
 */
internal const val CATEGORY_BRANCH_TOP = "top"

/**
 * What a category screen attaches while composing: the two modifiers that keep a switch from
 * falling through to the action bar, and the way back to the category row.
 */
internal class CategoryViewportState<T>(
    /** Selecting a category from its row: the cursor stays on the row. */
    val switch: (T) -> Unit,
    val holdSwitch: Modifier,
    /** Puts the cursor on the category row, the list's leading item. */
    val requestRowFocus: () -> Unit
)

/**
 * Remembers one reading position per category and runs the choreography both category screens
 * share: record the category being left, restore the one being entered, and put the cursor back on
 * the row it was chosen from.
 *
 * The screen supplies the policy: its [viewports] map (saved or thrown away when the query
 * changes), the [CATEGORY_BRANCH_LIST]-style name of what it is drawing, and the one thing only it
 * knows how to do — move to another category. What both screens decide the same way is decided
 * here: the category buttons take no focus while a row action bar owns it, and every cursor move
 * goes through the list's own [cursor].
 */
@Composable
internal fun <T> rememberCategoryViewport(
    category: T,
    branch: String,
    items: List<Any>,
    entries: List<T>,
    supported: Set<T>,
    viewports: MutableMap<T, CategoryViewport>,
    listState: LazyListState,
    cursor: ListCursorState,
    rows: TrackRows,
    gutters: RowGutterState,
    moreFocus: LoadMoreFocusState,
    gate: CategoryHoldGate,
    focusRequesters: Map<T, FocusRequester>,
    onSwitch: (T) -> Unit,
    /**
     * The list slot of the category row. A screen with a leading chrome row of its own shifts the
     * row and every content slot down one.
     */
    categoryRowIndex: Int = CATEGORY_ROW_LIST_INDEX
): CategoryViewportState<T> {
    val lastFocusedRowKey = rememberLastFocusedRowKey(rows, gutters)
    // A return is not a visit. `NavHost` keeps the list's own state, so the slot the user left is
    // the slot this composition draws at, and the row key comes back with [lastFocusedRowKey];
    // climbing to the category row to place a cursor would scroll all of that away. Read once, on
    // the composition that returns, before any effect can move the list.
    var returning by remember {
        mutableStateOf(listState.firstVisibleItemIndex > 0 || lastFocusedRowKey.value != null)
    }
    var pendingViewport by remember { mutableStateOf<CategoryViewport?>(null) }
    // A switch from the category row is browsing, not entering a list: the cursor stays on the row
    // so Left/Right can keep stepping. A switch from a row body (a held arrow) came from the list,
    // so that one may put the cursor back into the category's settled row.
    var restoreListFocus by remember { mutableStateOf(true) }

    // The cursor's place on the category row is the button the user picked, not whichever chip
    // focus search would have found above the list.
    ListItemRequester(cursor, categoryRowIndex, focusRequesters.getValue(category))

    SettledViewportEffect(
        settledKey = (rows.focus.openKey ?: gutters.openKey)?.toString(),
        category = category,
        branch = branch,
        items = items,
        listState = listState,
        record = { viewports[category] = it }
    )

    val switch: (T, Boolean) -> Unit = { next, fromRow ->
        if (next != category) {
            // The live focus decides whether this was a switch from the list; the remembered row
            // is only a fallback for the position that gets recorded.
            val liveKey = (rows.focus.focusedKey ?: gutters.focusedKey)?.toString()
            pendingViewport = recordCategorySwitch(
                viewports = viewports,
                from = category,
                to = next,
                listState = listState,
                focusedKey = liveKey ?: lastFocusedRowKey.value,
                focusedIndex = items.indexOfRowKey(liveKey),
                lastFocusedRowKey = lastFocusedRowKey.value,
                firstContentRowIndex = categoryRowIndex + 1
            )
            restoreListFocus = !fromRow
            lastFocusedRowKey.value = null
            onSwitch(next)
        }
    }

    val holdSwitch = Modifier.categoryHoldSwitch(
        current = category,
        entries = entries,
        supported = supported,
        // A row action bar owns the focus while it is open: leaving the category buttons focusable
        // let Android's exit from touch mode land on the first one, select it, and dispose the row
        // whose contextual bar had just opened.
        enabled = rows.bar.selection == null,
        gate = gate,
        onSwitch = { switch(it, false) }
    )

    // Entering another category resets the footer, then either restores the reading position the
    // switch carried over or returns the cursor to the category row.
    LaunchedEffect(category, branch) {
        moreFocus.reset()
        if (branch != CATEGORY_BRANCH_LIST) {
            // A branch with no rows of its own (empty, loading, failed) has nothing to restore. A
            // page that is not drawing its list owns its own entry focus and asks for nothing.
            if (branch != CATEGORY_BRANCH_TOP) cursor.moveTo(categoryRowIndex)
            return@LaunchedEffect
        }
        val viewport = pendingViewport
        pendingViewport = null
        if (viewport != null && restoreListFocus) {
            val row = listState.restoreViewport(viewport, items)
            returning = false
            cursor.moveTo(categoryRowIndex + 1 + row)
            return@LaunchedEffect
        }
        if (returning) {
            // The page came back where it was, so nothing here may scroll and the category row is
            // not the answer: the cursor belongs to the row it had, if that row is still drawing.
            returning = false
            lastFocusedRowKey.value?.let { rows.bar.rows.requestAcrossFrames(it) }
            return@LaunchedEffect
        }
        // The category row is the first list item, so it can only keep the cursor while the list
        // sits at the top. Browsing the row must not scroll it away and drop the cursor into the
        // restored content; a held arrow from a row body is the only switch allowed to restore
        // that category's row.
        cursor.moveTo(categoryRowIndex)
    }

    return CategoryViewportState(
        switch = { switch(it, true) },
        holdSwitch = holdSwitch,
        requestRowFocus = { cursor.moveTo(categoryRowIndex) }
    )
}
