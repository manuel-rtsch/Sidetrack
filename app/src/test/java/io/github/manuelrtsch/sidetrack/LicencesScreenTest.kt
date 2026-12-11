package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.settings.LicencesScreen
import io.github.manuelrtsch.sidetrack.settings.licences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LicencesScreenTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @Test
    fun `every licence the app ships has a box, with its licence beside it`() {
        showLicences()

        // The list is lazy, so a box is real only once it is scrolled to; nine entries no longer
        // fit the viewport the way six did.
        licences.forEach { entry ->
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(entry.software))
            compose.onNodeWithText(entry.software).assertExists()
            assertTrue(
                "${entry.software} has no licence beside it",
                compose.onAllNodesWithText(entry.licence).fetchSemanticsNodes().isNotEmpty()
            )
        }
    }

    @Test
    fun `the first box takes focus and the d-pad walks the boxes`() {
        showLicences()

        // The box is the focus target and its text sits underneath, so match the focused box by
        // the software it holds rather than the text node itself.
        // The GPL boxes are clickable, so their text merges into them; the unmerged tree is what
        // still has the focus node and its texts apart.
        fun box(software: String) = compose.onNode(
            isFocused() and hasAnyDescendant(hasText(software)),
            useUnmergedTree = true
        )

        box("Sidetrack").assertExists()
        box("Sidetrack").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        box("InnerTubeX").assertExists()
    }

    @Test
    fun `the gpl boxes open the bundled licence, and the rest open nothing`() {
        val opened = mutableListOf<String>()
        showLicences(onOpen = { opened += it })

        compose.onNodeWithText("Sidetrack").performClick()
        compose.onNodeWithText("quackjs").performClick()
        compose.onNodeWithText("Sidetrack").performClick()
        compose.onNodeWithText("librespot").performClick()
        compose.waitForIdle()

        // Sidetrack, InnerTubeX and quackjs all carry the GPL text; the third-party notices do not
        // ship a copy of their own, so their box is a reading stop and nothing else.
        assertEquals(listOf("Sidetrack", "quackjs", "Sidetrack"), opened)
    }

    private fun showLicences(onOpen: (String) -> Unit = {}) {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas {
                    LicencesScreen(onBack = {}, onOpen = onOpen)
                }
            }
        }
        compose.waitForIdle()
    }
}
