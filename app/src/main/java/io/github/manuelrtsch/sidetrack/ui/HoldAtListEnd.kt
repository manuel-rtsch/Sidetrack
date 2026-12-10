package io.github.manuelrtsch.sidetrack.ui

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent

/**
 * Makes a list's trailing row the end of a held Down.
 *
 * The action bar is drawn over the bottom of the list, so the next focus search from the last row
 * lands on it: a hold that reached "Load more" used to walk on into the bar, leaving the cursor on
 * Back. Loading a page then cost an Up back to the footer and an OK, for every page. Repeat presses
 * of a hold stop here instead; a new press after the key comes up still moves into the bar, so the
 * bar keeps its one route up from the bottom of a list.
 *
 * Only the hold is stopped. A press is recognised as part of a hold from the event itself — a
 * repeat count, an event time past its down time, or the same down time as the press before it —
 * because input sources differ in which of the three they set. A press that carries none of the
 * three cannot be told from a fresh one, and then this does nothing: the keypad the user holds
 * decides.
 *
 * Applies to the row at the very end of a list. A row with more rows after it is not a boundary;
 * the artist page's "All songs" row sits above its albums and must not stop the hold.
 */
@Composable
fun Modifier.stopHoldAtListEnd(): Modifier {
    val gate = remember { HoldAtListEnd() }
    return onFocusChanged { if (it.hasFocus) gate.heldPress() else gate.release() }
        .onPreviewKeyEvent { gate.onKey(it.nativeKeyEvent) }
}

/** Remembers whether the current Down belongs to a press that is still held, and eats it if so. */
internal class HoldAtListEnd {
    private var holding = false
    private var lastDownTime = Long.MIN_VALUE

    /** The row took focus: a new press starts clean, but the previous press's down time is kept so
     *  a source without repeat counts can still be recognised on its second repeat. */
    fun heldPress() {
        holding = false
    }

    /** Focus left the row: whatever the key was doing, the row no longer owns it. */
    fun release() {
        holding = false
    }

    /** True when the Down belongs to the hold that carried the cursor onto this row. */
    fun onKey(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_DPAD_DOWN) return false
        return when (event.action) {
            KeyEvent.ACTION_UP -> {
                holding = false
                false
            }

            KeyEvent.ACTION_DOWN -> {
                val repeated = holding ||
                    event.repeatCount > 0 ||
                    event.eventTime != event.downTime ||
                    event.downTime == lastDownTime
                lastDownTime = event.downTime
                holding = repeated
                repeated
            }

            else -> false
        }
    }
}
