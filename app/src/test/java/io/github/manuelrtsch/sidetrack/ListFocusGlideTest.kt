package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.listFade
import io.github.manuelrtsch.sidetrack.core.MediaRow
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.ui.ListFocusGlide
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The shared band every list now uses: the focused row lands one slot below the top. */
@RunWith(AndroidJUnit4::class)
class ListFocusGlideTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private val items = screenshotState().playback.upcoming.take(9)

    private fun list(padding: PaddingValues = PaddingValues(bottom = 16.dp)) {
        compose.setContent {
            SidekitPreviewFrame {
                val listState = rememberLazyListState()
                val gutters = rememberRowGutterState()
                val focusTracker = ListFocusGlide(padding, listState, gutters)
                SidekitList(padding, modifier = focusTracker, state = listState, focusScroll = false) {
                    itemsIndexed(items, key = { index, _ -> index }) { index, item ->
                        MediaRow(
                            item,
                            Modifier
                                .listFade(listState, index)
                                .onFocusChanged {
                                    if (it.isFocused) gutters.rowFocused(index) else gutters.rowUnfocused(index)
                                },
                            onClick = {}
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun top(index: Int): Float = compose.onNodeWithText(items[index].title).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun aStepParksTheFocusedRowInTheSecondSlot() {
        list()
        val listTop = top(0)
        val pitch = top(1) - top(0)

        compose.onNodeWithText(items[0].title).requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals("the first row stays at the head", listTop, top(0), 0.5f)

        compose.onNodeWithText(items[0].title).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals("the row above stays at the head", listTop, top(0), 0.5f)
        assertEquals("the focused row is in the second slot", listTop + pitch, top(1), 0.5f)

        compose.onNodeWithText(items[1].title).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals("the list moved one row", listTop, top(1), 0.5f)
        assertEquals("the focused row is in the second slot", listTop + pitch, top(2), 0.5f)
    }

    /**
     * The same park with top padding: a row's offset counts from the content's start, not from the
     * viewport's, so the glide has to add the padding back before it aims. Without the correction
     * the second step would stop short by exactly the padding.
     */
    @Test
    fun topPaddingStillParksTheFocusedRowOneSlotBelowTheFirst() {
        list(PaddingValues(top = 32.dp, bottom = 16.dp))
        val listTop = top(0)
        val pitch = top(1) - top(0)

        compose.onNodeWithText(items[0].title).requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals("the first row stays at the head", listTop, top(0), 0.5f)

        compose.onNodeWithText(items[0].title).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals("the row above stays at the head", listTop, top(0), 0.5f)
        assertEquals("the focused row is in the second slot", listTop + pitch, top(1), 0.5f)

        compose.onNodeWithText(items[1].title).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals("the list moved one row", listTop, top(1), 0.5f)
        assertEquals("the focused row is in the second slot", listTop + pitch, top(2), 0.5f)
    }
}
