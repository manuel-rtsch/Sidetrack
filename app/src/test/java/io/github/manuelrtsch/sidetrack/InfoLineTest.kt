package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.ui.InfoLine
import io.github.manuelrtsch.sidetrack.ui.InfoLineText
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** A long credit spends a second line instead of ellipsising; a short one stays on one. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InfoLineTest {
    @get:Rule val compose = createComposeRule()

    private fun show(width: Int, credit: String, details: String) {
        compose.setContent {
            SidekitPreviewFrame {
                InfoLine(InfoLineText(credit, details), Modifier.width(width.dp))
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `facts move below a credit that does not fit beside them`() {
        show(160, "Northline Podcasts", "5 episodes")

        val credit = compose.onNodeWithText("Northline Podcasts").fetchSemanticsNode().boundsInRoot
        val details = compose.onNodeWithText("5 episodes").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "facts should start under the credit, not beside it",
            details.top >= credit.bottom
        )
    }

    @Test
    fun `stacked facts stay left with the credit`() {
        show(160, "Northline Podcasts", "5 episodes")

        val credit = compose.onNodeWithText("Northline Podcasts").fetchSemanticsNode().boundsInRoot
        val details = compose.onNodeWithText("5 episodes").fetchSemanticsNode().boundsInRoot
        assertTrue("the second row starts under the credit", abs(credit.left - details.left) < 2f)
    }

    @Test
    fun `a short line keeps credit and facts on one row`() {
        show(360, "You", "8 tracks")

        val credit = compose.onNodeWithText("You").fetchSemanticsNode().boundsInRoot
        val details = compose.onNodeWithText("8 tracks", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "both labels should share a baseline",
            abs(credit.center.y - details.center.y) < 2f
        )
    }

    /** A line with nothing to open stays a label: Enter would have nothing to run. */
    @Test
    fun `a line with no destination is not a focus stop`() {
        val focus = FocusRequester()
        compose.setContent {
            SidekitPreviewFrame {
                InfoLine(
                    InfoLineText("Spotify", "8 tracks"),
                    Modifier.width(300.dp).focusRequester(focus),
                    focusStop = true
                )
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { runCatching { focus.requestFocus() } }
        compose.waitForIdle()
        compose.onNode(isFocused()).assertDoesNotExist()
    }

    /** The link arrow belongs to the focused stop: unfocused, the facts keep the room it would take. */
    @Test
    fun `the link arrow only shows while the line holds focus`() {
        val focus = FocusRequester()
        compose.setContent {
            SidekitPreviewFrame {
                InfoLine(
                    InfoLineText("Spotify", "8 tracks"),
                    Modifier.width(300.dp).focusRequester(focus),
                    onClick = {}
                )
            }
        }
        compose.waitForIdle()
        val unfocused = compose.onNodeWithText("8 tracks", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { focus.requestFocus() }
        compose.waitForIdle()
        val focused = compose.onNodeWithText("8 tracks", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val arrowSlot = with(compose.density) { 10.dp.toPx() }
        assertTrue(
            "the arrow pushes the facts left of where they rest unfocused",
            focused.right <= unfocused.right - arrowSlot
        )
    }
}
