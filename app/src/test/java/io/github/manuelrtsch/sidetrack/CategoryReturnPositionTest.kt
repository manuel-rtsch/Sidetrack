package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.LibraryUiState
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.library.LibraryPage
import io.github.manuelrtsch.sidetrack.library.LibraryScreen
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A category page — the Library's Liked Songs — taken away from and brought back the way the back
 * stack does it: the destination is disposed with its saveable state kept, and composed again on
 * the way back.
 *
 * This is the screen that put the cursor back on its category row on every return, and the category
 * row only owns the cursor at the top of the list, so restoring it was also the scroll reset.
 */
@RunWith(AndroidJUnit4::class)
class CategoryReturnPositionTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    // The catalogue's liked songs are ten rows, too short to have a middle: repeat them until the
    // page is long enough for a return to be visible.
    private val items: List<Track> = run {
        val liked = runBlocking { MockSpotifyDataSource.library(LibraryFilter.LikedSongs).items }
            .filterIsInstance<Track>()
        List(30) { index -> liked[index % liked.size].copy(id = "row$index", title = "row $index") }
    }

    /** Outside the composition, so the test can take the page away and put it back. */
    private var elsewhere by mutableStateOf(false)

    @Composable
    private fun Library(filter: LibraryFilter = LibraryFilter.LikedSongs) {
        LibraryScreen(
            LibraryUiState(libraryPages = mapOf(filter to LibraryPage(items)), filter = filter),
            SavedUiState(),
            PlaybackUiState(),
            ChromeUiState(),
            onBack = {},
            onSearch = {},
            onFilter = {},
            onAddToQueue = {},
            onEnsureSavedTrack = {},
            onLoadMore = {},
            onNowPlaying = {},
            onRetry = {},
            onCreatePlaylist = {},
            canCreatePlaylist = false,
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    private fun show() {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas {
                    val holder = rememberSaveableStateHolder()
                    if (elsewhere) {
                        // The page a row opened: the library is not composed while it is up.
                        holder.SaveableStateProvider("elsewhere") { }
                    } else {
                        holder.SaveableStateProvider("library") { Library() }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("row 0").assertIsDisplayed()
    }

    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Test
    fun comingBackFromARowPageKeepsTheRowAndTheSlot() {
        show()
        compose.onAllNodes(hasScrollAction())[0].performScrollToIndex(15)
        compose.onNodeWithText("row 14").requestFocus()
        settle()
        compose.onNodeWithText("row 14").assertIsDisplayed().assertIsFocused()

        elsewhere = true
        settle()
        elsewhere = false
        settle()

        compose.onNodeWithText("row 14").assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("row 0").assertDoesNotExist()
    }

    @Test
    fun aReturnWithoutACursorKeepsTheSlotAndAsksForNoRow() {
        show()
        // Scrolled, never focused a row: the slot is the reading position, and there is no cursor
        // to put back — asking for one would move the page.
        compose.onAllNodes(hasScrollAction())[0].performScrollToIndex(15)
        settle()

        elsewhere = true
        settle()
        elsewhere = false
        settle()

        compose.onNodeWithText("row 14").assertIsDisplayed()
        compose.onNodeWithText("row 0").assertDoesNotExist()
    }

    @Test
    fun aFreshCategoryStartsAtTheTopOnItsFilterRow() {
        show()
        settle()
        compose.onNodeWithText("row 0").assertIsDisplayed()
        compose.onNodeWithText("row 14").assertDoesNotExist()
    }
}
