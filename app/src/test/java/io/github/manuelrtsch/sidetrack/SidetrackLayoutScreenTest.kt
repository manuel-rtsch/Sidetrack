package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.settings.SidetrackLayoutScreen
import io.github.manuelrtsch.sidetrack.settings.SidetrackLocalSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The layout page holds the things that decide how much a screen shows: how tall a row is and
 * whether the action bar follows the input mode. The header choice that used to live here is gone —
 * the header is one title line — so no row offers it, and the Now Playing choice moved to the
 * Appearance parent screen, below the header fade.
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
        // Rows start spacious, the bar is adaptive.
        compose.onNodeWithText("Spacious").assertExists()
        compose.onNodeWithText("Adaptive").assertExists()
        // The header is not a choice any more, and Now Playing lives on the Appearance parent.
        compose.onNodeWithText("Header").assertDoesNotExist()
        compose.onNodeWithText("Now Playing").assertDoesNotExist()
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
}
