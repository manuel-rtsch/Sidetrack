package io.github.manuelrtsch.sidetrack

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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
import io.github.manuelrtsch.sidetrack.ui.ListCursorState
import io.github.manuelrtsch.sidetrack.ui.SETTLE_MS
import io.github.manuelrtsch.sidetrack.ui.declare
import io.github.manuelrtsch.sidetrack.ui.listCursorKeys
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListItemModifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the list does with the row that holds the key.
 *
 * A row is parked in the second slot — the slot the title leaves free — and the leading item of a
 * list such as the library's category row is parked at the top instead, where nothing can be
 * scrolled above it. A deliberate step glides there so the motion belongs to the row that moved; a
 * held key parks in the same measure pass so the key never outruns the list. And a key that has
 * left the list parks nothing at all: chasing it is what used to drag the row the key had just
 * reached off the top of the screen.
 */
@RunWith(AndroidJUnit4::class)
class ListCursorTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private lateinit var listState: LazyListState
    private lateinit var cursor: ListCursorState

    private fun top(text: String): Float =
        compose.onNodeWithText(text).getUnclippedBoundsInRoot().top.value

    private fun rowsOnly(rows: Int = 6) = setUp(chrome = 0, rows = rows)

    /** A list whose first item is a slot above the rows, like the library's category row. */
    private fun withLeading() = setUp(chrome = 1, rows = 6)

    /**
     * An album page: the header tiles, then the artist credit, then the rows. Both slots above the
     * rows are the page's chrome, not part of the run.
     */
    private fun withTwoChromeSlots() = setUp(chrome = 2, rows = 6)

    private fun setUp(chrome: Int, rows: Int) {
        val leading = chrome > 0
        compose.setContent {
            SidekitPreviewFrame {
                val padding = PaddingValues(bottom = 16.dp)
                Column {
                    // Stands in for whatever the screen draws above its list.
                    SidekitItem("Bar", onClick = {})
                    val state = rememberLazyListState()
                    listState = state
                    val listCursor =
                        rememberListCursor(padding, state, emptyList(), topChrome = chrome)
                    cursor = listCursor
                    listCursor.declare(rows - 1 + chrome)
                    SidekitList(
                        padding,
                        modifier = Modifier.listCursorKeys(listCursor),
                        state = state,
                        focusScroll = false
                    ) {
                        if (leading) {
                            item(key = "leading") {
                                SidekitItem(
                                    "Leading",
                                    Modifier
                                        .height(160.dp)
                                        .then(rememberListItemModifier(listCursor, 0)),
                                    onClick = {}
                                )
                            }
                        }
                        if (chrome > 1) {
                            item(key = "credit") {
                                SidekitItem(
                                    "Credit",
                                    Modifier.then(rememberListItemModifier(listCursor, 1)),
                                    onClick = {}
                                )
                            }
                        }
                        itemsIndexed(List(rows) { it }) { index, _ ->
                            SidekitItem(
                                "Row $index",
                                Modifier.then(
                                    rememberListItemModifier(listCursor, chrome + index)
                                ),
                                onClick = {}
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aRowIsParkedInTheSecondSlot() {
        rowsOnly()
        val listTop = top("Row 0")
        val pitch = top("Row 1") - top("Row 0")

        compose.onNodeWithText("Row 2").requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertEquals(
            "the focused row sits one slot below the top",
            listTop + pitch,
            top("Row 2"),
            0.5f
        )
    }

    @Test
    fun aDeliberateStepGlidesInsteadOfSnapping() {
        rowsOnly()
        val listTop = top("Row 0")
        val pitch = top("Row 1") - top("Row 0")

        // Park row 2 first, so row 1 is left one slot above the slot it belongs in.
        compose.onNodeWithText("Row 2").requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        // A settled pause: the next step is deliberate, not part of a scrub.
        SystemClock.sleep(SETTLE_MS * 3L)

        val start = top("Row 1")
        compose.mainClock.autoAdvance = false
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        val seen = mutableListOf<Float>()
        repeat(40) {
            compose.mainClock.advanceTimeByFrame()
            seen += top("Row 1")
        }
        compose.mainClock.autoAdvance = true
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        val parked = listTop + pitch
        assertEquals("the row ends in the slot", parked, top("Row 1"), 0.5f)
        assertTrue(
            "the row glided: the list moved in more than one frame",
            seen.any { it > start + 0.5f && it < parked - 0.5f }
        )
    }

    @Test
    fun aHeldRunParksTheRowItStopsOn() {
        // Enough rows below the last one that the list can actually park it in the slot.
        rowsOnly(rows = 20)
        val listTop = top("Row 0")
        val pitch = top("Row 1") - top("Row 0")

        compose.onNodeWithText("Row 0").requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        // A held arrow repeats faster than a glide. Its steps park in the measure pass, so the run
        // never leaves the list animating behind a key that has already moved on.
        compose.onNode(isFocused()).performKeyInput {
            keyDown(Key.DirectionDown)
            advanceEventTime(1_000)
        }
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { keyUp(Key.DirectionDown) }
        compose.waitForIdle()

        // Wherever the run stopped, the row it left the key on is already in the slot and nothing
        // is still moving under it.
        val focusedTop = compose.onNode(isFocused()).getUnclippedBoundsInRoot().top.value
        assertFalse("the hold parked each step", listState.isScrollInProgress)
        assertEquals(
            "the row the run stopped on sits one slot below the top",
            listTop + pitch,
            focusedTop,
            1.5f
        )
    }

    @Test
    fun aHeldUpStopsOnTheFirstRow() {
        withLeading()
        compose.onNodeWithText("Row 2").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("Row 2").assertIsFocused()

        compose.holdKey(Key.DirectionUp)

        // A run reads as one motion, so it stops on the first row the way it stops on the last: the
        // leading item is where a fresh press goes, not where a hold ends up.
        compose.onNodeWithText("Row 0").assertIsFocused()
        compose.onNodeWithText("Leading").assertIsNotFocused()
    }

    @Test
    fun aFreshUpFromTheFirstRowReachesTheLeadingItem() {
        withLeading()
        compose.onNodeWithText("Row 2").requestFocus()
        compose.waitForIdle()
        compose.holdKey(Key.DirectionUp)

        compose.press(Key.DirectionUp)

        compose.onNodeWithText("Leading").assertIsFocused()
        compose.onNodeWithText("Leading").assertIsDisplayed()
    }

    @Test
    fun aHeldUpStopsOnTheFirstRowRatherThanTheCreditLine() {
        withTwoChromeSlots()
        compose.onNodeWithText("Row 2").requestFocus()
        compose.waitForIdle()

        compose.holdKey(Key.DirectionUp)

        // A credit line is a place a single press reaches, not a row: a skim stays on the rows and
        // stops on the first one, the way it stops on the last.
        compose.onNodeWithText("Row 0").assertIsFocused()
        compose.onNodeWithText("Credit").assertIsNotFocused()
    }

    @Test
    fun freshPressesWalkTheChromeAboveTheRows() {
        withTwoChromeSlots()
        compose.onNodeWithText("Row 0").requestFocus()
        compose.waitForIdle()

        compose.press(Key.DirectionUp)
        compose.onNodeWithText("Credit").assertIsFocused()

        compose.press(Key.DirectionUp)
        compose.onNodeWithText("Leading").assertIsFocused()
        compose.onNodeWithText("Credit").assertIsNotFocused()
    }

    @Test
    fun theLeadingItemIsNeverDraggedOffTheTop() {
        withLeading()
        compose.onNodeWithText("Row 2").requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        // The hand-off the library makes when Up reaches the category row: the leading item takes
        // the key, and the list must leave it where the user found it.
        compose.runOnIdle { cursor.moveTo(0) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        compose.onNodeWithText("Leading").assertIsFocused()
        compose.onNodeWithText("Leading").assertIsDisplayed()
        assertEquals(
            "the leading item stays at the top",
            0f,
            listState.firstVisibleItemScrollOffset.toFloat(),
            0.5f
        )
    }

    @Test
    fun aKeyThatLeavesTheListParksNothing() {
        rowsOnly()
        compose.onNodeWithText("Row 2").requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val parked = top("Row 2")

        // Focus moves out of the list. Nothing in it holds the key any more, so nothing in it may
        // move: this is the move that used to drag the row out from under the key.
        compose.onNodeWithText("Bar").requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertEquals("the list did not move for a key it does not hold", parked, top("Row 2"), 0.5f)
    }
}
