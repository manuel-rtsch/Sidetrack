package io.github.manuelrtsch.sidetrack

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.components.SidekitItem
import hrln.interactive.sidekit.design.components.SidekitList
import io.github.manuelrtsch.sidetrack.ui.declare
import io.github.manuelrtsch.sidetrack.ui.isRepeatPress
import io.github.manuelrtsch.sidetrack.ui.listCursorKeys
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListItemModifier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two edges of a list, one rule each.
 *
 * The top belongs to the list: nothing is drawn above it, so a key can never walk the cursor out
 * of it — a hold and a fresh press both stop on the first row. The bottom hands a fresh press to
 * the action bar, but the repeats of a hold stop on the last row, so paging a list never costs an
 * Up back to the footer.
 *
 * A list with a leading item of its own (the library's category row) is the same rule one level up:
 * a hold stops on the first row, and the fresh press after it climbs onto the leading item.
 */
@RunWith(AndroidJUnit4::class)
class ListEdgeHoldTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private fun list() {
        compose.setContent {
            SidekitPreviewFrame {
                val padding = PaddingValues(bottom = 16.dp)
                Box(Modifier.fillMaxSize()) {
                    Column {
                        // The surfaces above and below a list in the app: the top bar and the action
                        // bar. The top one used to be where a held Up went.
                        SidekitItem("Before the list", onClick = {})
                        val listState = rememberLazyListState()
                        val cursor = rememberListCursor(padding, listState, emptyList())
                        cursor.declare(2)
                        SidekitList(
                            padding,
                            modifier = Modifier.listCursorKeys(cursor),
                            state = listState,
                            focusScroll = false
                        ) {
                            itemsIndexed(List(3) { it }) { index, _ ->
                                SidekitItem(
                                    "Row $index",
                                    Modifier.then(rememberListItemModifier(cursor, index)),
                                    onClick = {}
                                )
                            }
                        }
                    }
                    // The action bar is drawn over the bottom of the list, not below it.
                    SidekitItem(
                        "After the list",
                        Modifier.align(
                            Alignment.BottomCenter
                        ),
                        onClick = {
                        }
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    /** Puts the cursor on the row named [from], then holds [key] until the repeats have run out. */
    private fun hold(key: Key, from: String) {
        compose.onNodeWithText(from).requestFocus()
        compose.waitForIdle()
        compose.holdKey(key)
    }

    @Test
    fun aHeldUpStopsOnTheFirstRowOfTheList() {
        list()
        hold(Key.DirectionUp, "Row 1")

        compose.onNodeWithText("Row 0").assertIsFocused()
        compose.onNodeWithText("Before the list").assertIsNotFocused()
    }

    @Test
    fun aFreshPressAtTheTopStaysInTheList() {
        list()
        hold(Key.DirectionUp, "Row 1")
        compose.press(Key.DirectionUp)

        // The list is the top of the screen's focus chain: there is nothing above it to leave to.
        compose.onNodeWithText("Row 0").assertIsFocused()
        compose.onNodeWithText("Before the list").assertIsNotFocused()
    }

    @Test
    fun aHeldDownStopsOnTheLastRowOfTheList() {
        list()
        hold(Key.DirectionDown, "Row 0")

        compose.onNodeWithText("Row 2").assertIsFocused()
        compose.onNodeWithText("After the list").assertIsNotFocused()
    }

    @Test
    fun aFreshPressAtTheEndLeavesForTheBar() {
        list()
        hold(Key.DirectionDown, "Row 0")
        compose.press(Key.DirectionDown)

        // The action bar keeps its one route up from the bottom of a list.
        compose.onNodeWithText("After the list").assertIsFocused()
    }

    // The event shapes a repeat may carry. It is read from the event itself, never from a timer:
    // a keypad's first repeat comes after a ~500 ms initial delay, and a slow repeat can be
    // further apart than any step timer would allow.
    @Test
    fun aRepeatAfterTheInitialDelayIsPartOfTheHold() {
        // A repeat without a count still moves its event time past its down time.
        assertTrue(event(downTime = 1_000, eventTime = 1_500).isRepeatPress(lastDownTime = 1_000))
        // Part of the same press, even if the source reports nothing else, shares its down time.
        assertTrue(event(downTime = 1_000, eventTime = 1_000).isRepeatPress(lastDownTime = 1_000))
        // The next press carries a new down time and equal event and down times.
        assertFalse(event(downTime = 2_000, eventTime = 2_000).isRepeatPress(lastDownTime = 1_000))
    }

    private fun event(downTime: Long, eventTime: Long) =
        KeyEvent(downTime, eventTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0)
}
