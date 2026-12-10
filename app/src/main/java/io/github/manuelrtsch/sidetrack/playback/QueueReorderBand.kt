package io.github.manuelrtsch.sidetrack.playback

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.compose.ui.platform.LocalDensity
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberMediaRowPitch
import io.github.manuelrtsch.sidetrack.ui.FOCUS_GLIDE_MS
import io.github.manuelrtsch.sidetrack.ui.GUTTER_ANIM_MS
import io.github.manuelrtsch.sidetrack.ui.HOLD_WINDOW_MS
import io.github.manuelrtsch.sidetrack.ui.QueueReorderState
import io.github.manuelrtsch.sidetrack.ui.ROW_FOCUS_DELAY_MS
import io.github.manuelrtsch.sidetrack.ui.RowGutterState
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * True when the focused row has to be parked in the same measure pass instead of being glided
 * into its slot.
 *
 * A row the viewport has not built cannot take focus, and a repeating key would outrun the glide
 * and lose the focused row. Both park immediately; a deliberate single step glides.
 */
internal fun parkImmediately(composed: Boolean, sinceLastFocusMs: Long): Boolean = !composed || sinceLastFocusMs <= HOLD_WINDOW_MS

/**
 * Keeps the focused or lifted queue row inside a band below the scaffold's top padding.
 *
 * One step reads as a sequence rather than one jerky move: the row that lost focus closes its
 * gutter, then the list glides until the new row sits one slot below the title, then that row's
 * square slides in. The glide retargets from wherever it is if another step arrives, so a running
 * scrub stays continuous. A held key bypasses the sequence and parks in the same frame, because
 * there the focus would otherwise outrun the list and lose the row.
 */
internal class QueueRowBand(
    private val listState: LazyListState,
    private val pitchPx: Float,
    private val bandTop: Float,
    private val firstQueueItem: Int,
    private val scope: CoroutineScope,
    private val gutters: RowGutterState,
    private val nowMs: () -> Long = SystemClock::uptimeMillis
) {
    private var lastKept = -1
    private var lastFocusAtMs: Long? = null
    private var glide: Job? = null

    /** Keeps an upcoming row at the focus slot. [index] is its slot in the upcoming tail. */
    fun keep(index: Int, key: Any) = keepItem(key, upcomingIndex = index)

    /** Keeps any other focus target (the now-playing row or the pagination footer) at the slot. */
    fun keepKey(key: Any) = keepItem(key, upcomingIndex = null)

    private fun keepItem(key: Any, upcomingIndex: Int?) {
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key }
        val now = nowMs()
        val sinceLastFocus = lastFocusAtMs?.let { now - it } ?: Long.MAX_VALUE
        lastFocusAtMs = now
        if (item != null) {
            // Exactly FocusBand's slot: the item's own measured height, not the row token. A row
            // sized differently from the token otherwise parks a few pixels off from every other
            // list, which is what makes the queue feel like it has its own scroll.
            val target = bandTop + item.size + info.mainAxisItemSpacing
            if (abs(item.offset - target) <= 1f) {
                glide?.cancel()
                return
            }
        }
        if (parkImmediately(composed = item != null, sinceLastFocusMs = sinceLastFocus)) {
            glide?.cancel()
            when {
                item != null -> listState.requestScrollToItem(
                    item.index,
                    -(item.size + info.mainAxisItemSpacing)
                )

                upcomingIndex != null -> listState.requestScrollToItem(
                    firstQueueItem + upcomingIndex,
                    -pitchPx.roundToInt()
                )
            }
            return
        }
        glideTo(key, sinceLastFocus)
    }

    private fun glideTo(key: Any, sinceLastFocus: Long) {
        glide?.cancel()
        glide = scope.launch {
            // After a pause the old gutter finishes closing before the list moves. A scrub keeps
            // retargeting from the current offset, so it never stops between two rows.
            val settleStep = sinceLastFocus > ROW_FOCUS_DELAY_MS
            val closing = gutters.focusClosingKey != null
            if (settleStep && closing && !listState.isScrollInProgress) {
                delay(GUTTER_ANIM_MS.toLong())
            }
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return@launch
            val delta = item.offset - (bandTop + item.size + info.mainAxisItemSpacing)
            if (abs(delta) <= 1f) return@launch
            listState.animateScrollBy(delta, tween(FOCUS_GLIDE_MS, easing = FastOutSlowInEasing))
        }
    }

    /** Parks the row above the lifted one, so the row it is passing stays composed and focusable. */
    fun trackLift(index: Int) {
        // Do not cancel a focus glide here: the screen calls this from a SideEffect on every
        // composition, and the gutter opening after a focus move recomposes it. Cancelling on
        // those frames left the list parked while the focus walked down it.
        if (index < 0) {
            lastKept = -1
        } else if (index != lastKept) {
            val lifted = firstQueueItem + index
            listState.requestScrollToItem(if (index == 0) 0 else lifted - 1)
            lastKept = index
        }
    }
}

@Composable
internal fun rememberQueueRowBand(
    padding: PaddingValues,
    listState: LazyListState,
    gutters: RowGutterState,
    firstQueueItem: Int
): QueueRowBand {
    val density = LocalDensity.current
    val pitch = with(density) { rememberMediaRowPitch().toPx() }
    val top = with(density) { padding.calculateTopPadding().toPx() }
    val scope = rememberCoroutineScope()
    return remember(listState, pitch, top, firstQueueItem, gutters, scope) {
        QueueRowBand(listState, pitch, top, firstQueueItem, scope, gutters)
    }
}

/**
 * The keypad bindings of reorder mode: Up/Down nudge the drop slot, Confirm drops, Left/Right are
 * swallowed so focus cannot wander off the lifted row and strand it. Returns whether the key was
 * consumed.
 */
internal fun queueReorderKey(
    event: ComposeKeyEvent,
    reorder: QueueReorderState,
    onMove: (Int, Int) -> Unit,
    onFinish: () -> Unit
): Boolean {
    val native = event.nativeKeyEvent
    if (native.action != KeyEvent.ACTION_DOWN) return false
    return when (native.keyCode) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
            val delta = if (native.keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else +1
            reorder.step(delta)?.let { (from, to) -> onMove(from, to) }
            true
        }

        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true

        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
            onFinish()
            true
        }

        else -> false
    }
}
