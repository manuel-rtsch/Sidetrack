package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.LibraryUiState
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.SearchUiState
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.library.CollectionScreen
import io.github.manuelrtsch.sidetrack.library.LibraryPage
import io.github.manuelrtsch.sidetrack.library.LibraryScreen
import io.github.manuelrtsch.sidetrack.search.SearchResultsScreen
import io.github.manuelrtsch.sidetrack.search.SearchScreen
import kotlinx.coroutines.runBlocking

/**
 * The three screens the focus and semantics tests drive, each rendered the way the app renders it:
 * inside the theme, on the canvas, with every callback that test does not exercise already
 * answered.
 *
 * Only what a test drives is a parameter. This one hoists the selected category too, so a swap goes
 * through the screen's own `onFilter` and the list it grows is the catalogue's, which is what the
 * focus tests need to be looking at.
 */
fun ComposeContentTestRule.showLibrary(
    start: LibraryFilter,
    supportedFilters: Set<LibraryFilter> = LibraryFilter.entries.toSet(),
    onFilter: (LibraryFilter) -> Unit = {}
) {
    val pages = LibraryFilter.entries.associateWith {
        runBlocking { MockSpotifyDataSource.library(it).items }
    }
    setContent {
        SidekitTheme(spacing = SidekitSpacing.Compact) {
            SidekitCanvas {
                var filter by remember { mutableStateOf(start) }
                LibraryScreen(
                    LibraryUiState(
                        libraryPages = mapOf(filter to LibraryPage(pages.getValue(filter))),
                        filter = filter
                    ),
                    SavedUiState(),
                    PlaybackUiState(),
                    ChromeUiState(),
                    onBack = {},
                    onSearch = {},
                    onFilter = {
                        onFilter(it)
                        filter = it
                    },
                    onAddToQueue = {},
                    onEnsureSavedTrack = {},
                    onLoadMore = {},
                    onNowPlaying = {},
                    onRetry = {},
                    onCreatePlaylist = {},
                    canCreatePlaylist = false,
                    supportedFilters = supportedFilters,
                    onDismissNotice = {},
                    onDismissNowPlaying = {}
                )
            }
        }
    }
    waitForIdle()
}

/**
 * [CollectionScreen] with every callback a semantics or screenshot test does not drive already
 * answered. [onEdit] is the one the tests vary, because a playlist the account owns trades its Save
 * tile for Edit.
 */
@Composable
fun CollectionShot(collection: Collection, state: SidetrackUiState, onEdit: (() -> Unit)? = null) {
    CollectionScreen(
        collection,
        state.saved,
        state.playback,
        state.chrome,
        onBack = {},
        onPlay = {},
        onPlayShuffled = {},
        onPlayPause = {},
        onItem = {},
        onSave = {},
        onArtist = {},
        onAddToQueue = {},
        onAddItemToQueue = {},
        onEnsureSavedTrack = {},
        onNowPlaying = {},
        onArtwork = {},
        onLoadMore = {},
        loadingMore = false,
        onDismissNotice = {},
        onDismissNowPlaying = {},
        onEdit = onEdit
    )
}

/** Renders the results of [query] in the categories of [scopes] the service can answer. */
fun ComposeContentTestRule.showSearchResults(
    query: String = "night",
    scopes: Set<SearchScope> = SearchScope.entries.toSet(),
    supportedScopes: Set<SearchScope> = SearchScope.entries.toSet(),
    saved: SavedUiState = SavedUiState()
) {
    val results = runBlocking { MockSpotifyDataSource.search(query, scopes, 0, 100) }
    val state = SearchUiState(query = query, searchResults = results, searchScopes = scopes)
    setContent {
        SidekitTheme(spacing = SidekitSpacing.Compact) {
            SidekitCanvas {
                SearchResultsScreen(
                    state,
                    saved,
                    ChromeUiState(),
                    supportedScopes = supportedScopes,
                    onBack = {},
                    onAddToQueue = {},
                    onEnsureSavedTrack = {},
                    onLoadMore = {},
                    onRetry = {},
                    onScopes = {},
                    onEditSearch = {},
                    onNowPlaying = {},
                    onDismissNotice = {},
                    onDismissNowPlaying = {}
                )
            }
        }
    }
    waitForIdle()
}

/** Renders the search screen with [query] typed into its field. */
fun ComposeContentTestRule.showSearchField(query: String) {
    setContent {
        SidekitTheme(spacing = SidekitSpacing.Compact) {
            SidekitCanvas {
                SearchScreen(
                    SearchUiState(query = query),
                    ChromeUiState(),
                    onBack = {},
                    onSearch = {},
                    onClear = {},
                    onRemoveHistory = {},
                    onScopes = {},
                    onNowPlaying = {},
                    onDismissNotice = {},
                    onDismissNowPlaying = {}
                )
            }
        }
    }
    waitForIdle()
}
