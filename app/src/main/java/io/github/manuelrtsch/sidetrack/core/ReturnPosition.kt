package io.github.manuelrtsch.sidetrack.core

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import io.github.manuelrtsch.sidetrack.app.with

// Leaving a destination for another page and coming back is not a new visit, but the composition
// that returns is: every list is built again, and its own entry effect would put the cursor on the
// first row, scrolling the page to the top. What a destination keeps instead is a reading position
// — the slot the list was scrolled to and the row that owned the cursor — restored by the frame
// that draws the list again. The category viewports (CategoryViewports) do this for a switch
// between categories; this is the same idea for the back stack.

/** How many frames a restored row is asked for the cursor before the slot alone has to do. */
private const val RETURN_FRAMES = 6

/**
 * Where a destination's list stood when the user left it: which page the destination was drawing,
 * the slot it was scrolled to, and the row that owned the cursor.
 *
 * The row is stored by its list key rather than its index, so a row inserted or removed above it
 * while the user was away does not hand the cursor to a stranger.
 */
internal data class ReturnPosition(
    val identity: String,
    val index: Int,
    val offset: Int,
    val rowKey: String?
)

/** Saves the position as flat values, so a process restart in the back stack keeps it too. */
private val ReturnPositionSaver = Saver<ReturnPosition?, List<Any>>(
    save = { position ->
        position?.let { listOf(it.identity, it.index, it.offset, it.rowKey.orEmpty()) }
    },
    restore = { parts ->
        if (parts.size == 4) {
            ReturnPosition(
                identity = parts[0] as String,
                index = parts[1] as Int,
                offset = parts[2] as Int,
                rowKey = (parts[3] as String).ifEmpty { null }
            )
        } else {
            null
        }
    }
)

/**
 * The row a restored position names: the row itself when it is still in the list, else the row
 * that stands in the slot it named, so an edit elsewhere does not cost the user their cursor.
 */
internal fun returnRowKey(
    remembered: String?,
    index: Int,
    rowKeys: List<String>,
    firstRowIndex: Int
): String? {
    if (rowKeys.isEmpty()) return null
    if (remembered != null && remembered in rowKeys) return remembered
    val slot = (index - firstRowIndex).coerceIn(0, rowKeys.lastIndex)
    return rowKeys[slot]
}

/** The first row the list window is showing, for a position whose own row never composed. */
internal fun visibleReturnRowKey(
    visibleIndices: List<Int>,
    rowKeys: List<String>,
    firstRowIndex: Int
): String? = visibleIndices
    .firstOrNull { it >= firstRowIndex }
    ?.let { rowKeys.getOrNull(it - firstRowIndex) }

/**
 * Remembers this destination's reading position across the back stack and puts the cursor back
 * where it was, instead of on the first row.
 *
 * [identity] names the page being drawn, so a destination re-used for another album or playlist
 * (a link, a podcast that changed under the same route) starts at the top rather than at the
 * position the previous page left. [rowKeys] are the list's own row keys in display order, from
 * [firstRowIndex] down — the same keys the rows register with [requestRow], which turns one back
 * into a focus request. [entryFocus] is what a first visit focuses, as it did before; a page that
 * never asked for one on arrival passes null and only gains the way back, and [unnamedFocus] is
 * what a return asks for when the position holds a scroll but no row.
 *
 * A screen drawing a branch without its list passes [listDrawn] false, and one that restores the
 * scroll itself (Library and Search keep their own viewports per category) passes
 * [restoreScroll] false to ask only for the cursor.
 */
@Composable
internal fun rememberReturnPosition(
    listState: LazyListState,
    identity: String,
    rowKeys: List<String>,
    cursorKey: Any?,
    requestRow: (Any) -> Boolean,
    /** Places the cursor on a first visit, as the screen did before this existed. */
    entryFocus: (() -> Unit)? = null,
    /** A return whose position names no row: the list was scrolled but never given a cursor. */
    unnamedFocus: (() -> Unit)? = null,
    firstRowIndex: Int = 0,
    listDrawn: Boolean = true,
    restoreScroll: Boolean = true
) {
    val saved =
        rememberSaveable(stateSaver = ReturnPositionSaver) { mutableStateOf<ReturnPosition?>(null) }
    // The page this composition has already placed the cursor for. A new composition (the return
    // itself) starts empty and places it again; every frame after that leaves the user's own moves
    // alone.
    var placedFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(identity, listDrawn, rowKeys.isNotEmpty()) {
        if (placedFor == identity || !listDrawn || rowKeys.isEmpty()) return@LaunchedEffect
        val savedPosition = saved.value
        val position = savedPosition?.takeIf { it.identity == identity }
        placedFor = identity
        if (position == null) {
            // A first visit, or a page whose content changed under the same destination. The top is
            // the only slot that means anything here, and the page's first control takes the cursor.
            if (savedPosition != null) listState.scrollToItem(0)
            entryFocus?.invoke()
            return@LaunchedEffect
        }
        if (restoreScroll) {
            val last = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            listState.scrollToItem(
                position.index.coerceIn(0, last),
                position.offset.coerceAtLeast(0)
            )
        }
        // A list that never had a cursor keeps none: focusing a row of its own would move it.
        if (position.rowKey == null) {
            unnamedFocus?.invoke()
            return@LaunchedEffect
        }
        // The slot is right again; now the row. A row that is composed answers on the first frame,
        // and one the scroll has only just brought into the window answers on a later one.
        val named = returnRowKey(position.rowKey, position.index, rowKeys, firstRowIndex)
        if (named != null && requestAcrossFrames(named, requestRow)) return@LaunchedEffect
        // The row moved out of the window or out of the list: the slot still stands, so park the
        // cursor on the first row the restored page is actually showing.
        val visible = visibleReturnRowKey(
            listState.layoutInfo.visibleItemsInfo.map { it.index },
            rowKeys,
            firstRowIndex
        )
        if (visible != null && visible != named) requestAcrossFrames(visible, requestRow)
    }
    // The position is captured as it settles rather than when the screen is disposed: by then the
    // list is gone, and the last settled place is the one the user remembers. A cursor move is the
    // keypad's settle, and a scroll coming to rest is the touch one's.
    LaunchedEffect(identity, placedFor, cursorKey, rowKeys.size) {
        if (placedFor != identity || !listDrawn) return@LaunchedEffect
        saved.value = capturePosition(listState, identity, cursorKey, rowKeys, saved.value)
    }
    LaunchedEffect(listState, identity, placedFor) {
        if (placedFor != identity) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) {
                saved.value = capturePosition(listState, identity, cursorKey, rowKeys, saved.value)
            }
        }
    }
}

private suspend fun requestAcrossFrames(key: Any, requestRow: (Any) -> Boolean): Boolean {
    repeat(RETURN_FRAMES) {
        if (requestRow(key)) return true
        withFrameNanos { }
    }
    return false
}

/**
 * The position to keep for [identity]. A cursor that is no longer on any row (it moved to the
 * action bar, or the row was removed) keeps the row it had, so the way back still has one.
 */
private fun capturePosition(
    listState: LazyListState,
    identity: String,
    cursorKey: Any?,
    rowKeys: List<String>,
    previous: ReturnPosition?
): ReturnPosition {
    val cursor = cursorKey?.toString()?.takeIf { it in rowKeys }
    val kept = previous?.rowKey?.takeIf { it in rowKeys }
    return ReturnPosition(
        identity = identity,
        index = listState.firstVisibleItemIndex,
        offset = listState.firstVisibleItemScrollOffset,
        rowKey = cursor ?: kept
    )
}
