package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LicencesScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `every licence the app ships has a box, with its licence beside it`() {
        showLicences()

        licences.forEach { entry ->
            compose.onNodeWithText(entry.software).assertExists()
            // Three entries share MIT, so count the copies instead of asking for one by text.
            assertEquals(
                licences.count { it.licence == entry.licence },
                compose.onAllNodesWithText(entry.licence).fetchSemanticsNodes().size
            )
        }
    }

    @Test
    fun `the first box takes focus and the d-pad walks the boxes`() {
        showLicences()

        // The box is the focus target and its text sits underneath, so match the focused box by
        // the software it holds rather than the text node itself.
        fun box(software: String) = compose.onNode(isFocused() and hasAnyDescendant(hasText(software)))

        box("Sidetrack").assertExists()
        box("Sidetrack").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        box("Sidekit fork (Harlen Postill)").assertExists()
    }

    private fun showLicences() {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas {
                    LicencesScreen(onBack = {})
                }
            }
        }
        compose.waitForIdle()
    }
}
