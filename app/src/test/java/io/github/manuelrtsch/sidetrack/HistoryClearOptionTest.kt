package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.library.HistoryScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * Clearing the play history belongs to the page that holds it, not to Settings: the entry lives in
 * the History page's Options bar, disappears when there is nothing to clear, and offers the same
 * timed restore every other list-wide edit does.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HistoryClearOptionTest {
    @get:Rule val compose = createComposeRule()

    private val chrome = ChromeState()
    private val recent = mutableStateOf(MockSpotifyDataSource.recentlyPlayed.take(3))

    private fun show(onUndo: () -> Unit = {}) {
        compose.setContent {
            hrln.interactive.sidekit.design.theme.SidekitTheme(
                spacing = hrln.interactive.sidekit.design.theme.SidekitSpacing.Compact
            ) {
                hrln.interactive.sidekit.design.canvas.SidekitCanvas(chrome = chrome) {
                    HistoryScreen(
                        PlaybackUiState(recent = recent.value),
                        ChromeUiState(),
                        onBack = {},
                        onPlay = {},
                        onAddToQueue = {},
                        onRemove = { null },
                        onNowPlaying = {},
                        onDismissNotice = {},
                        onDismissNowPlaying = {},
                        onClearHistory = {
                            val cleared = recent.value.isNotEmpty()
                            if (cleared) recent.value = emptyList()
                            cleared
                        },
                        onUndoClearHistory = {
                            recent.value = MockSpotifyDataSource.recentlyPlayed.take(3)
                            onUndo()
                        }
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `clear lives in Options and offers the restore`() {
        show()

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Clear history").performClick()
        compose.waitForIdle()

        // The rows are gone and the offer owns the bar, exactly as the queue's clear does.
        compose.onNodeWithText(chromeTitle).assertDoesNotExist()
        compose.onNodeWithText("Restore history").assertExists()
    }

    @Test
    fun `the restore puts the history back`() {
        var undone = 0
        show(onUndo = { undone++ })

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Clear history").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Restore history").performClick()
        compose.waitForIdle()

        assertEquals(1, undone)
        compose.onNodeWithText(chromeTitle).assertExists()
    }

    @Test
    fun `an empty history offers nothing to clear`() {
        recent.value = emptyList()
        show()

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Clear history").assertDoesNotExist()
    }

    private val chromeTitle = MockSpotifyDataSource.recentlyPlayed.first().title
}
