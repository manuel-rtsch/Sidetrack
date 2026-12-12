package io.github.manuelrtsch.sidetrack.ui

import android.view.KeyEvent
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent

/**
 * Keeps a keypad lift in view while a reorder moves it: the row above the lifted one is parked at
 * the list's top, so the lifted row stays composed and focusable and the rows it passes keep their
 * neighbours on screen. Focus parking is the list cursor's business; this only follows the lift.
 */
@Composable
internal fun ReorderLiftScroll(
    listState: LazyListState,
    firstItem: Int,
    /** The lifted row's reorderable slot, or -1 while no row is lifted. */
    index: Int
) {
    // A holder, not state: this runs from a SideEffect on every composition and must not trigger one.
    val lastKept = remember { intArrayOf(-1) }
    SideEffect {
        if (index < 0) {
            lastKept[0] = -1
        } else if (index != lastKept[0]) {
            val lifted = firstItem + index
            listState.requestScrollToItem(if (index == 0) 0 else lifted - 1)
            lastKept[0] = index
        }
    }
}

/** True for the key that presses Enter on this screen: centre, Enter or numpad Enter. */
internal fun isConfirmKey(event: ComposeKeyEvent): Boolean {
    val native = event.nativeKeyEvent
    return native.action == KeyEvent.ACTION_DOWN && when (native.keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> true
        else -> false
    }
}

/**
 * The keypad bindings of a lifted row: Up/Down nudge the drop slot, Confirm drops it, Left/Right
 * are swallowed so focus cannot wander off the lifted row and strand it. Returns whether the key
 * was consumed. A mode that is open but has not lifted a row keeps normal focus navigation, so the
 * caller handles picking a row up before calling this.
 */
internal fun listReorderKey(
    event: ComposeKeyEvent,
    reorder: ListReorderState,
    onMove: (Int, Int) -> Unit,
    onFinish: () -> Unit
): Boolean {
    if (!reorder.active) return false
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
