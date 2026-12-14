package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.zIndex
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.LibraryEntry
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.app.EndOfListEgg
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocusState
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.MediaListRow
import io.github.manuelrtsch.sidetrack.core.MediaRowActions
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.TrackRows
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.mediaContentType
import io.github.manuelrtsch.sidetrack.core.mediaRowKeys
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.prefetchOnFocus
import io.github.manuelrtsch.sidetrack.core.requesterFor
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.ui.ListFocusGlide
import io.github.manuelrtsch.sidetrack.ui.ListReorderState
import io.github.manuelrtsch.sidetrack.ui.LocalListLift
import io.github.manuelrtsch.sidetrack.ui.RowGutterState
import io.github.manuelrtsch.sidetrack.ui.listReorderGestures
import io.github.manuelrtsch.sidetrack.ui.reorderLiftDraw

// The body both category screens draw: the square category row as the first list item, one media
// row per item with the fade, the cursor and the prefetch each of them needs, and the pagination
// footer. Library and Search differ in where their items come from and what their branches look
// like, not in how a category's list is drawn, so the drawing lives once here and each screen keeps
// only its own policy. See docs/todo/open.md for the viewport wrappers still to fold together.

/**
 * One category's pagination, as the footer needs it.
 *
 * The two screens keep this state in different shapes — the Library has one open page, Search has
 * five result lists with a set of scopes per flag — so the list itself is handed the answer rather
 * than the state it came from.
 */
internal class CategoryPageState(
    /** Whether the service has another page behind this one. */
    val hasMore: Boolean,
    /** A page is in flight: the footer shows the record instead of its arrow. */
    val morePending: Boolean,
    /** The last page did not arrive. The rows stay; the footer becomes the retry. */
    val moreFailed: Boolean,
    /** What the footer says, e.g. "More albums". */
    val moreLabel: String,
    /** Asks for the next page. */
    val onLoadMore: () -> Unit
)

/**
 * A category's media list: the category row in slot zero, the page's rows below it, and the footer
 * past them.
 *
 * [items] is what this category currently holds, in display order. [categoryRow] receives the
 * modifier the row needs in the list (its fade, and the gap under it) rather than the screen
 * applying it, because the same row is drawn outside the list on a status page and must not be
 * faded there. [empty] draws the page's "nothing here" row inside the list, where a screen has one;
 * a screen that draws its empty state as a whole-page surface keeps it and never reaches here.
 */
@Composable
internal fun CategoryMediaList(
    padding: PaddingValues,
    listState: LazyListState,
    rows: TrackRows,
    gutters: RowGutterState,
    saved: SavedUiState,
    playback: PlaybackUiState,
    actions: MediaRowActions,
    items: List<Any>,
    page: CategoryPageState,
    moreFocus: LoadMoreFocusState,
    /** The row that takes the cursor back after a category switch, or null when none was recorded. */
    restoreFocusIndex: Int?,
    restoreFocus: FocusRequester,
    /** Up from the first row asks for the category row; see [returnToCategoryRow]. */
    firstRowModifier: Modifier,
    /** The held-arrow switch the viewport attaches to a row body. */
    holdSwitch: Modifier,
    /** The square category buttons, in the list's own slot. */
    categoryRow: @Composable (Modifier) -> Unit,
    /**
     * Non-null while a reorder owns the list. The rows follow the lift, the list stops gliding to
     * the focused row, and the pagination footer waits until the mode ends.
     */
    reorder: ListReorderState? = null,
    /** A drop moved one reorderable slot to another. */
    onReorderMove: (Int, Int) -> Unit = { _, _ -> },
    /** A finger picked a row up; the screen closes its other surfaces. */
    onReorderPickUp: () -> Unit = {},
    /** A tap on a row body picks that row up instead of leaving the screen. */
    onReorderClick: ((Any) -> Unit)? = null,
    /** The page's in-list empty row; null on a screen that draws its empty state elsewhere. */
    empty: (@Composable (Modifier) -> Unit)? = null,
    /** False where the duration is not part of the decision, such as search. */
    showDuration: Boolean = true,
    /** True where the list must say which rows are saved; search, where the page does not. */
    showMembership: Boolean = false
) {
    LoadMoreFocus(
        moreFocus,
        listState,
        items.size,
        page.morePending,
        firstItemListIndex = FIRST_CONTENT_ROW_INDEX
    )
    val rowKeys = remember(items) { mediaRowKeys(items) }
    // The category row and the media rows draw from two different gutter states, so both drive
    // the same list motion. A reorder moves the rows itself (and the band tracks the lift), so the
    // focus glide must stay out of the way while the mode is open.
    val focusSpec = if (reorder != null) {
        Modifier
    } else {
        ListFocusGlide(padding, listState, rows.focus, gutters)
    }
    val reorderGestures = if (reorder != null) {
        Modifier.listReorderGestures(
            state = reorder,
            firstItem = FIRST_CONTENT_ROW_INDEX,
            count = items.size,
            onPickUp = onReorderPickUp,
            onDrop = onReorderMove
        )
    } else {
        Modifier
    }
    CompositionLocalProvider(LocalListLift provides reorder) {
        SidekitList(
            padding,
            modifier = focusSpec.then(reorderGestures),
            state = listState,
            focusScroll = false
        ) {
            // The category row is the first list item, not a header above the list: it scrolls away
            // with the content and shares the list fade with the rows below it. While a reorder
            // owns the list its five buttons are not a destination, so the slot stays empty to
            // keep every media row's list index unchanged.
            item(key = "filters") {
                if (reorder == null) {
                    categoryRow(
                        Modifier.listFade(listState, CATEGORY_ROW_LIST_INDEX)
                            .padding(bottom = SidekitTheme.spacing.pageGap)
                    )
                }
            }
            if (items.isEmpty()) {
                if (empty != null) {
                    item(key = "empty") {
                        empty(Modifier.listFade(listState, FIRST_CONTENT_ROW_INDEX))
                    }
                }
                return@SidekitList
            }
            itemsIndexed(
                items,
                key = { index, _ -> rowKeys[index] },
                contentType = { _, item -> mediaContentType(item) }
            ) { index, item ->
                var modifier: Modifier = Modifier.listFade(
                    listState,
                    FIRST_CONTENT_ROW_INDEX + index
                )
                // Up from the first row cannot climb to a category row the reorder hides.
                if (index == 0 && reorder == null) modifier = modifier.then(firstRowModifier)
                if (reorder != null) {
                    val lifted = reorder.isLifted(rowKeys[index])
                    modifier = modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .reorderLiftDraw(reorder, rowKeys[index], liftedScale = 1.02f)
                }
                // Only a page that has one is warmed: a track has no page of its own.
                val entry = item as? LibraryEntry
                modifier = modifier.prefetchOnFocus(
                    key = rowKeys[index],
                    enabled = entry is Album || entry is Playlist || entry is Show
                ) {
                    if (entry != null) actions.onPrefetch(entry)
                }
                MediaListRow(
                    key = rowKeys[index],
                    item = item,
                    modifier = modifier,
                    bodyModifier = holdSwitch,
                    rows = rows,
                    gutters = gutters,
                    playback = playback,
                    reorderClick = if (reorder != null) onReorderClick else null,
                    // Every row carries its own focus target, so the load-more requester travels with
                    // a row instead of riding a wrapper that has no focusable. A restored row takes
                    // the shared restore requester.
                    focusRequester = if (index == restoreFocusIndex) {
                        restoreFocus
                    } else {
                        moreFocus.requesterFor(index)
                    },
                    showDuration = showDuration,
                    saved = saved,
                    actions = actions
                )
            }
            if (page.hasMore && reorder == null) {
                item(key = "more") {
                    LoadMoreRow(
                        page.moreLabel,
                        page.morePending,
                        onLoadMore = {
                            moreFocus.onLoadMore(items.size)
                            page.onLoadMore()
                        },
                        // The footer sits one slot past the last row, which is the category row plus
                        // the page. The offset is computed here rather than carried in a counter: the
                        // lazy DSL runs an item's content later, so a mutated index would fade by the
                        // wrong one.
                        Modifier.listFade(listState, FIRST_CONTENT_ROW_INDEX + items.size),
                        focusState = moreFocus,
                        failed = page.moreFailed
                    )
                }
            } else if (reorder == null) {
                // The end earned an egg only when the page was long enough to deserve one.
                item(key = "egg") {
                    EndOfListEgg(items.size)
                }
            }
        }
    }
}
