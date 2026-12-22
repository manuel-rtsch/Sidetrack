package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.SearchUiState
import io.github.manuelrtsch.sidetrack.search.SearchResultsScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * A first search keeps the app's loading identity: the record, with the query as the title, not a
 * text row in a list that happens to be empty. The category row stays out of the way until there
 * is something to filter.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchLoadingTest {
    @get:Rule val compose = createComposeRule()

    private fun showLoading(keyboardVisible: () -> Boolean = { false }) {
        compose.setContent {
            SidekitPreviewFrame {
                SearchResultsScreen(
                    SearchUiState(query = "night", searchPending = true),
                    SavedUiState(),
                    ChromeUiState(),
                    onBack = {},
                    onAddToQueue = {},
                    onEnsureSavedTrack = {},
                    onLoadMore = {},
                    onRetry = {},
                    onEditSearch = {},
                    onNowPlaying = {},
                    onDismissNotice = {},
                    onDismissNowPlaying = {},
                    keyboardVisible = keyboardVisible()
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun theFirstSearchShowsTheRecordNamedByTheQuery() {
        showLoading()
        // One node carries the whole block, so the title is a description rather than text.
        compose.onNodeWithContentDescription("Searching for \"night\"…").assertExists()
        compose.onNodeWithContentDescription("Searching").assertDoesNotExist()
        compose.onNodeWithContentDescription("Tracks").assertDoesNotExist()
    }

    /**
     * The submit that lands here is pressed on the field that owns the keyboard, so the page arrives
     * with the keyboard still closing. The page and its bar wait for it to leave instead of drawing
     * under it.
     */
    @Test
    fun thePageWaitsForTheKeyboardToLeave() {
        var keyboardVisible by mutableStateOf(true)
        showLoading { keyboardVisible }
        compose.onNodeWithContentDescription("Searching for \"night\"…").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        compose.runOnIdle { keyboardVisible = false }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Searching for \"night\"…").assertExists()
        compose.onNodeWithContentDescription("Back").assertExists()
    }
}
