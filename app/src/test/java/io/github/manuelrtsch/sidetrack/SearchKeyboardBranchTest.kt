package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.SearchUiState
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.search.SearchScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * What the landing screen gives up to the on-screen keyboard, at the layout rather than in a rule.
 *
 * The keyboard state is a parameter because `WindowInsets` cannot be faked in Robolectric and
 * Sidekit's own seam is internal, so this branch used to be reachable only by hand.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchKeyboardBranchTest {
    @get:Rule val compose = createComposeRule()

    private fun show(
        query: String = "",
        history: List<String> = emptyList(),
        keyboardVisible: Boolean,
        chrome: ChromeState = ChromeState()
    ) {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing()) {
                SidekitCanvas(chrome = chrome) {
                    SearchScreen(
                        SearchUiState(query = query, searchHistory = history),
                        ChromeUiState(),
                        onBack = {},
                        onSearch = {},
                        onClear = {},
                        onRemoveHistory = {},
                        onScopes = {},
                        onNowPlaying = {},
                        onDismissNotice = {},
                        onDismissNowPlaying = {},
                        keyboardVisible = keyboardVisible
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun theEmptyStateHintIsNotDrawnUnderTheKeyboard() {
        show(keyboardVisible = true)

        compose.onNodeWithText("Type at least two letters").assertDoesNotExist()
        compose.onNodeWithText("Keep typing").assertDoesNotExist()
    }

    @Test
    fun theHintIsDrawnWhenTheKeyboardIsDown() {
        show(keyboardVisible = false)

        compose.onNodeWithText("Type at least two letters").assertExists()
    }

    @Test
    fun theBarIsEmptyUnderTheKeyboard() {
        val chrome = ChromeState()
        show(query = "night", history = listOf("night"), keyboardVisible = true, chrome = chrome)

        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        // The keyboard owns the screen, so it takes Options with it: nothing to clear by button.
        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()
        compose.onNodeWithText("No options here").assertExists()
    }

    @Test
    fun theBarReturnsWithTheKeyboardDown() {
        show(query = "night", history = listOf("night"), keyboardVisible = false)

        compose.onNodeWithContentDescription("Back").assertExists()
    }

    @Test
    fun theClearIsAnOptionRatherThanACloseSquare() {
        val chrome = ChromeState()
        show(query = "night", history = listOf("night"), keyboardVisible = false, chrome = chrome)

        // A close square in the bar's trailing slot, which is where it used to sit, sharing a glyph
        // and a tone with the one PromptBars uses for "this changes nothing".
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Clear the search field").assertExists()
    }

    @Test
    fun theHistoryClearIsAnOptionRatherThanAnEmptyBarButton() {
        val chrome = ChromeState()
        show(query = "", history = listOf("night"), keyboardVisible = false, chrome = chrome)

        compose.onNodeWithContentDescription("Clear search history").assertDoesNotExist()

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Clear search history").assertExists()
    }

    @Test
    fun theOptionsBarHoldsOneCloseSquare() {
        val chrome = ChromeState()
        show(query = "night", history = listOf("night"), keyboardVisible = false, chrome = chrome)

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        // Sidekit appends the screen's trailing zone to the options bar, so a screen that publishes
        // one puts two identical squares on the bar. The clear lives in Options now, and the only
        // close left is Sidekit's.
        compose.onAllNodesWithContentDescription("Close options").assertCountEquals(1)
        compose.onNodeWithContentDescription("Clear the search field").assertExists()
    }
}
