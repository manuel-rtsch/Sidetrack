package io.github.manuelrtsch.sidetrack.playback

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.CloseRowActionsWhenDisposed
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocusState
import io.github.manuelrtsch.sidetrack.core.MediaRow
import io.github.manuelrtsch.sidetrack.core.RegisterRowFocus
import io.github.manuelrtsch.sidetrack.core.RowActionBarState
import io.github.manuelrtsch.sidetrack.core.delete
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberMediaRowMetrics
import io.github.manuelrtsch.sidetrack.core.rowActions
import io.github.manuelrtsch.sidetrack.core.rowFocusTarget
import io.github.manuelrtsch.sidetrack.playback.formatListDuration
import io.github.manuelrtsch.sidetrack.section
import io.github.manuelrtsch.sidetrack.ui.GUTTER_ANIM_MS
import io.github.manuelrtsch.sidetrack.ui.GUTTER_SLIDE
import io.github.manuelrtsch.sidetrack.ui.MeatballIcon
import io.github.manuelrtsch.sidetrack.ui.QueueIndication
import io.github.manuelrtsch.sidetrack.ui.QueueReorderState
import io.github.manuelrtsch.sidetrack.ui.RowActionSquare
import io.github.manuelrtsch.sidetrack.ui.RowGutterState
import io.github.manuelrtsch.sidetrack.ui.SidekitSwipeRow
import io.github.manuelrtsch.sidetrack.ui.SwipeAction
import io.github.manuelrtsch.sidetrack.ui.SwipeRevealGroup
import io.github.manuelrtsch.sidetrack.ui.gutterSquareFocus

/**
 * What a queue row reads: the collaborators that outlive the screen, and the few values the screen
 * recomputes every composition.
 *
 * The second half is snapshot state so the host itself can be remembered. A new host invalidates
 * every row that was handed it, so before this the whole visible tail recomposed on any transport
 * tick or focus move; now a row re-reads only the value it shows, and a row that shows none of them
 * skips. [bind] takes the screen's section of the frame, and runs before the rows compose, so they
 * read this frame's values rather than last frame's.
 */
internal class QueueRowHost(
    val listState: LazyListState,
    val reorder: QueueReorderState,
    val swipes: SwipeRevealGroup,
    val rowActions: RowActionBarState,
    /** Which row owns the gutter, shared with every other row list. */
    val gutters: RowGutterState,
    val firstUpcomingFocus: FocusRequester,
    val moreFocus: LoadMoreFocusState
) {
    /** The list index of upcoming slot 0: a row offsets its fade by it. */
    var firstQueueItem by mutableIntStateOf(0)
        private set

    /** True while the keypad lift is open: the gutter stays shut and the arrows take its place. */
    var reorderMode by mutableStateOf(false)
        private set

    var current by mutableStateOf<MediaItem?>(null)
        private set

    var lastIndex by mutableIntStateOf(0)
        private set

    // Read from gesture and key handlers, never from composition: no snapshot needed, and the
    // lambda a row holds must be the one the last committed pass made.
    var keepRowInBand: (Int, Any) -> Unit = { _, _ -> }
        private set
    var openRowActions: (Int, MediaItem) -> Unit = { _, _ -> }
        private set
    var onJump: (Int) -> Unit = {}
        private set

    fun bind(
        firstQueueItem: Int,
        reorderMode: Boolean,
        current: MediaItem?,
        lastIndex: Int,
        keepRowInBand: (Int, Any) -> Unit,
        openRowActions: (Int, MediaItem) -> Unit,
        onJump: (Int) -> Unit
    ) {
        this.firstQueueItem = firstQueueItem
        this.reorderMode = reorderMode
        this.current = current
        this.lastIndex = lastIndex
        this.keepRowInBand = keepRowInBand
        this.openRowActions = openRowActions
        this.onJump = onJump
    }
}

@Composable
internal fun QueueUpcomingRow(
    index: Int,
    item: MediaItem,
    key: String,
    host: QueueRowHost
) {
    val density = LocalDensity.current
    val selected = host.rowActions.selection?.key == key
    val rowFocus = remember { FocusRequester() }
    RegisterRowFocus(host.rowActions.rows, key, rowFocus)
    CloseRowActionsWhenDisposed(selected, host.rowActions)
    // Keyed on the row's identity, not its slot: the data reorders under the finger, and a slot
    // check would drop the lift for the frame before the new index is composed.
    val pickedUp = host.reorder.isLifted(key)
    // A swiped-open row already shows its Remove button; the gutter would be
    // a second copy of the same action.
    val focused = host.gutters.isOpen(key) && !pickedUp && !host.reorderMode && host.swipes.openKey == null
    val square = rememberMediaRowMetrics().height
    val targetGutter = when {
        pickedUp -> LiftedGutter
        focused -> square
        else -> 0.dp
    }
    // The gutter opens and closes rather than snapping: the row narrows as the
    // control slides in, and widens again as it leaves. The band waits for that
    // close before it starts gliding, so the sideways motion belongs to the row
    // alone and the two never read as one diagonal move.
    val gutter by animateDpAsState(targetGutter, tween(GUTTER_ANIM_MS), label = "gutter")
    val gutterAlpha by animateFloatAsState(
        if (targetGutter > 0.dp) 1f else 0f,
        tween(GUTTER_ANIM_MS),
        label = "gutterAlpha"
    )
    // The control stays composed while it fades out, so it has something to animate.
    val gutterMode = when {
        pickedUp -> GutterMode.Lifted
        focused -> GutterMode.Actions
        else -> null
    }
    var lastGutterMode by remember { mutableStateOf<GutterMode?>(null) }
    if (gutterMode != null) lastGutterMode = gutterMode
    val shownGutter = gutterMode ?: lastGutterMode
    val gutterPx = with(density) { gutter.toPx() }
    CompositionLocalProvider(LocalIndication provides QueueIndication) {
        Box(
            Modifier
                // The picked-up row is the thing being looked at: never fade it.
                .then(
                    if (pickedUp) {
                        Modifier
                    } else {
                        Modifier.listFade(host.listState, host.firstQueueItem + index)
                    }
                )
                .zIndex(if (pickedUp) 1f else 0f)
                .graphicsLayer {
                    // The queue reorders as the finger crosses each row, so only
                    // the picked-up row is offset: it is the one under the finger.
                    translationY = if (pickedUp) host.reorder.drawTranslation(key) else 0f
                    if (pickedUp) {
                        scaleX = 1.02f
                        scaleY = 1.02f
                    }
                }
        ) {
            SidekitSwipeRow(
                key = key,
                group = host.swipes,
                // A focused or picked-up row slides left to leave the gutter free
                // on its right; its width stays the same, as with a touch swipe.
                modifier = Modifier.graphicsLayer { translationX = -gutterPx },
                action = SwipeAction(
                    label = stringResource(R.string.a11y_actions_for, item.title),
                    icon = SidekitIcon.Apps,
                    iconRes = R.drawable.ic_more_horiz,
                    color = SidekitTheme.colors.surfaceA4,
                    onClick = { host.openRowActions(index, item) }
                ),
                // The gutter is the keypad's Remove; a second focus-revealed
                // delete square would crowd the same edge.
                revealOnFocus = false
            ) {
                MediaRow(
                    item,
                    Modifier
                        // The row's own requester first, as every gutter row does: the screen's
                        // registry can only put the cursor back on a row that carries one.
                        .focusRequester(rowFocus)
                        .onFocusChanged {
                            if (it.isFocused) {
                                host.gutters.rowFocused(key)
                                // Never fight a lift: the drag and the keypad both
                                // scroll the row themselves.
                                if (host.reorder.from == null) host.keepRowInBand(index, key)
                            } else {
                                host.gutters.rowUnfocused(key)
                            }
                        }
                        .then(
                            if (selected) {
                                Modifier.border(2.dp, SidekitTheme.colors.light, SidekitTheme.shapes.item)
                            } else {
                                Modifier
                            }
                        )
                        .then(
                            if (host.current == null && index == 0) {
                                Modifier.focusRequester(host.firstUpcomingFocus)
                            } else {
                                Modifier
                            }
                        )
                        .rowFocusTarget(host.moreFocus, index),
                    // The side control gets the right edge while it is visible.
                    trailing = if (gutter > 0.dp) null else formatListDuration(item.durationMs),
                    // Enter has one meaning on every row: play it now. The jump
                    // keeps what it passed queued behind the pick (see
                    // QueueRepository.jumpTo), so fast-forwarding never costs the
                    // user the tail they lined up. Reorder lives in Options, so
                    // the row body never turns into a menu.
                    onClick = { host.onJump(index) }
                )
            }
            // Composed only while the gutter has width, so a faded-out control
            // can never be tapped.
            if (gutter > 0.dp) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            alpha = gutterAlpha
                            translationX = (1f - gutterAlpha) * GUTTER_SLIDE.toPx()
                        },
                    contentAlignment = Alignment.CenterEnd
                ) {
                    when (shownGutter) {
                        // A lifted row shows the bare arrows, as Arrange apps does:
                        // the row is the thing being moved, the arrows show where.
                        GutterMode.Lifted -> Column(
                            Modifier.align(Alignment.CenterEnd).width(LiftedGutter),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (index > 0) ReorderArrow(up = true, size = LiftedIconSize)
                            if (index < host.lastIndex) ReorderArrow(up = false, size = LiftedIconSize)
                        }

                        // The square reports itself as the row, or the focus moving into it
                        // would close the gutter it is drawn in.
                        GutterMode.Actions -> RowActionSquare(
                            color = SidekitTheme.colors.surfaceA4,
                            label = stringResource(R.string.a11y_actions_for, item.title),
                            modifier = Modifier.gutterSquareFocus(key, host.gutters),
                            content = { MeatballIcon() },
                            onClick = { host.openRowActions(index, item) }
                        )

                        null -> Unit
                    }
                }
            }
        }
    }
}
