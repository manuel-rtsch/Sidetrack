package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.SearchUiState
import io.github.manuelrtsch.sidetrack.search.SearchScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The screen keeps no action bar while the on-screen keyboard is up, so the IME's Done is the only
 * key left. With a searchable term it searches; below two letters there is nothing to search, and
 * a Done that did nothing at all left the keyboard, and with it the empty bar, in the way.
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
    fun aTermWorthSearchingIsSearchedByDone() {
        var submitted: String? = null
        show("night") { submitted = it }

        compose.onNode(hasSetTextAction()).performImeAction()

        assertEquals("night", submitted)
    }

    @Test
    fun doneBelowTwoLettersLeavesTheField() {
        show("b")

        // A term already in the field is worth refining, so the field opens focused.
        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNode(hasSetTextAction()).performImeAction()

        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    /**
     * The results page must not be opened behind the keyboard the field owns: it would draw blank
     * for the length of the keyboard's exit. The submit waits for the keyboard to go.
     */
    @Test
    fun theSubmitLeavesOnlyOnceTheKeyboardHasGone() {
        var submitted: String? = null
        var keyboardVisible by mutableStateOf(true)
        show("night", { keyboardVisible }) { submitted = it }

        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        assertNull("the page must not leave while the keyboard is up", submitted)

        compose.runOnIdle { keyboardVisible = false }
        compose.waitForIdle()
        assertEquals("night", submitted)
    }
}
