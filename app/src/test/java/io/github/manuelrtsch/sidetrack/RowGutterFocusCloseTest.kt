package io.github.manuelrtsch.sidetrack

import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.ui.RowGutterState
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * A key move gives the row that lost the focus time to close its gutter before the list glides to
 * the next one. The state records which open gutter the focus closed, and when; a swipe reveal is
 * untouched.
 */
@RunWith(AndroidJUnit4::class)
class RowGutterFocusCloseTest {
    @get:Rule val compose = createComposeRule()

    private var state: RowGutterState? = null

    private fun show() {
        compose.mainClock.autoAdvance = false
        compose.setContent { Host { state = rememberRowGutterState() } }
        compose.mainClock.advanceTimeByFrame()
    }

    /** The open delay is a real coroutine delay, so the clock and the looper both have to move. */
    private fun settle() {
        repeat(4) {
            compose.mainClock.advanceTimeBy(120)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120))
            compose.waitForIdle()
        }
    }

    private fun state(): RowGutterState = requireNotNull(state)

    @Test
    fun `moving the focus on marks the open gutter to close first`() {
        show()
        compose.runOnIdle { state().rowFocused("a") }
        settle()
        assertEquals("a", state().openKey)

        compose.runOnIdle { state().rowFocused("b") }
        assertEquals("the row that lost the focus", "a", state().focusClosingKey)
        assertNull("the old gutter is no longer open", state().openKey)

        settle()
        assertEquals("the new row opens after its settle", "b", state().openKey)
        assertNull("the close marker is spent once the new gutter opens", state().focusClosingKey)
    }

    @Test
    fun `a focused row alone does not open its detail`() {
        show()
        compose.runOnIdle { state().rowFocused("a") }
        settle()
        assertEquals("a", state().openKey)
        assertFalse(
            "the row keeps its square closed until the keypad enters it",
            state().isDetailOpen("a")
        )
    }

    @Test
    fun `the detail follows the focus into the gutter square`() {
        show()
        compose.runOnIdle { state().rowFocused("a") }
        settle()

        compose.runOnIdle { state().gutterFocused("a") }
        assertTrue("the square now owns the keypad focus", state().isDetailOpen("a"))

        compose.runOnIdle { state().gutterUnfocused("a") }
        assertFalse("leaving the square closes the detail again", state().isDetailOpen("a"))
    }

    @Test
    fun `a swipe opens the detail as soon as the square is revealed`() {
        show()
        compose.runOnIdle { state().reveal("a") }
        assertTrue(state().isDetailOpen("a"))
        assertEquals("the swipe does not wait for a focus settle", null, state().openKey)
    }

    @Test
    fun `a swipe reveal does not close the row it replaces`() {
        show()
        compose.runOnIdle {
            state().rowFocused("a")
            state().openKey = "a"
            state().reveal("b")
        }
        assertNull(state().focusClosingKey)
        assertEquals("b", state().touchedKey)
    }

    @Composable
    private fun Host(content: @Composable () -> Unit) {
        SidekitPreviewFrame { content() }
    }
}
