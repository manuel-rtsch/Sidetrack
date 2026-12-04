package io.github.manuelrtsch.sidetrack

import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.ui.RowGutterState
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * A key move must not leave the row that lost the focus sliding sideways while the list glides to
 * the next one. The state records which open gutter was closed by the focus so [GutterRow] can
 * snap it shut; a swipe reveal is untouched.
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
    fun `moving the focus on marks the open gutter to snap shut`() {
        show()
        compose.runOnIdle { state().rowFocused("a") }
        settle()
        assertEquals("a", state().openKey)

        compose.runOnIdle { state().rowFocused("b") }
        // Two short ticks apply the focus write and restart the effect, still short of the
        // 250 ms open delay.
        repeat(2) {
            compose.mainClock.advanceTimeBy(90)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(90))
            compose.waitForIdle()
        }
        assertEquals("the row that lost the focus", "a", state().focusClosingKey)
        assertNull("the old gutter is no longer open", state().openKey)

        settle()
        assertEquals("the new row opens after its settle", "b", state().openKey)
        assertNull("the snap marker is spent once the new gutter opens", state().focusClosingKey)
    }

    @Test
    fun `a swipe reveal does not snap the row it replaces`() {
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
