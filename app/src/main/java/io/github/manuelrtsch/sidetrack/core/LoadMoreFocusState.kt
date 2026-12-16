package io.github.manuelrtsch.sidetrack.core

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.SidekitTile
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.ui.LinkArrow
import io.github.manuelrtsch.sidetrack.ui.ListCursorState
import io.github.manuelrtsch.sidetrack.ui.VinylSpinner
import io.github.manuelrtsch.sidetrack.ui.rowLinkArrowInset

/**
 * A compact navigation row for list-level actions such as "See more", "Search in" and the
 * pagination footer. It mirrors Sidekit's compact item on the same primitives, because the SDK
 * draws its link arrow at `spacing.iconSize` and Sidetrack rows share a narrower one.
 *
 * [linkArrow] defaults to showing the arrow only when the row has no [secondary] value beside it:
 * a row that already shows something on the right ("Search in" with its scope) reads as a value,
 * not as a link. A footer that reports a status in [secondary] passes `true` to keep its arrow.
 * A row that cannot be pressed never shows one.
 *
 * The row keeps Sidekit's item inset on the leading edge, where these labels have always sat. Its
 * trailing inset is [rowLinkArrowInset], the gap that leaves the loading record equal space above,
 * right and below in a compact row; content rows use the same value, so arrows and the spinner
 * form one column down the screen. Rows that live among Sidekit items (Search's "Search in") pass
 * [endPadding] instead.
 *
 * [loading] puts the record spinner where the arrow sits and takes the arrow away for the duration.
 * A footer that says "Loading…" in words has a title of unknown length beside it, so the words
 * were the first thing to be truncated at exactly the moment the row had something to say. The
 * spinner is a fixed square: it cannot be squeezed, and it reads the same on every list. While it
 * turns the row shows one picture, the record, rather than a record beside an arrow that does
 * nothing until the page has arrived.
 */
@Composable
fun TerminalRow(
    label: String,
    modifier: Modifier = Modifier,
    secondary: String? = null,
    /** Overrides the muted trailing value, e.g. on a coloured surface where it would disappear. */
    secondaryColor: Color? = null,
    loading: Boolean = false,
    linkArrow: Boolean = secondary == null && !loading,
    /** Leading inset; Sidekit's item padding, where a footer's label has always sat. */
    startPadding: Dp = SidekitTheme.spacing.itemPadding,
    /** Trailing inset; the arrow slot's square inset, shared with the content rows. */
    endPadding: Dp = rowLinkArrowInset(),
    onClick: (() -> Unit)? = null
) {
    // A terminal row is a destination or a status, not a state, so it wears the ordinary row
    // surface. The green it used to carry made "Load more", "Couldn't load playlists" and
    // "No playlists you can add to" all look like something had been saved.
    SidekitTile(
        modifier.fillMaxWidth().height(SidekitTheme.spacing.compactRowHeight),
        onClick = onClick,
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            Modifier.fillMaxHeight().padding(start = startPadding, end = endPadding),
            verticalAlignment = Alignment.CenterVertically,
            // No gap before an arrow: the chevron's cropped box is already only its ink, and the
            // title is weighted below, so the row never spends width on empty space it could use
            // for the label. A value beside the label keeps the ordinary gap.
            horizontalArrangement = Arrangement.spacedBy(
                if (secondary == null && !loading) 0.dp else SidekitTheme.spacing.itemContentGap
            )
        ) {
            SidekitText(
                label,
                // While loading, or with nothing on the right to pair with, the label takes the
                // slack. With a value beside it the value is the part that needs the width.
                if (secondary == null || loading) Modifier.weight(1f) else Modifier,
                style = SidekitTheme.typography.bodySmall,
                maxLines = 1
            )
            if (loading) {
                // The label above carries the weight while loading, so the spinner is pushed to the
                // end of the row: the arrow's slot, held by the thing that is actually happening.
                VinylSpinner(describeAs = stringResource(R.string.status_loading))
            } else if (secondary != null) {
                SidekitText(
                    secondary,
                    Modifier.weight(1f),
                    style = SidekitTheme.typography.small,
                    // Compact rows sit on the success fill, where the muted surface tone has
                    // almost no contrast. The value is as bright as the label beside it.
                    color = secondaryColor ?: SidekitTheme.colors.light,
                    maxLines = 1,
                    textAlign = TextAlign.End
                )
            }
            if (linkArrow && !loading && onClick != null) {
                // The cropped chevron is its own slot: no flexible Box around it, so the title
                // keeps the width the old 30 dp box reserved.
                LinkArrow()
            }
        }
    }
}

/**
 * Keeps the keypad on the Load more row while the next page is in flight, then hands focus to the
 * first row the page added. A Load more row that turns non-clickable while loading is no longer
 * focusable, so Compose drops focus and the next focus search lands somewhere up the list.
 */
@Stable
class LoadMoreFocusState {
    private var pendingFrom: Int? = null

    /** The data index of the first row the last page added, while it still needs focus. */
    var targetIndex: Int? by mutableStateOf(null)
        private set

    val moreFocus = FocusRequester()
    val firstNewFocus = FocusRequester()

    /** Call before requesting the next page, with the number of rows currently shown. */
    fun onLoadMore(itemCount: Int) {
        pendingFrom = itemCount
    }

    /** Call whenever the row count or the loading flag changes. */
    fun onItems(itemCount: Int, loading: Boolean) {
        val from = pendingFrom ?: return
        if (loading) return
        pendingFrom = null
        if (itemCount > from) targetIndex = from
    }

    fun clearTarget() {
        targetIndex = null
    }

    /** Forget a page that was requested for a list that is no longer on screen. */
    fun reset() {
        pendingFrom = null
        targetIndex = null
    }
}

@Composable
fun rememberLoadMoreFocus(): LoadMoreFocusState = remember { LoadMoreFocusState() }

/** The modifier for the row at [state]'s [index] that should take focus after a page loads. */
fun Modifier.rowFocusTarget(state: LoadMoreFocusState, index: Int): Modifier = if (index ==
    state.targetIndex
) {
    focusRequester(state.firstNewFocus)
} else {
    this
}

/**
 * The requester for the row at [index] that should take focus after a page loads, or null. Row
 * wrappers that hide their focusable element behind another layout pass pass this down instead of
 * putting [rowFocusTarget] on the wrapper, where it would have no focus target to attach to.
 */
fun LoadMoreFocusState.requesterFor(index: Int): FocusRequester? = if (index ==
    targetIndex
) {
    firstNewFocus
} else {
    null
}

/**
 * Watches [itemCount] and [loading] for a page requested through [state], then scrolls to the
 * first new row and focuses it. [firstItemListIndex] is the list index of data row 0, so the
 * effect can scroll to a row that the lazy list has not composed yet.
 */
@Composable
fun LoadMoreFocus(
    state: LoadMoreFocusState,
    listState: LazyListState,
    itemCount: Int,
    loading: Boolean,
    firstItemListIndex: Int
) {
    LaunchedEffect(itemCount, loading) { state.onItems(itemCount, loading) }
    LaunchedEffect(state.targetIndex) {
        val index = state.targetIndex ?: return@LaunchedEffect
        listState.scrollToItem(firstItemListIndex + index)
        // The scroll composes the row; give the frame a chance to attach the requester.
        repeat(3) {
            withFrameNanos { }
            if (runCatching { state.firstNewFocus.requestFocus() }.isSuccess) {
                state.clearTarget()
                return@LaunchedEffect
            }
        }
        state.clearTarget()
    }
}

/**
 * The cursor's version of the same rule: the page's first new row is where the list's own cursor
 * goes, so the row that arrives is focused and parked by the one owner every other key move uses.
 */
@Composable
fun LoadMoreFocus(
    state: LoadMoreFocusState,
    cursor: ListCursorState,
    itemCount: Int,
    loading: Boolean,
    firstItemListIndex: Int
) {
    LaunchedEffect(itemCount, loading) { state.onItems(itemCount, loading) }
    LaunchedEffect(state.targetIndex) {
        val index = state.targetIndex ?: return@LaunchedEffect
        state.clearTarget()
        cursor.moveTo(firstItemListIndex + index)
    }
}

/**
 * The one pagination footer every list uses. It only asks for the next batch when the user
 * presses it, so a list never fetches or composes rows the user has not asked to see.
 *
 * [failed] is the page's failure, not the list's: the rows above stay and the footer stays
 * pressable, because a page that did not arrive says nothing about the pages behind it. The retry
 * is a press like any other, never a scroll: a footer that refetched on approach would loop on a
 * dead endpoint.
 */
@Composable
fun LoadMoreRow(
    label: String,
    loading: Boolean,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    focusState: LoadMoreFocusState? = null,
    failed: Boolean = false
) {
    // The caller's modifier (the list fade) belongs to the whole footer, including the space
    // below it; the focus requester belongs to the tile, which is the focusable element. A
    // requester on the wrapper would have nothing to attach to.
    val focusModifier = if (focusState != null) {
        Modifier.focusRequester(focusState.moreFocus)
    } else {
        Modifier
    }
    // The list's cursor is what stops a held Down on the footer: the footer is the last index the
    // cursor may stand on, and only a fresh press falls through to the action bar.
    Column(modifier.fillMaxWidth()) {
        TerminalRow(
            // While the retry runs the row is the plain footer again: the spinner carries the state.
            if (failed && !loading) stringResource(R.string.list_load_more_failed) else label,
            modifier = focusModifier.listEndPadding(),
            loading = loading,
            // The arrow is only for the idle row; TerminalRow swaps the spinner into its slot while
            // the page is in flight, so the footer never shows both.
            linkArrow = true,
            // Keep the row clickable while the page is in flight. A non-clickable row is not
            // focusable, so turning it off would drop the keypad and let focus search land up the
            // list. The view model ignores a second press; the local pages simply load another
            // page.
            onClick = if (loading) ({}) else onLoadMore
        )
        // The trailing air belongs to the modifier's listEndPadding, applied where the row ends a
        // list — the same single place every terminal row carries it.
    }
}

/**
 * The one trailing air of a list. Every list that ends at a terminal row — a see-more, a status
 * footer, a pagination footer — passes half a row through its modifier, so the last row never
 * sits hard against the action bar's cover, where the list fade has already taken most of the
 * space away.
 *
 * The egg is the exception that handles its own padding, so a list that ends with
 * [EndOfListEgg] passes nothing here.
 */
@Composable
fun Modifier.listEndPadding(): Modifier =
    padding(bottom = SidekitTheme.spacing.compactRowHeight / 2)

/**
 * A shallow terminal row that loads the next page only when the user presses it.
 *
 * Where the row ends the list, the list's cursor stops a held Down on it; a row placed above more
 * rows (the artist page's "All songs" above its albums) is just another item the cursor walks
 * through, which is why nothing here has to say which of the two it is.
 */
@Composable
fun SeeMoreRow(
    label: String,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TerminalRow(
        label,
        modifier = modifier,
        loading = loading,
        linkArrow = true,
        // Same rule as the Load more row: a row that turns non-clickable while loading also stops
        // being focusable, which drops the keypad off the footer.
        onClick = if (loading) ({}) else onClick
    )
}
