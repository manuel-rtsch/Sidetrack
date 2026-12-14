package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.QueueScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A keypad reorder is a mode on one row, so the cursor has to be on that row while the mode is open:
 * the ring is the only thing that says which track the up and down arrows are moving. These tests
 * walk the real keypad path into the mode - row, its action square, Move - and pin where the cursor
 * lands and where a step leaves it.
 */
@RunWith(AndroidJUnit4::class)
class QueueReorderFocusTest {
    /** Named so a failed assertion prints the two slots instead of "true vs false". */
    private val moves = mutableListOf<Pair<Int, Int>>()

    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private val state = screenshotState()

    /** The queue the screen draws, moved for real so a drop lands where the callbacks say it did. */
    private val upcoming = mutableStateListOf<MediaItem>().apply { addAll(state.playback.upcoming) }

    private fun queue() {
        compose.setContent {
            SidekitPreviewFrame {
                QueueScreen(
                    state.playback.copy(upcoming = upcoming.toList()).at(80_000L),
                    state.chrome,
                    sleepTimerActive = false,
                    onBack = {},
                    onNowPlaying = {},
                    onSleepTimer = {},
                    onJump = {},
                    onMoveUpcoming = { from, to ->
                        moves += from to to
                        upcoming.add(to, upcoming.removeAt(from))
                    },
                    onCommitReorder = {},
                    onRemove = { -1 },
                    onRestoreRemoved = { _, _ -> },
                    onClearUpcoming = { emptyList() },
                    onRestoreUpcoming = {},
                    onShuffle = {},
                    onDismissNotice = {},
                    onDismissNowPlaying = {}
                )
            }
        }
        compose.waitForIdle()
    }

    /** Walks the keypad from the now-playing row to the first upcoming row's Move action. */
    private fun startMovingTheFirstUpcomingRow(): String {
        val title = state.playback.upcoming.first().title
        compose.onNodeWithText(state.playback.current!!.title).performKeyInput {
            pressKey(Key.DirectionDown)
        }
        compose.waitForIdle()
        compose.onNodeWithText(title).assertIsFocused()
        // The square settles open after the row has held the focus for a moment.
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()

        compose.onNodeWithText(title).performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Actions for $title").performKeyInput {
            pressKey(Key.Enter)
        }
        compose.waitForIdle()
        compose.onNodeWithText("Move").assertExists()
        compose.onNodeWithText("Move").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        return title
    }

    @Test
    fun aDeliberateDownParksTheFocusedRowInTheSecondSlot() {
        queue()
        val current = state.playback.current!!.title
        val first = upcoming[0].title
        val second = upcoming[1].title

        fun top(title: String) = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.top
        val listTop = top(current)
        val pitch = top(second) - top(first)

        compose.onNodeWithText(current).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals("the first step puts the row in the slot", listTop + pitch, top(first), 0.5f)

        compose.onNodeWithText(first).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals("the row above is flush with the top", listTop, top(first), 0.5f)
        assertEquals("the second row is the focused one", listTop + pitch, top(second), 0.5f)
    }

    @Test
    fun enteringTheModeLeavesTheCursorOnTheRowBeingMoved() {
        queue()
        val title = startMovingTheFirstUpcomingRow()

        compose.onNodeWithText(title).assertIsFocused()
        compose.onNodeWithText("Done").assertExists()
    }

    @Test
    fun placingTheRowFromTheBarLeavesTheCursorOnIt() {
        queue()
        val title = startMovingTheFirstUpcomingRow()
        compose.onNodeWithText(title).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        // Reaching Done means the cursor left the row for the bar first.
        compose.onNodeWithContentDescription("Finish moving").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Finish moving").assertIsFocused()
        compose.onNodeWithContentDescription("Finish moving").performClick()
        compose.waitForIdle()

        compose.onNodeWithText(title).assertIsFocused()
    }

    @Test
    fun placingTheRowLeavesTheCursorOnIt() {
        queue()
        val title = startMovingTheFirstUpcomingRow()
        compose.onNodeWithText(title).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        assertEquals("the step moved the row one place down", listOf(0 to 1), moves)
        compose.onNodeWithText(title).assertIsFocused()
    }

    @Test
    fun placingTheRowOpensItsGutter() {
        queue()
        val title = startMovingTheFirstUpcomingRow()
        compose.onNodeWithText(title).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        // The click leaves the cursor on the row it was on; the row keeps the focus through the
        // mode, so it reports no new focus event for the gutter to settle on.
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()

        compose.onNodeWithText(title).assertIsFocused()
        compose.onNodeWithContentDescription("Actions for $title").assertExists()
    }

    @Test
    fun cancellingPutsTheRowBackAndTheCursorWithIt() {
        queue()
        val title = startMovingTheFirstUpcomingRow()
        compose.onNodeWithText(title).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()

        assertEquals(
            "the cancel moved the row back where it was picked up",
            listOf(0 to 1, 1 to 0),
            moves
        )
        compose.onNodeWithText(title).assertIsFocused()
    }

    @Test
    fun aStepKeepsTheCursorOnTheRowBeingMoved() {
        queue()
        val title = startMovingTheFirstUpcomingRow()

        compose.onNodeWithText(title).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        assertEquals("the step moved the row one place down", listOf(0 to 1), moves)
        compose.onNodeWithText(title).assertIsFocused()
    }
}
