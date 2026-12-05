package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The layout page holds the two densities that used to be two rows called "compact" something. Each
 * row names its subject and its value, and the header row is the host's to hold: a host-backed theme
 * store ignores the write, so the row must not be there to make the offer.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SidetrackLayoutScreenTest {
    @get:Rule val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val settings by lazy { SidetrackLocalSettings(context) }

    @Before
    fun clearSettings() {
        context.getSharedPreferences(SidetrackLocalSettings.FILE, 0).edit().clear().commit()
    }

    private fun show(hostBacked: Boolean) {
        compose.setContent {
            SidekitPreviewFrame {
                SidetrackLayoutScreen(hostBacked = hostBacked, onBack = {})
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `standalone names both densities and their values`() {
        show(hostBacked = false)

        compose.onNodeWithText("Header").assertExists()
        compose.onNodeWithText("Rows").assertExists()
        // Standalone Sidetrack seeds the compact header, and its rows start spacious.
        compose.onAllNodesWithText("Compact").assertCountEquals(1)
        compose.onNodeWithText("Spacious").assertExists()
    }

    @Test
    fun `the header row switches between compact and full chrome`() {
        show(hostBacked = false)

        compose.onNodeWithText("Header").performClick()
        compose.waitForIdle()

        assertFalse(context.getSharedPreferences(SidetrackLocalSettings.FILE, 0).getBoolean("compact_layout", true))
        compose.onNodeWithText("Full").assertExists()
        compose.onNodeWithText("Compact").assertDoesNotExist()

        compose.onNodeWithText("Header").performClick()
        compose.waitForIdle()

        assertTrue(context.getSharedPreferences(SidetrackLocalSettings.FILE, 0).getBoolean("compact_layout", false))
        compose.onNodeWithText("Compact").assertExists()
    }

    @Test
    fun `the rows row switches the media row density`() {
        show(hostBacked = false)

        compose.onNodeWithText("Rows").performClick()
        compose.waitForIdle()

        assertTrue(settings.compactRows)
        // Both densities now read Compact: the header was seeded that way on a standalone install.
        compose.onAllNodesWithText("Compact").assertCountEquals(2)

        compose.onNodeWithText("Rows").performClick()
        compose.waitForIdle()

        assertFalse(settings.compactRows)
        compose.onNodeWithText("Spacious").assertExists()
    }

    @Test
    fun `a host keeps its header row off the page but leaves the rows row`() {
        show(hostBacked = true)

        compose.onNodeWithText("Header").assertDoesNotExist()
        compose.onNodeWithText("Rows").assertExists()

        compose.onNodeWithText("Rows").performClick()
        compose.waitForIdle()

        assertTrue(settings.compactRows)
    }
}
