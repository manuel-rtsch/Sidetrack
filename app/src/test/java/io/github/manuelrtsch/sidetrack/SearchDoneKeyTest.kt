package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.SearchUiState
import io.github.manuelrtsch.sidetrack.search.SearchScreen
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * Done leaves the field and returns the bar; it never launches a search on its own, whether the
 * on-screen keyboard was up or not. Searching is the Search action or a keypad's Enter / OK.
 * Below two letters there is nothing to search, so Done still leaves the field.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchDoneKeyTest {
    @get:Rule val compose = createComposeRule()

    private fun show(
        query: String,
        keyboardVisible: () -> Boolean = { false },
        onSearch: (String) -> Unit = {}
    ) {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing()) {
                SidekitCanvas {
                    SearchScreen(
                        SearchUiState(query = query),
                        ChromeUiState(),
                        onBack = {},
                        onSearch = onSearch,
                        onClear = {},
                        onRemoveHistory = {},
                        onScopes = {},
                        onNowPlaying = {},
                        onDismissNotice = {},
                        onDismissNowPlaying = {},
                        keyboardVisible = keyboardVisible()
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun doneLeavesTheFieldWithoutSearching() {
        var submitted: String? = null
        show("night") { submitted = it }

        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        compose.onNodeWithText("Search").assertExists()
        assertNull("Done must not launch a search", submitted)
    }

    @Test
    fun doneBelowTwoLettersLeavesTheField() {
        show("b")

        // A term already in the field is worth refining, so the field opens focused.
        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNode(hasSetTextAction()).performImeAction()

        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun doneWithTheKeyboardUpOnlyLeavesTheField() {
        var submitted: String? = null
        var keyboardVisible by mutableStateOf(true)
        show("night", { keyboardVisible }) { submitted = it }

        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsNotFocused()

        compose.runOnIdle { keyboardVisible = false }
        compose.waitForIdle()
        assertNull("Done with the keyboard up must not launch a search", submitted)
    }
}
