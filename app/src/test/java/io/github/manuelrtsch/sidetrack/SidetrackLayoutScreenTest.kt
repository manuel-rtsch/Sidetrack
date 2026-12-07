package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.junit4.v2.createComposeRule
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
 * The layout page holds the three things that decide how much a screen shows: how tall a row is,
 * whether the action bar follows the input mode, and how much of Now Playing the cover takes.
 * The header choice that used to live here is gone — the header is one title line — so no row
 * offers it.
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

    private fun show() {
        compose.setContent {
            SidekitPreviewFrame { SidetrackLayoutScreen(onBack = {}) }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the page names both settings and their values`() {
        show()

        compose.onNodeWithText("Row height").assertExists()
        compose.onNodeWithText("Bar height").assertExists()
        compose.onNodeWithText("Now Playing").assertExists()
        // Rows start spacious, the bar is adaptive, Now Playing starts classic.
        compose.onNodeWithText("Spacious").assertExists()
        compose.onNodeWithText("Adaptive").assertExists()
        compose.onNodeWithText("Classic").assertExists()
        // The header is not a choice any more.
        compose.onNodeWithText("Header").assertDoesNotExist()
    }

    @Test
    fun `the row height row switches the media row density`() {
        show()

        compose.onNodeWithText("Row height").performClick()
        compose.waitForIdle()

        assertTrue(settings.compactRows)
        compose.onNodeWithText("Compact").assertExists()

        compose.onNodeWithText("Row height").performClick()
        compose.waitForIdle()

        assertFalse(settings.compactRows)
        compose.onNodeWithText("Spacious").assertExists()
    }

    @Test
    fun `the action bar row switches between adaptive and always tall`() {
        show()

        compose.onNodeWithText("Bar height").performClick()
        compose.waitForIdle()

        assertFalse(settings.adaptiveActionBar)
        compose.onNodeWithText("Always tall").assertExists()

        // Toggling back returns to the default and writes it through.
        compose.onNodeWithText("Bar height").performClick()
        compose.waitForIdle()

        assertTrue(settings.adaptiveActionBar)
        compose.onNodeWithText("Adaptive").assertExists()
    }

    @Test
    fun `the now playing row switches between the classic and backdrop layouts`() {
        show()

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
