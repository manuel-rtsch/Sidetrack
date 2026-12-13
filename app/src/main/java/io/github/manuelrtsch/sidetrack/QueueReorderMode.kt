package io.github.manuelrtsch.sidetrack

import android.content.res.Resources
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import hrln.interactive.sidekit.design.action.SideAction
import io.github.manuelrtsch.sidetrack.ui.QueueReorderState
import io.github.manuelrtsch.sidetrack.ui.ReorderLift
import io.github.manuelrtsch.sidetrack.ui.RowGutterState
import io.github.manuelrtsch.sidetrack.ui.SwipeRevealGroup

/** How many frames a closed mode asks its row for the cursor before letting the bar keep it. */
private const val CURSOR_TRIES = 8

/** The row a list mode hands the cursor to when it closes, and the slot that row now stands in. */
private data class CursorHome(val key: Any, val index: Int)

/**
 * Reordering as a mode on one row: whether it is open, and the three ways in and out — start it on
 * a row, finish with the order the drop chose, or cancel back to where the row was picked up.
 */
internal class QueueReorderMode(
    val active: Boolean,
    val finish: () -> Unit,
    val cancel: () -> Unit,
    val start: (Int) -> Unit
)

/** The mode's own bar: Cancel puts the row back, Done keeps the order the drop chose. */
internal fun reorderBarActions(
    resources: Resources,
    cancel: () -> Unit,
    finish: () -> Unit
): List<SideAction> = listOf(
    SideAction.cancel(
        "cancelReorder",
        resources.getString(R.string.action_cancel),
        onClick = cancel
    ),
    SideAction(
        "doneReorder",
        resources.getString(R.string.action_done),
        contentDescription = resources.getString(R.string.a11y_finish_reordering),
        onClick = finish
    )
)

@Composable
internal fun rememberQueueReorderMode(
    reorder: QueueReorderState,
    listState: LazyListState,
    rowActions: RowActionBarState,
    gutters: RowGutterState,
    swipes: SwipeRevealGroup,
    currentId: String?,
    upcomingKeys: List<String>,
    visibleUpcomingSize: Int,
    firstQueueItem: Int,
    canReorder: Boolean,
    moveUpcoming: (Int, Int) -> Unit,
    onCommitReorder: () -> Unit,
    requestClearFocus: () -> Unit
): QueueReorderMode {
    var reorderMode by remember { mutableStateOf(false) }
    // What the keypad lift started against. If it no longer holds, the slot it names has another
    // row in it, so the mode abandons instead of moving a stranger (see [ReorderLift]).
    var lift by remember { mutableStateOf<ReorderLift?>(null) }
    // Where the cursor goes when the mode closes: the row it placed, or the row it put back.
    var cursorHome by remember { mutableStateOf<CursorHome?>(null) }
    // An append only adds keys past the slots the lift works in, so Load more is transparent to a
    // reorder in progress; a removal or an insert above them moves a slot and ends the mode.
    val liftIsIntact: () -> Boolean = {
        lift?.stillHolds(currentId, upcomingKeys) == true
    }
    // Leaving the mode hands the cursor to the row it was about, at the slot that row now stands
    // in. A mode that had no row to name leaves nothing focused: the list must not pick a neighbour
    // for the user. Nothing about the order changes here; each way out decides that for itself.
    val leaveReorderMode: (CursorHome?) -> Unit = { home ->
        reorder.end()
        reorderMode = false
        lift = null
        gutters.focusedKey = null
        cursorHome = home
        if (home == null) requestClearFocus()
    }
    val finishReorder: () -> Unit = {
        if (reorderMode) {
            // Only a real move makes the hand-picked order authoritative. Pressing Done without
            // moving must not silently turn shuffle off.
            val moved = reorder.hasMoved
            val key = reorder.liftedKey()
            val placed = reorder.from
            leaveReorderMode(if (key != null && placed != null) CursorHome(key, placed) else null)
            if (moved) onCommitReorder()
        }
    }
    val cancelReorder: () -> Unit = {
        if (reorderMode) {
            val moved = reorder.hasMoved
            val key = reorder.liftedKey()
            val origin = reorder.origin
            val current = reorder.from
            val sameQueue = liftIsIntact()
            val restores = moved && sameQueue && current != null && origin >= 0 && current != origin
            // Cancelling puts the row back where it was picked up, so that is where the cursor
            // goes; when the queue changed underneath the lift there is no origin left to point at.
            leaveReorderMode(
                if (key == null) {
                    null
                } else {
                    CursorHome(key, if (restores) origin else current ?: origin)
                }
            )
            if (moved) {
                if (restores) {
                    moveUpcoming(current, origin)
                } else {
                    // The queue changed underneath the lift; the old origin no longer exists.
                    onCommitReorder()
                }
            }
        }
    }
    // A reorder must not survive the queue changing underneath it. Keep whatever was already
    // picked (if anything) and leave the mode; moving back to a stale index could target another
    // track, and cancelling the lift would discard an order the user did choose.
    LaunchedEffect(currentId, visibleUpcomingSize) {
        if (!reorderMode) return@LaunchedEffect
        if (liftIsIntact()) return@LaunchedEffect
        finishReorder()
    }
    // Reordering is a mode on one row, so the cursor belongs on that row. The reorder bar replaces
    // the row bar in the same frame and takes the cursor as it composes, and a step recomposes the
    // row's slot; the row is asked for the focus until it has it. Keyed by the row, not the slot, so
    // the request follows the track the user picked instead of the place it started in.
    val liftedKey = reorder.liftedKey()
    LaunchedEffect(reorderMode, liftedKey, reorder.from) {
        if (!reorderMode || liftedKey == null) return@LaunchedEffect
        // The bar the mode replaced keeps the cursor for the frame it leaves in, so the row is
        // asked once the frame that moved it has been applied.
        withFrameNanos { }
        if (gutters.focusedKey != liftedKey) rowActions.rows.request(liftedKey)
    }
    // A row the list has not composed has no requester to ask, and a long move can leave the row
    // that was placed pages away from the viewport, so it is scrolled in before the cursor is asked
    // for it. The row above is the target, as in the mode itself: Sidekit parks a focused row one
    // place down, and scrolling to that neighbour keeps the cursor from moving the list again.
    LaunchedEffect(cursorHome) {
        val home = cursorHome ?: return@LaunchedEffect
        cursorHome = null
        val composed = listState.layoutInfo.visibleItemsInfo.any { it.key == home.key }
        if (!composed) {
            val last = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            listState.scrollToItem((firstQueueItem + home.index - 1).coerceIn(0, last))
            withFrameNanos { }
        }
        // The bar swaps its buttons out in the frame the mode ends and can take the cursor back on
        // the way: the row is asked until it reports the focus, and the loop leaves as soon as it
        // has it, so an answer that already landed is not re-asked.
        repeat(CURSOR_TRIES) {
            val cursor = gutters.focusedKey
            if (cursor == home.key) return@LaunchedEffect
            // A cursor that has arrived on another row is the user's: leave it where they put it.
            if (cursor != null) return@LaunchedEffect
            if (rowActions.rows.request(home.key)) {
                // A row that kept the focus through the mode reports no change, so the request's
                // success is what says the cursor is on it: publish it for the gutter to settle on.
                gutters.rowFocused(home.key)
                return@LaunchedEffect
            }
            withFrameNanos { }
        }
    }
    val startReorderAt: (Int) -> Unit = { requested ->
        if (canReorder && !reorderMode) {
            swipes.closeAll()
            rowActions.close()
            val target = requested.coerceIn(0, visibleUpcomingSize - 1)
            val targetKey = upcomingKeys[target]
            val offset = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == targetKey }
                ?.offset ?: 0
            lift = ReorderLift.of(currentId, upcomingKeys)
            reorder.begin(
                target,
                visibleUpcomingSize,
                offset.toFloat(),
                keypad = true,
                key = targetKey
            )
            reorderMode = true
        }
    }
    return QueueReorderMode(reorderMode, finishReorder, cancelReorder, startReorderAt)
}
