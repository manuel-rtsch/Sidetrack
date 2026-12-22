package io.github.manuelrtsch.sidetrack.ui

import android.view.KeyEvent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.rememberMediaRowPitch
import io.github.manuelrtsch.sidetrack.ignoreFailure
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long the cursor waits for a row it scrolled to to compose and offer a requester. */
private const val COMPOSE_TIMEOUT_MS = 500L

/**
 * One list's keypad cursor.
 *
 * Every list in the app answers the same three questions the same way, so it answers them once
 * here instead of each screen reconciling afterwards:
 *
 * - **Where is the cursor?** [index], the layout index of the list item whose body or gutter square
 *   holds the key. It is *published* by the item ([Modifier.listCursorItem]) and never guessed, so
 *   there is no second, stale notion of where the key is.
 * - **Where does the list put it?** [park] keeps the item in its slot — the second slot for a row,
 *   the list's top for a leading item such as the library's category row. Parking happens when the
 *   index changes, so a focus move that this cursor did not start (a return from a detail page, a
 *   press of the action bar's Down) still lands in the slot, and an item that loses the key is
 *   simply not parked: nothing chases a key that has left the list.
 * - **Where does a key take it?** [onKey] moves the cursor one place, by scrolling the item into
 *   reach and asking *its own requester* for the focus. A step never leaves the list: the repeats of
 *   a hold stop on the first row and on the last, while a fresh press at either end is the one that
 *   leaves — up onto a leading item such as the library's category row, down to the action bar.
 *
 * Because the keys are handled at the list, focus search never runs for Up/Down inside a list: no
 * geometrically nearest button is ever chosen for the user, and no scroll animation races a focus
 * move this cursor did not make. The old machinery — a glide that chased the last focused row,
 * three-frame retries around a `FocusRequester`, and held-press gates on individual items — existed
 * only to repair that race. See docs/dev/focus.md.
 */
@Stable
class ListCursorState internal constructor(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    private val gutters: List<RowGutterState>,
    private val slotTop: Float,
    private val pitch: Float,
    /**
     * How many of [places]' first indices are chrome above the rows — the header tiles, a credit
     * line — rather than part of the run. They are stops for a single press and never for a hold,
     * and the first of them parks at the list's top instead of in the second slot.
     */
    private val topChrome: Int
) {
    /** The layout index that last held the key. Only meaningful while [focused]. */
    var index: Int? by mutableStateOf(null)
        private set

    /**
     * Whether anything in the list holds the key right now. Kept apart from [index] because the two
     * focus callbacks of a move — the row leaving, the row arriving — are not ordered: the last one
     * to run decides, and a move that cleared the index after the new row had already set it would
     * leave the cursor believing it had nowhere to stand.
     */
    var focused: Boolean by mutableStateOf(false)
        private set

    /**
     * The layout indices the cursor may stand on, in the order the keys walk them. Declared by the
     * list, because only the list knows which of its items are the user's: a section header or a
     * pagination footer is not a place, and a step skips it the way the eye does.
     */
    var places: List<Int> = emptyList()
        set(value) {
            field = value
            // A list that shrinks under the cursor (a page swap, a category switch) leaves an index
            // behind, so drop it. Only while nothing holds the key: an item that is on screen *is*
            // where the cursor stands, whatever this pass of the list says about its places.
            if (!focused && index != null && index !in value) index = null
        }

    /**
     * False while another owner moves the list — a reorder lift. The cursor keeps reporting focus so
     * the row chrome stays right, but it neither takes keys nor parks rows.
     */
    var parking: Boolean by mutableStateOf(true)

    private val requesters = HashMap<Int, FocusRequester>()
    private var move: Job? = null

    /** The down time of the last press seen; a repeat shares it with the press it repeats. */
    private var lastDownTime: Long = Long.MIN_VALUE

    /** The index the last move carried the key to while the keys were arriving as a run. */
    private var fastIndex: Int? = null

    /** Registers the requester of the item at [index]; [bind] keeps it in step with composition. */
    internal fun bind(index: Int, requester: FocusRequester) {
        requesters[index] = requester
    }

    internal fun unbind(index: Int, requester: FocusRequester) {
        if (requesters[index] === requester) requesters.remove(index)
    }

    /** An item reported its focus: the cursor stands where something in the list actually has it. */
    internal fun placed(index: Int, hasFocus: Boolean) {
        if (hasFocus) {
            this.index = index
            this.focused = true
        } else if (this.index == index) {
            this.focused = false
        }
    }

    /**
     * Handles Up/Down for the list. Returns whether the key belongs to the list.
     *
     * A leading item — the library's category row — is a hand-off, not a step of a run: a fresh
     * press climbs onto it, and a hold stops on the first row below it, the way a hold stops on the
     * last row at the other end. Everything else is a step between two places.
     *
     * Off either end the key is still the list's own: the top always claims it, because nothing
     * above a list may take it, and the bottom claims it only while the key is held, so a fresh
     * press there still reaches the action bar.
     */
    fun onKey(event: KeyEvent): Boolean {
        // The press ended: whatever comes next is a fresh one, so the edge lets it through.
        if (event.action == KeyEvent.ACTION_UP) {
            lastDownTime = Long.MIN_VALUE
            return false
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val delta = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> return false
        }
        val current = index ?: return false
        if (!parking) return false
        val holding = event.isRepeatPress(lastDownTime)
        lastDownTime = event.downTime
        // A run that ran into chrome does not rest on it. The first press of a hold may reach it —
        // the press itself is a single one — but the repeat that follows steps back to the rows, so
        // a skim never ends on a credit line. The list's leading item is the exception: the top
        // edge is where a press comes to rest, not something a run crosses.
        if (holding && !isRow(current) && current != leading) {
            firstRow?.let { moveTo(it, held = true) }
            return true
        }
        val next = stepFrom(current, delta)
        if (next != null) {
            // The repeats of a hold read as one motion, and a run only ever crosses rows: the
            // chrome above them — the header tiles, a credit line — is left to a fresh press, the
            // way the last row is left to one at the other end.
            if (holding && !(isRow(current) && isRow(next))) return true
            // A fast run parks each step in the measure pass: the key would otherwise outrun an
            // animation and the row the key is on would leave the viewport.
            moveTo(next, held = holding)
            return true
        }
        // Off the end: nothing above the list may take the key, so the top edge always claims it.
        // The bottom edge claims only the repeats of a hold, leaving a fresh press to the bar.
        return delta < 0 || holding
    }

    /**
     * Asks the item at [target] for the key. No-op when [target] is not one of the [places].
     *
     * A move the app makes — a return, a category switch — is a deliberate step, never part of a
     * run: only a key press can put the cursor into one, so a key that follows this lands fresh.
     */
    fun moveTo(target: Int) {
        moveTo(target, held = false)
    }

    /** The list's leading item, the one that parks at the list's top rather than in a row slot. */
    private val leading: Int?
        get() = if (topChrome > 0) places.firstOrNull() else null

    /**
     * Whether the item at [index] is one of the list's rows. The chrome above the rows and the
     * section labels are not: the keys reach them one press at a time, never as part of a run.
     */
    private fun isRow(index: Int): Boolean = places.indexOf(index) >= topChrome

    /** The first row: where a run belongs when it has run into the chrome above the rows. */
    private val firstRow: Int?
        get() = places.getOrNull(topChrome)

    /** The place one step from [current], or null when the step leaves the list. */
    private fun stepFrom(current: Int, delta: Int): Int? {
        val at = places.indexOf(current)
        if (at < 0) return null
        return places.getOrNull(at + delta)
    }

    private fun moveTo(target: Int, held: Boolean) {
        if (target !in places) return
        fastIndex = if (held) target else null
        move?.cancel()
        move = scope.launch { place(target) }
    }

    private suspend fun place(target: Int) {
        // A lazy list only builds what it draws. Bring the item into reach first, at its own slot,
        // so the focus and the scroll arrive together instead of in two visible steps.
        if (item(target) == null) {
            val gap = listState.layoutInfo.mainAxisItemSpacing
            val offset = if (target == leading) 0 else -(pitch + gap).roundToInt()
            listState.requestScrollToItem(target, offset)
        }
        val requester = requesterFor(target) ?: return
        ignoreFailure { requester.requestFocus() }
    }

    /** The requester of [target], once that item has composed. Never gives up on a live index. */
    private suspend fun requesterFor(target: Int): FocusRequester? =
        withTimeoutOrNull(COMPOSE_TIMEOUT_MS) {
            while (true) {
                requesters[target]?.let { return@withTimeoutOrNull it }
                withFrameNanos { }
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }

    private fun item(index: Int): LazyListItemInfo? =
        listState.layoutInfo.visibleItemsInfo.firstOrNull {
            it.index ==
                index
        }

    /**
     * Puts the item at [index] in its slot: the second slot for a row, the list's top for a leading
     * item. Silent when nothing in the list holds the key — a key that left the list is not chased.
     */
    internal suspend fun park(index: Int) {
        if (!parking) return
        val info = item(index) ?: return
        val layout = listState.layoutInfo
        // An item's offset lives in scroll-position space: the list adds its top content padding
        // when it places the item, so the visual top is `offset + beforeContentPadding`. The slot is
        // measured from that same top padding, so the two cancel on every list that passes one
        // padding to both.
        val slot = if (index == leading) {
            slotTop
        } else {
            slotTop + info.size + layout.mainAxisItemSpacing
        }
        val delta = (info.offset + layout.beforeContentPadding) - slot
        if (abs(delta) <= 1f) return
        // A run parks in the measure pass; a deliberate step glides, so the motion belongs to the
        // row that moved instead of the list jumping under it.
        if (fastIndex == index) {
            listState.dispatchRawDelta(delta)
            return
        }
        // A deliberate step after a pause: the square that lost the key closes first, then the list
        // moves. A scrub reads as one continuous motion instead and never waits.
        if (gutters.any { it.focusClosingKey != null } && !listState.isScrollInProgress) {
            delay(FOCUS_STEP_MS.toLong())
        }
        listState.animateScrollBy(delta, tween(FOCUS_STEP_MS, easing = FastOutSlowInEasing))
    }
}

/**
 * Remembers a list's cursor and attaches it to the list's own states.
 *
 * [topChrome] says how many of the list's first places are chrome above the rows — the library's
 * category row, a page's header tiles, a credit line that leads somewhere — rather than rows: a
 * hold stops below them, a fresh press climbs onto them, and the first of them parks at the list's
 * top, where nothing is meant to stay in view above it.
 */
@Composable
fun rememberListCursor(
    padding: PaddingValues,
    listState: LazyListState,
    gutters: List<RowGutterState>,
    topChrome: Int = 0
): ListCursorState {
    val density = LocalDensity.current
    val pitch = with(density) { rememberMediaRowPitch().toPx() }
    val slotTop = with(density) { padding.calculateTopPadding().toPx() }
    val scope = rememberCoroutineScope()
    gutters.forEach { it.attachListState(listState) }
    val cursor = remember(listState, pitch, slotTop, topChrome, scope) {
        ListCursorState(listState, scope, gutters, slotTop, pitch, topChrome)
    }
    val index = cursor.index
    val focused = cursor.focused
    // Parking is keyed by the index, not by a key the cursor remembers separately: focus moving on
    // its own (a return, the action bar's Down) lands in the slot the same way a cursor move does.
    // A key that has left the list parks nothing: there is no cursor left to keep in the slot.
    LaunchedEffect(index, focused) {
        if (!focused) return@LaunchedEffect
        cursor.park(index ?: return@LaunchedEffect)
    }
    return cursor
}

/**
 * Declares where the cursor may stand, from the list's own body: the screen knows which of its items
 * are the user's rows. [parking] is false while another owner moves the list.
 */
@Composable
fun ListCursorState.declare(places: List<Int>, parking: Boolean = true) {
    SideEffect {
        this.parking = parking
        this.places = places
    }
}

/** The common case: every item in `0..last` is a place. */
@Composable
fun ListCursorState.declare(last: Int, parking: Boolean = true) {
    declare(if (last < 0) emptyList() else (0..last).toList(), parking)
}

/**
 * Whether [event] is a repeat of a press already in progress. Read from the event itself — repeat
 * count, an event time past its down time, or the same down time as the press before — and never
 * from a timer: a hardware keypad's repeat interval can be slower than any window picked here, and
 * the first repeat of a hold comes after a ~500 ms initial delay anyway.
 */
internal fun KeyEvent.isRepeatPress(lastDownTime: Long): Boolean =
    repeatCount > 0 || eventTime != downTime || downTime == lastDownTime

/** Up/Down belong to the list's cursor; nothing else in the list needs to see them. */
fun Modifier.listCursorKeys(cursor: ListCursorState): Modifier =
    onPreviewKeyEvent { cursor.onKey(it.nativeKeyEvent) }

/**
 * Marks the list item at [index] as a place the cursor can stand. Attach it to the item's own
 * container so it covers the row body *and* its gutter square: moving into the square is still the
 * same row holding the key, not the list losing it.
 */
fun Modifier.listCursorItem(cursor: ListCursorState, index: Int): Modifier =
    onFocusChanged { cursor.placed(index, it.hasFocus) }

/**
 * The modifier every item that can hold the cursor wears: it reports the item's focus and gives the
 * cursor a requester to reach it by, without the item's own composable knowing about the cursor.
 */
@Composable
fun rememberListItemModifier(cursor: ListCursorState, index: Int): Modifier {
    val requester = rememberListItemRequester(cursor, index)
    return remember(cursor, index, requester) {
        Modifier.listCursorItem(cursor, index).focusRequester(requester)
    }
}

/**
 * The requester of a list item the cursor may be asked to reach. [FocusRequester] has to sit on the
 * focusable element itself, so an item creates one here and hands it to the thing that takes focus.
 */
@Composable
fun rememberListItemRequester(cursor: ListCursorState, index: Int): FocusRequester {
    val requester = remember { FocusRequester() }
    ListItemRequester(cursor, index, requester)
    return requester
}

/** Binds an item's existing requester (a filter chip's, a footer's) to the cursor at [index]. */
@Composable
fun ListItemRequester(cursor: ListCursorState, index: Int, requester: FocusRequester) {
    DisposableEffect(cursor, index, requester) {
        cursor.bind(index, requester)
        onDispose { cursor.unbind(index, requester) }
    }
}
