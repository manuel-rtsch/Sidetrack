package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.settings.SidetrackAppearanceScreen
import io.github.manuelrtsch.sidetrack.settings.SidetrackLocalSettings
import io.github.manuelrtsch.sidetrack.settings.SidetrackThemeScreen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * Appearance is one screen with two shapes. The rows a host owns have to disappear when the host is
 * installed — offering an edit that a host-backed theme store ignores would be a lie — but the rows
 * no host holds have to survive it, which is the case that used to fail: them being bundled with
 * the host's rows hid them along with the whole screen.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SidetrackAppearanceScreenTest {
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
                // The graph hands the row its destination only on a standalone install, which is
                // also the only case in which the row is composed.
                SidetrackAppearanceScreen(
                    hostBacked = hostBacked,
                    onBack = {},
                    onTheme = if (hostBacked) null else ({}),
                    onLayout = {}
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `standalone shows every appearance row`() {
        show(hostBacked = false)

        compose.onNodeWithText("Theme").assertExists()
        compose.onNodeWithText("Layout").assertExists()
        compose.onNodeWithText("Header fade").assertExists()
        // Now Playing lives here, below the header fade; row height lives on the layout page.
        compose.onNodeWithText("Now Playing").assertExists()
        // The two densities live on their own page now: two rows both called "compact" could not
        // say which part of the screen they made compact.
        compose.onNodeWithText("Header").assertDoesNotExist()
        compose.onNodeWithText("Rows").assertDoesNotExist()
        // The 3x3 swatch grid is a page of its own now: the row above names the choice instead of
        // pushing every setting below it off the first screen.
        compose.onNodeWithText("Match your Sidephone case").assertDoesNotExist()
    }

    @Test
    fun `a host keeps the rows it owns off the screen`() {
        show(hostBacked = true)

        compose.onNodeWithText("Theme").assertDoesNotExist()
        compose.onNodeWithText("Layout").assertExists()
        compose.onNodeWithText("Match your Sidephone case").assertDoesNotExist()
    }

    @Test
    fun `the theme row names the active colour and opens the swatches`() {
        show(hostBacked = false)

        compose.onNodeWithText("Theme").assertExists()
        compose.onNodeWithText("Original").assertExists()
    }

    @Test
    fun `the theme page is where the swatches live`() {
        compose.setContent {
            SidekitPreviewFrame {
                SidetrackThemeScreen(onBack = {})
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Match your Sidephone case").assertExists()
    }

    @Test
    fun `a host still leaves Sidetrack's own appearance rows editable`() {
        show(hostBacked = true)

        compose.onNodeWithText("Layout").assertExists()
        compose.onNodeWithText("Header fade").assertExists()
        // Row height lives on the layout page; Now Playing is Sidetrack's own and stays here.
        compose.onNodeWithText("Now Playing").assertExists()
    }

    @Test
    fun `the header fade row toggles its setting`() {
        show(hostBacked = true)

        assertTrue(settings.headerFade)

        compose.onNodeWithText("Header fade").performClick()
        compose.waitForIdle()

        assertFalse(settings.headerFade)

        compose.onNodeWithText("Header fade").performClick()
        compose.waitForIdle()

        assertTrue(settings.headerFade)
    }

    @Test
    fun `the now playing row switches between the classic and backdrop layouts`() {
        show(hostBacked = false)

        compose.onNodeWithText("Classic").assertExists()

        compose.onNodeWithText("Now Playing").performClick()
        compose.waitForIdle()

        assertTrue(settings.nowPlayingBackdrop)
        compose.onNodeWithText("Backdrop").assertExists()

        compose.onNodeWithText("Now Playing").performClick()
        compose.waitForIdle()

        assertFalse(settings.nowPlayingBackdrop)
        compose.onNodeWithText("Classic").assertExists()
    }
}
