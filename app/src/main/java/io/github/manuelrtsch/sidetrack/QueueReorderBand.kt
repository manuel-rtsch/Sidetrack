package io.github.manuelrtsch.sidetrack

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.compose.ui.platform.LocalDensity
import io.github.manuelrtsch.sidetrack.rememberMediaRowPitch
import io.github.manuelrtsch.sidetrack.ui.QueueReorderState
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How long another focus move counts as part of the same scrub. A key held down repeats faster
 * than [SidekitList]'s focus animation finishes; a deliberate second press comes after it.
 */
internal const val HOLD_WINDOW_MS = 250L

/**
 * True when the focused row has to be parked in the same measure pass instead of being animated
 * into its slot.
 *
 * The queue lets Sidekit animate a single Up/Down exactly like every other list. Two cases cannot
 * wait for that animation: a row the viewport has not built (there is nothing to animate, and an
 * unbuilt row cannot take focus), and a key that is still repeating (the focus would outrun the
 * scroll and the row would leave composition). [inBand] is the row already parked one slot down,
 * where there is nothing left to move either way.
 */
internal fun parkImmediately(
    inBand: Boolean,
    composed: Boolean,
    sinceLastFocusMs: Long
): Boolean = !inBand && (!composed || sinceLastFocusMs <= HOLD_WINDOW_MS)

/**
 * Keeps the focused or lifted queue row inside a band below the scaffold's top padding.
 *
 * Sidekit's list animates a focused row one slot down, so a single Up/Down glides on every screen,
 * the queue included. The band is the safety net under that animation: while a key repeats it
 * parks the row in the same measure pass, because the focus would otherwise outrun the scroll and
 * the lazy list would dispose the row.
 */
internal class QueueRowBand(
    private val listState: LazyListState,
    private val pitchPx: Float,
    private val bandTop: Float,
    private val firstQueueItem: Int,
    private val nowMs: () -> Long = SystemClock::uptimeMillis
) {
    private var lastKept = -1
    private var lastFocusAtMs: Long? = null

    fun keep(index: Int, key: Any) {
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == key }
        val now = nowMs()
        val sinceLastFocus = lastFocusAtMs?.let { now - it } ?: Long.MAX_VALUE
        lastFocusAtMs = now
        val target = bandTop + pitchPx
        val inBand = item != null && abs(item.offset - info.viewportStartOffset - target) <= 1f
        if (!parkImmediately(inBand, composed = item != null, sinceLastFocusMs = sinceLastFocus)) return
        listState.requestScrollToItem(firstQueueItem + index, -pitchPx.roundToInt())
    }

    /** Parks the row above the lifted one, so the row it is passing stays composed and focusable. */
    fun trackLift(index: Int) {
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
    firstQueueItem: Int
): QueueRowBand {
    val density = LocalDensity.current
    val pitch = with(density) { rememberMediaRowPitch().toPx() }
    val top = with(density) { padding.calculateTopPadding().toPx() }
    return remember(listState, pitch, top, firstQueueItem) { QueueRowBand(listState, pitch, top, firstQueueItem) }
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
