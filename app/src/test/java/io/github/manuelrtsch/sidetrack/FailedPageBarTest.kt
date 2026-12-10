package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.LibraryUiState
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.library.LibraryPage
import io.github.manuelrtsch.sidetrack.library.LibraryScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A page that has nothing to show offers two buttons and no more: the way back, and the way to try
 * again. The screen's own action waits, because a control that leads to an empty list is a second
 * dead end beside the one being read — and on a keypad it is the difference between two places to
 * land and three, one of which cannot help.
 */
@RunWith(AndroidJUnit4::class)
class FailedPageBarTest {
    @get:Rule val compose = createComposeRule()

    /** The Library with the category it opens on failed and no cached rows behind it. */
    private fun showFailedLibrary() {
        compose.setContent {
            FailedLibrary()
        }
        compose.waitForIdle()
    }

    @Composable
    private fun FailedLibrary() {
        SidekitTheme(spacing = SidekitSpacing.Compact) {
            SidekitCanvas {
                LibraryScreen(
                    LibraryUiState(
                        libraryPages = mapOf(
                            LibraryFilter.Albums to LibraryPage(
                                error = UiText.of(R.string.service_no_connection)
                            )
                        ),
                        filter = LibraryFilter.Albums
                    ),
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
        }
    }

    @Test
    fun aFailedLibraryPageOffersBackAndTheRetryOnly() {
        showFailedLibrary()
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertIsDisplayed()
        compose.onNodeWithText("Search").assertDoesNotExist()
    }

    /** The action comes back with the page: a retry that worked must not leave the bar short. */
    @Test
    fun aLoadedLibraryPageOffersBackAndTheScreensOwnAction() {
        compose.showLibrary(LibraryFilter.Albums)
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onNodeWithText("Search").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertDoesNotExist()
    }
}
