package io.github.manuelrtsch.sidetrack

import android.view.KeyEvent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.components.SidekitItem
import hrln.interactive.sidekit.design.components.SidekitList
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.SeeMoreRow
import io.github.manuelrtsch.sidetrack.ui.HoldAtListEnd
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The last row of a list is where a held Down stops. The action bar is drawn over the bottom of
 * the list, so the next focus search from the footer used to walk into it: the cursor ended on
 * Back and every further page cost an Up and an OK instead of one OK. A fresh press after the key
 * comes up still reaches the bar, so nothing becomes unreachable from the bottom of a list.
 */
@RunWith(AndroidJUnit4::class)
class ListEndHoldTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private fun list(endsList: Boolean = true) {
        compose.setContent {
            SidekitPreviewFrame {
                val listState = rememberLazyListState()
                SidekitList(PaddingValues(bottom = 16.dp), state = listState) {
                    items(2) { index -> SidekitItem("Track ${index + 1}", onClick = {}) }
                    item(key = "more") {
                        if (endsList) {
                            LoadMoreRow("Load more tracks", loading = false, onLoadMore = {})
                        } else {
                            SeeMoreRow("All songs", loading = false, onClick = {}, endsList = false)
                        }
                    }
                    // Stands in for the action bar the canvas draws over the bottom of the list:
                    // the row a downward focus search reaches after the footer.
                    item(key = "after") { SidekitItem("After the list", onClick = {}) }
                }
            }
        }
        compose.waitForIdle()
    }

    /** Puts the cursor on the first row and holds Down until the repeats have run out. */
    private fun holdDown() {
        compose.onNodeWithText("Track 1").requestFocus()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput {
            keyDown(Key.DirectionDown)
            // Past the initial repeat delay, so the hold has repeated a good few times.
            advanceEventTime(1_000)
        }
        compose.waitForIdle()
    }

    @Test
    fun aHeldDownStopsOnTheLastRowOfTheList() {
        list()
        holdDown()

        // The repeats that carried the cursor onto the footer stopped there instead of the next
        // one landing on the bar.
        compose.onNodeWithText("Load more tracks").assertIsFocused()
        compose.onNodeWithText("After the list").assertIsNotFocused()
    }

    @Test
    fun aFreshPressAfterTheHoldStillLeavesTheRow() {
        list()
        holdDown()

        // The key comes up, then a new press: the footer is not a dead end.
        compose.onNode(isFocused()).performKeyInput { keyUp(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        compose.onNodeWithText("After the list").assertIsFocused()
    }

    /** The artist page's "All songs" sits above its albums: a hold has to travel through it. */
    @Test
    fun aRowWithMoreBelowItDoesNotStopTheHold() {
        list(endsList = false)
        holdDown()

        compose.onNodeWithText("After the list").assertIsFocused()
    }

    // The event shapes the modifier has to recognise. A source that repeats without a repeat count
    // still moves its event time past its down time; a fresh press keeps the two equal.
    @Test
    fun aRepeatWithoutACountIsPartOfTheHold() {
        val gate = HoldAtListEnd()
        gate.heldPress()
        assertTrue(gate.onKey(event(action = KeyEvent.ACTION_DOWN, downTime = 1_000, eventTime = 1_500)))
        // Part of the same press, so it goes on being eaten even if the next one carries nothing.
        assertTrue(gate.onKey(event(action = KeyEvent.ACTION_DOWN, downTime = 1_000, eventTime = 1_000)))
        assertFalse(gate.onKey(event(action = KeyEvent.ACTION_UP, downTime = 1_000, eventTime = 1_600)))
        // The press is over: a new one is a move, not a hold.
        assertFalse(gate.onKey(event(action = KeyEvent.ACTION_DOWN, downTime = 2_000, eventTime = 2_000)))
    }

    @Test
    fun onlyTheDownKeyIsHeld() {
        val gate = HoldAtListEnd()
        gate.heldPress()
        assertFalse(gate.onKey(event(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.ACTION_DOWN, 1_000, 1_500)))
        assertFalse(gate.onKey(event(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN, 1_000, 1_500)))
    }

    private fun event(
        keyCode: Int = KeyEvent.KEYCODE_DPAD_DOWN,
        action: Int,
        downTime: Long,
        eventTime: Long
    ) = KeyEvent(downTime, eventTime, action, keyCode, 0)
}
