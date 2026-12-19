package io.github.manuelrtsch.sidetrack.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.R

/** How many frames a closed mode asks its row for the cursor before letting the bar keep it. */
private const val CURSOR_TRIES = 8

/** The verb the Library and the queue use for their mode: Ordering and Moving respectively. */
internal enum class ReorderFinish { Ordering, Moving }

/**
 * The row a reorder mode hands the cursor to when it closes, and the slot that row now stands in.
 * A shared shape so every reorderable list returns focus the way the queue does.
 */
internal data class ReorderCursorHome(val key: Any, val index: Int)

/**
 * The Cancel/Done bar a reorder mode shows in place of the list's normal actions. The caller keeps
 * the commit behavior: Done persists or discards according to that list's own contract.
 */
@Composable
internal fun reorderModeActions(
    finish: ReorderFinish,
    onCancel: () -> Unit,
    onFinish: () -> Unit
): List<SideAction> {
    val resources = LocalContext.current.resources
    val done = when (finish) {
        ReorderFinish.Ordering -> R.string.a11y_finish_ordering
        else -> R.string.a11y_finish_moving
    }
    return listOf(
        SideAction.cancel(
            "cancelReorder",
            resources.getString(R.string.action_cancel),
            onClick = onCancel
        ),
        SideAction(
            "doneReorder",
            resources.getString(R.string.action_done),
            SidekitIcon.Check,
            iconAtEnd = true,
            contentDescription = resources.getString(done),
            onClick = onFinish
        )
    )
}

/** Back cancels a list reorder mode instead of leaving the screen. */
@Composable
internal fun ReorderModeBackHandler(active: Boolean, onCancel: () -> Unit) {
    BackHandler(enabled = active) { onCancel() }
}

/**
 * Puts the cursor on the row a reorder mode opens on, once the list has composed it. The list is
 * parked at the head first, because the row that names the mode's first slot may be off screen.
 */
@Composable
internal fun ReorderInitialFocus(
    key: Any?,
    listState: LazyListState,
    firstItem: Int,
    focusedKey: () -> Any?,
    requestRow: (Any) -> Boolean,
    onHandled: () -> Unit
) {
    LaunchedEffect(key, listState, firstItem) {
        val target = key ?: return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.key == target }) {
            listState.requestScrollToItem(firstItem)
            withFrameNanos { }
        }
        repeat(CURSOR_TRIES) {
            // Keep asking until the row reports the focus, not merely until the request lands: the
            // bar the mode just replaced can take the cursor back on the frame it recomposes.
            requestRow(target)
            withFrameNanos { }
            if (focusedKey() == target) {
                onHandled()
                return@LaunchedEffect
            }
        }
        onHandled()
    }
}

/**
 * Hands the cursor back to the row a reorder mode was about, once the list has composed it.
 *
 * A long move can leave the row outside the viewport, so the row above is scrolled in first: the
 * list parks a focused row one place down, and targeting that neighbour keeps the focus request
 * from moving the list again. The request is retried for a few frames because the bar the mode
 * replaced can take the cursor back on the frame it leaves in. A cursor that arrived elsewhere in
 * the meantime belongs to the user and is never stolen.
 *
 * @param firstItem the list index of reorderable slot 0.
 */
@Composable
internal fun ReorderCursorReturn(
    home: ReorderCursorHome?,
    listState: LazyListState,
    firstItem: Int,
    focusedKey: () -> Any?,
    requestRow: (Any) -> Boolean,
    publishFocus: (Any) -> Unit,
    onHandled: () -> Unit
) {
    LaunchedEffect(home, listState, firstItem) {
        val target = home ?: return@LaunchedEffect
        onHandled()
        val composed = listState.layoutInfo.visibleItemsInfo.any { it.key == target.key }
        if (!composed) {
            val last = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            listState.scrollToItem((firstItem + target.index - 1).coerceIn(0, last))
            withFrameNanos { }
        }
        repeat(CURSOR_TRIES) {
            val cursor = focusedKey()
            if (cursor == target.key) return@LaunchedEffect
            // A cursor that has arrived on another row is the user's: leave it where they put it.
            if (cursor != null) return@LaunchedEffect
            if (requestRow(target.key)) {
                // A row that kept the focus through the mode reports no change, so the request's
                // success is what says the cursor is on it: publish it for the gutter to settle on.
                publishFocus(target.key)
                return@LaunchedEffect
            }
            withFrameNanos { }
        }
    }
}
