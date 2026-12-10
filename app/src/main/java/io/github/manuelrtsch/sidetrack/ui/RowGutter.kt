package io.github.manuelrtsch.sidetrack.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.rememberMediaRowMetrics
import io.github.manuelrtsch.sidetrack.playback.LiftArrows
import io.github.manuelrtsch.sidetrack.playback.LiftedGutter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** How far a left swipe must travel before it reveals the gutter. */
private val SWIPE_REVEAL_THRESHOLD = 36.dp

/**
 * Which row of a list is showing its gutter, and why. The state is per list, not per row, so one row
 * at a time is open and every gutter in the app opens the same way.
 *
 * Two reveals behave differently on purpose:
 * - Focus waits for the settle, so scrubbing Up/Down does not flash buttons on every row it passes,
 *   and the square stays while the focus is on the row or inside its own gutter.
 * - A left swipe reveals immediately, since a touch screen has no focus border to wait for, and the
 *   square stays until dismissed. The queue uses the same swipe, so no second gesture is needed.
 */
@Stable
open class RowGutterState(private var listState: LazyListState? = null) {
    /** The row holding focus, or null. */
    var focusedKey: Any? by mutableStateOf(null)
        internal set

    /** The focused row whose gutter is open, once the focus has settled. */
    var openKey: Any? by mutableStateOf(null)
        internal set

    /** The row revealed by a left swipe, or null. */
    var touchedKey: Any? by mutableStateOf(null)
        internal set

    /** The row whose gutter square holds the keypad focus, or null while the row itself does. */
    var gutterFocusedKey: Any? by mutableStateOf(null)
        internal set

    /**
     * True while a list-level mode owns the rows, such as the Library's reorder. The gutters stay
     * shut because their squares would sit under the same finger the mode is using.
     */
    var suspended: Boolean by mutableStateOf(false)

    /**
     * The row whose gutter closed because the focus moved on. The list waits for that close before
     * it starts gliding, so the sideways motion belongs to the row alone and the two never read as
     * one diagonal move.
     */
    var focusClosingKey: Any? by mutableStateOf(null)
        internal set

    /**
     * True while [key]'s square should be showing. A swipe reveal is exclusive: swiping one row
     * while the focus sits on another would otherwise open two gutters.
     */
    fun isOpen(key: Any): Boolean {
        if (suspended) return false
        val touched = touchedKey
        return if (touched != null) touched == key else openKey == key
    }

    /**
     * True while [key]'s extra detail, such as an episode's notes, should be showing. A key move
     * only opens it once the focus has crossed into the gutter square itself; a swipe opens it as
     * soon as the square is revealed, since there is no focus ring to wait for.
     */
    fun isDetailOpen(key: Any): Boolean = !suspended && (touchedKey == key || (openKey == key && gutterFocusedKey == key))

    /** Marks [key]'s gutter square as the keypad's current target. */
    fun gutterFocused(key: Any) {
        gutterFocusedKey = key
    }

    /** Clears [key]'s square focus once the keypad leaves it. */
    fun gutterUnfocused(key: Any) {
        if (gutterFocusedKey == key) gutterFocusedKey = null
    }

    fun rowFocused(key: Any) {
        // The keypad takes over: a swipe elsewhere yields as soon as the focus lands on another row.
        if (touchedKey != null && touchedKey != key) touchedKey = null
        // Mark the open gutter now, while the row that owns it is still known. The list can then
        // wait for that close before it starts to glide, instead of snapping the row shut.
        val open = openKey
        if (focusedKey != key && open != null && open != key) {
            focusClosingKey = open
            openKey = null
        }
        focusedKey = key
    }

    fun rowUnfocused(key: Any) {
        if (focusedKey == key) focusedKey = null
    }

    /**
     * A left swipe on [key]. Deliberately not debounced: crossing the reveal threshold was a
     * deliberate act, and the square is the only feedback it gets.
     */
    fun reveal(key: Any) {
        // Drop whatever the focus had open: a pending settle would otherwise open the focused row's
        // gutter a frame later, beside this one.
        if (openKey != key) openKey = null
        // A finger opened this one; the row that was closing for a key move is no longer the
        // gesture being followed.
        focusClosingKey = null
        touchedKey = key
    }

    /** Dismisses the swipe reveal, either for one row or for whichever row has it. */
    fun touchDismissed(key: Any? = null) {
        if (key == null || touchedKey == key) touchedKey = null
    }

    /**
     * Attaches the list this state's rows live in. [rememberRowGutterState] takes it directly when
     * the state is made beside the list; a screen that remembers its row state before the scaffold
     * attaches it from [ListFocusGlide] instead, and the settle can still wait for the glide.
     */
    fun attachListState(state: LazyListState) {
        listState = state
    }

    /** Suspends while the list is gliding, so the next square appears once the motion is over. */
    internal suspend fun awaitScrollIdle() {
        val state = listState ?: return
        withTimeoutOrNull(600) {
            snapshotFlow { state.isScrollInProgress }.first { !it }
        }
    }
}

/**
 * Remembers a list's gutter state and settles the focus into it.
 *
 * Pass the list's [LazyListState] where the list animates its own focus scroll: the square then
 * waits for that glide to finish instead of sliding in halfway through it.
 */
@Composable
fun rememberRowGutterState(listState: LazyListState? = null): RowGutterState {
    val state = remember(listState) { RowGutterState(listState) }
    state.Settle()
    return state
}

/**
 * The shared row shell for a focus/swipe gutter. It owns the slide animation, the swipe reveal and
 * the tap-to-dismiss overlay; callers provide the row content and its one gutter square.
 *
 * A row has exactly one gutter square. The slot is a single composable rather than a list or a
 * count so a second one cannot be added by accident: the gutter is a shortcut into the row's
 * actions, and everything past that first press belongs in the contextual bar.
 */
@Composable
fun GutterRow(
    key: Any,
    state: RowGutterState,
    modifier: Modifier = Modifier,
    content: @Composable (gutterVisible: Boolean) -> Unit,
    square: @Composable () -> Unit
) {
    val squareSize = rememberMediaRowMetrics().height
    // A lifted row owns the same edge: the square gives way to the two bare arrows, and the row
    // slides left by their narrower width instead of the square's. Nothing else about the row
    // changes, so a list that can reorder reads like the queue while it is being arranged.
    val lift = LocalListLift.current?.takeIf { it.isLifted(key) }
    val lifted = lift != null
    val open = state.isOpen(key) || lifted
    val density = LocalDensity.current
    val targetPx = with(density) { (if (lifted) LiftedGutter else squareSize).toPx() }
    // Closing for a key step and for a touch are the same slide: the list waits for a key close,
    // so the width and the square should take the same time the wait reserves.
    //
    // The slide is driven by an [Animatable] read inside graphicsLayer, not by an animated state
    // read in composition. A row is rebuilt every frame otherwise, which is most of the cost of a
    // key move; here only the layer redraws. The content still needs a boolean (it swaps the
    // duration for nothing), so that flag changes only when the slide starts and ends.
    val gutter = remember { Animatable(if (open) targetPx else 0f) }
    var gutterVisible by remember { mutableStateOf(open) }
    LaunchedEffect(open, targetPx) {
        if (open) gutterVisible = true
        gutter.animateTo(if (open) targetPx else 0f, tween(GUTTER_ANIM_MS))
        if (!open) gutterVisible = false
    }
    val gutterAlpha = if (targetPx > 0f) (gutter.value / targetPx).coerceIn(0f, 1f) else 0f
    val view = LocalView.current
    var rowHeightPx by remember { mutableStateOf(0) }
    val rowHeight = if (rowHeightPx > 0) with(density) { rowHeightPx.toDp() } else squareSize
    Box(modifier) {
        Box(
            Modifier
                .graphicsLayer { translationX = -gutter.value }
                .onSizeChanged { rowHeightPx = it.height }
                .rowSwipeReveal {
                    if (state.touchedKey != key) {
                        view.armedHaptic()
                        state.reveal(key)
                    }
                }
        ) {
            content(gutterVisible)
        }
        // While a swipe holds the gutter open, a tap on the row closes it rather than starting the
        // item, which is the same contract a swiped-open row had.
        if (state.touchedKey == key && gutterVisible) {
            Box(
                Modifier
                    .matchParentSize()
                    .pointerInput(key) {
                        detectTapGestures { state.touchDismissed(key) }
                    }
            )
        }
        // Composed only while the gutter is open or sliding, so a faded-out square can never be
        // tapped.
        if (gutterVisible) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .height(rowHeight)
                    .width(if (lifted) LiftedGutter else squareSize)
                    .graphicsLayer {
                        alpha = gutterAlpha
                        translationX = (1f - gutterAlpha) * GUTTER_SLIDE.toPx()
                    },
                // The two arrows are one block centred on the row, as in the queue. A square
                // fills this slot, so centring changes nothing for it.
                contentAlignment = Alignment.Center
            ) {
                if (lift != null) {
                    LiftArrows(up = lift.canStep(-1), down = lift.canStep(1))
                } else {
                    square()
                }
            }
        }
    }
}

/**
 * Keeps the gutter open while the keypad is inside its square. The first "not focused"
 * event a freshly attached square reports must not be mistaken for the row losing focus.
 */
@Composable
fun Modifier.gutterSquareFocus(key: Any, state: RowGutterState): Modifier {
    var squareHadFocus by remember(key) { mutableStateOf(false) }
    return onFocusChanged { focus ->
        when {
            focus.isFocused -> {
                squareHadFocus = true
                state.gutterFocused(key)
                state.rowFocused(key)
            }

            squareHadFocus -> {
                state.gutterUnfocused(key)
                state.rowUnfocused(key)
            }
        }
    }
}

/**
 * Debounces the focus into the gutter, so scrubbing Up/Down does not flash buttons on every row.
 *
 * Deliberately silent: the focus ring already says where the keypad is, and vibrating here would
 * buzz on every row a held D-pad passes. See [Haptics].
 */
@Composable
internal fun RowGutterState.Settle() {
    LaunchedEffect(focusedKey) {
        val target = focusedKey
        if (target == null) {
            // A move from a row into its own gutter arrives as two events: the row goes false, the
            // square goes true. Give the square one frame before treating the row as left for good.
            withFrameNanos { }
            if (focusedKey == null) {
                val open = openKey
                if (open != null) {
                    focusClosingKey = open
                    openKey = null
                }
            }
            return@LaunchedEffect
        }
        // After a pause the row that lost focus closes its gutter first, and the next square
        // arrives only when the list has finished moving. A scrub restarts this effect on every
        // step, so it never opens a square halfway through a held-key run.
        val closing = focusClosingKey
        if (closing != null) {
            delay(GUTTER_ANIM_MS.toLong())
            if (focusClosingKey == closing) focusClosingKey = null
            delay((ROW_FOCUS_DELAY_MS - GUTTER_ANIM_MS).coerceAtLeast(0).toLong())
        } else {
            delay(ROW_FOCUS_DELAY_MS)
        }
        awaitScrollIdle()
        openKey = target
    }
}

/**
 * Reports a left swipe on the row underneath. The gesture only starts after horizontal touch slop,
 * so a vertical list scroll still belongs to the list; once it is horizontal, the row's own click
 * is cancelled and the swipe is consumed.
 */
@Composable
fun Modifier.rowSwipeReveal(onReveal: () -> Unit): Modifier {
    val current by rememberUpdatedState(onReveal)
    val threshold = with(LocalDensity.current) { SWIPE_REVEAL_THRESHOLD.toPx() }
    return pointerInput(threshold) {
        var travelled = 0f
        var revealed = false
        detectHorizontalDragGestures(
            onDragStart = {
                travelled = 0f
                revealed = false
            },
            onHorizontalDrag = { change, dragAmount ->
                change.consume()
                travelled += dragAmount
                if (!revealed && travelled <= -threshold) {
                    revealed = true
                    current()
                }
            }
        )
    }
}

/**
 * Reports a long press on the row underneath and swallows the release, so holding a row does not
 * also count as a tap. Runs in the [PointerEventPass.Initial] pass, ahead of the row's own click
 * and the swipe: releasing early or dragging far enough for the swipe to take over cancels it.
 */
@Composable
fun Modifier.rowLongPress(onLongPress: () -> Unit): Modifier {
    // The callback is a new lambda on every composition, and keying the gesture on it would restart
    // the press detector on any recomposition, including the one a finger going down causes.
    val current by rememberUpdatedState(onLongPress)
    return pointerInput(Unit) {
        listen(current)
    }
}

private suspend fun PointerInputScope.listen(longPress: () -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val timeout = viewConfiguration.longPressTimeoutMillis
        val touchSlop = viewConfiguration.touchSlop
        var held = false
        // True once the press released or a drag took it over; false while it is still down.
        var released = false
        var settledInTime = false
        // Compose's pointer-event scope has its own withTimeoutOrNull, which reports the timeout as
        // null rather than throwing, hence the flag above deciding the outcome.
        withTimeoutOrNull(timeout) {
            var pressed = true
            while (pressed) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                when {
                    // The pointer is gone: the gesture ended under us.
                    change == null -> pressed = false

                    // A long press is a still hold: past touch slop this belongs to the list's scroll
                    // or swipe, not to the gutter.
                    (change.position - down.position).getDistance() > touchSlop -> {
                        pressed = false
                        released = true
                    }

                    // A drag (the swipe) or the row's own click took the gesture over.
                    change.isConsumed -> {
                        pressed = false
                        released = true
                    }

                    !change.pressed -> {
                        pressed = false
                        released = true
                        // A hold can also be long with the timeout never running: a busy looper, or
                        // input arriving as one batch. The timestamps still say how long the finger
                        // was down, and the release must be swallowed here so it is not also a tap.
                        if (change.uptimeMillis - down.uptimeMillis >= timeout) {
                            held = true
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            }
            settledInTime = true
        }
        if (!settledInTime) held = true
        if (!held) return@awaitEachGesture
        longPress()
        if (released) return@awaitEachGesture
        // Swallow the rest of the gesture: the release must not turn into a tap as well.
        var pressed = true
        while (pressed) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
            pressed = event.changes.any { it.pressed }
        }
    }
}
