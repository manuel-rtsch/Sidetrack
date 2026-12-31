package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.action.NoticeKind
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.SearchUiState
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.search.SearchScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * Removing one remembered term leaves the cursor in the page, not on the edit field: the field
 * taking focus would raise the keyboard over the list the user is still editing. The next row
 * takes its place, else the one above; when nothing is left the action bar owns the cursor.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchHistoryRemoveFocusTest {
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private var search by mutableStateOf(
        SearchUiState(searchHistory = listOf("night", "aurora", "midnight"))
    )
    private var chromeUi by mutableStateOf(ChromeUiState())
    private val chrome = ChromeState()

    private fun show() {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing()) {
                SidekitCanvas(chrome = chrome) {
                    SearchScreen(
                        search,
                        chromeUi,
                        onBack = {},
                        onSearch = {},
                        onClear = {},
                        onRemoveHistory = { term ->
                            search = search.copy(searchHistory = search.searchHistory - term)
                            chromeUi = ChromeUiState(
                                notice = UiText.of(R.string.notice_removed_search_term),
                                noticeKind = NoticeKind.Success
                            )
                        },
                        onScopes = {},
                        onNowPlaying = {},
                        onDismissNotice = { chromeUi = ChromeUiState() },
                        onDismissNowPlaying = {},
                        keyboardVisible = false
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun remove(term: String) {
        compose.onNodeWithText(term).requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        compose.onNodeWithText(term).performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Remove").assertIsFocused()
        compose.onNodeWithContentDescription("Remove").performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
    }

    @Test
    fun removingARowFocusesTheNextRow() {
        show()

        remove("night")

        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        compose.onNodeWithText("aurora").assertIsFocused()
    }

    @Test
    fun removingTheLastRowFocusesTheRowAbove() {
        show()

        remove("midnight")

        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        compose.onNodeWithText("aurora").assertIsFocused()
    }

    @Test
    fun removingTheLastRowTakesTheActionBar() {
        search = SearchUiState(searchHistory = listOf("night"))
        show()

        remove("night")

        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        compose.onNodeWithText("Removed search term").assertExists()
        compose.onNode(isFocused() and hasClickAction()).assertExists()
    }
}
