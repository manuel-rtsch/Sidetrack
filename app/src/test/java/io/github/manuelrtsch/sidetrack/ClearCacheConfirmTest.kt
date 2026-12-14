package io.github.manuelrtsch.sidetrack

import android.text.format.Formatter
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.core.AccountUiState
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.settings.SettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * Clearing the cache cannot be undone by anyone, so the Options entry asks before it writes: the
 * question is the bar, and the close square is the "no". The entry names the size it would clear.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClearCacheConfirmTest {
    @get:Rule val compose = createComposeRule()

    private var cleared = 0
    private val chrome = ChromeState()

    private fun show() {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas(chrome = chrome) {
                    SettingsScreen(
                        AccountUiState(cacheSizeBytes = 69L * 1024 * 1024),
                        ChromeUiState(),
                        serviceName = "Spotify",
                        onBack = {},
                        onPlayback = {},
                        onClearCache = { cleared += 1 },
                        onAccount = {},
                        onDismissNotice = {},
                        onAppearance = {}
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun openClearCache() {
        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()
        val size = Formatter.formatShortFileSize(
            ApplicationProvider.getApplicationContext(),
            69L * 1024 * 1024
        )
        compose.onNodeWithText("Clear cache ($size)").performClick()
        compose.waitForIdle()
    }

    @Test
    fun theEntryAsksBeforeItClears() {
        show()
        openClearCache()

        assertEquals("The entry only asks", 0, cleared)
        compose.onNodeWithContentDescription(
            "Clear the cache? Nothing can be brought back"
        ).assertExists()

        compose.onNodeWithContentDescription(
            "Clear the cache? Nothing can be brought back"
        ).performClick()
        compose.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun theCloseSquareCancelsAndTouchesNothing() {
        show()
        openClearCache()

        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.waitForIdle()

        assertEquals(0, cleared)
        compose.onNodeWithContentDescription(
            "Clear the cache? Nothing can be brought back"
        ).assertDoesNotExist()
    }
}
