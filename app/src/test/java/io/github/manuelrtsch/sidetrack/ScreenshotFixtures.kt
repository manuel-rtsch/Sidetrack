package io.github.manuelrtsch.sidetrack

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.library.ArtistScreen
import io.github.manuelrtsch.sidetrack.library.LibraryPage
import io.github.manuelrtsch.sidetrack.library.LibraryScreen
import io.github.manuelrtsch.sidetrack.library.SidetrackHomeScreen
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.playback.Transport
import io.github.manuelrtsch.sidetrack.search.itemsFor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

/**
 * The demo state the screenshots are rendered from: one current track, a seeded history and a
 * full library, all served by [MockSpotifyDataSource]'s fictional pack so no personal content is
 * ever drawn.
 */
internal fun screenshotState(): SidetrackUiState {
    val recent = MockSpotifyDataSource.recentlyPlayed
    val current = recent.first()
    return SidetrackUiState(
        current = current,
        upcoming = recent.drop(1),
        history = recent.drop(3),
        recent = recent,
        libraryPages = mapOf(
            LibraryFilter.Albums to LibraryPage(
                runBlocking { MockSpotifyDataSource.library(LibraryFilter.Albums).items }
            )
        ),
        librarySections = runBlocking {
            LibraryFilter.entries.associateWith {
                MockSpotifyDataSource.library(it, 0, CATALOG_PAGE_SIZE).items
            }
        },
        librarySectionHasMore = LibraryFilter.entries.toSet(),
        searchPages = mapOf(
            "night" to SearchScope.entries.associateWith { scope ->
                val items = runBlocking {
                    MockSpotifyDataSource.search("night", setOf(scope))
                }.itemsFor(scope)
                LibraryPage(items = items, hasMore = items.size >= CATALOG_PAGE_SIZE)
            }
        ),
        transport = Transport.Playing,
        // The queue came from the album the current track sits on, so the album page's tile can
        // show Pause and its row can carry the marker.
        origin = (current as? Track)?.takeIf { it.albumId.isNotEmpty() }
            ?.let { MediaKey(it.service, MediaType.Album, it.albumId) },
        // The screens match an encoded media key, not a bare id: a raw id would silently render
        // every shot as unsaved, and no baseline would ever show a liked track.
        savedTrackIds = setOf(current.key.encode()),
        filter = LibraryFilter.Albums
    )
}

/**
 * The same playback, further into the current item, so the screenshots show the row's progress
 * line with something on it instead of the empty state every fixture starts at.
 */
internal fun PlaybackUiState.at(positionMs: Long): PlaybackUiState =
    copy(position = MutableStateFlow(positionMs))

/** The Home screen at one point of the player, as both screenshot suites shoot it. */
@Composable
internal fun HomeShot(state: SidetrackUiState, sleepTimer: SleepTimerState) {
    SidetrackHomeScreen(
        state.playback,
        state.chrome,
        sleepTimer = MutableStateFlow(sleepTimer),
        onNowPlaying = {},
        onLibrary = {},
        onSearch = {},
        onSettings = {},
        onPlay = {},
        onOpenQueue = {},
        onAddToQueue = {},
        onSaveTo = null,
        onHistory = {},
        onDismissNotice = {},
        onDismissNowPlaying = {}
    )
}

/** The Library with its albums page, as both screenshot suites shoot it. */
@Composable
internal fun LibraryShot(state: SidetrackUiState) {
    LibraryScreen(
        state.library,
        state.saved,
        state.playback,
        state.chrome,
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

/** The artist page, as the screenshot suites shoot it. */
@Composable
internal fun ArtistShot(state: SidetrackUiState) {
    val artist = MockSpotifyDataSource.artists.first()
    ArtistScreen(
        artist,
        runBlocking { MockSpotifyDataSource.albumsBy(artist).items },
        runBlocking { MockSpotifyDataSource.topTracks(artist).items },
        state.saved,
        state.playback,
        state.chrome,
        onBack = {},
        onPlay = {},
        onPlayPause = {},
        onTrack = {},
        onAddToQueue = {},
        onAlbum = {},
        onEnsureSavedTrack = {},
        onFollow = {},
        onRadio = {},
        onNowPlaying = {},
        onArtwork = {},
        onLoadMoreAlbums = {},
        onLoadMoreTracks = {},
        onAllSongs = {},
        albumHasMore = true,
        trackHasMore = true,
        loadingMore = false,
        onDismissNotice = {},
        onDismissNowPlaying = {}
    )
}

/**
 * Puts the window in keypad (non-touch) mode before anything composes.
 *
 * The keypad stills are taken through Android's touch mode: Sidekit's header only offers the
 * touch-only Options button (the three dots) while the window is in it, so a shot clears the flag
 * first — that is the state a keypad press produces on the device. `View.isInTouchMode()` reads the
 * flag from the attach info, so writing it there is enough for the first frame; nothing has read
 * the old value yet, so no listener dispatch is needed.
 */
internal fun ComponentActivity.leaveTouchMode() {
    val view: View = window.decorView
    val attachInfo = field(View::class.java, "mAttachInfo").get(view)
        ?: error("The activity's decor view is not attached yet")
    // API 35 renamed it from mTouchMode to mInTouchMode; try both so a Robolectric SDK bump does
    // not silently bring the dots back.
    val flag = listOf("mInTouchMode", "mTouchMode")
        .firstNotNullOfOrNull { name ->
            runCatching { field(attachInfo.javaClass, name) }.getOrNull()
        }
        ?: error("No touch-mode flag on ${attachInfo.javaClass.name}")
    flag.setBoolean(attachInfo, false)
    check(!view.isInTouchMode) { "The window is still in touch mode" }
}

private fun field(owner: Class<*>, name: String) = owner.getDeclaredField(name).apply {
    isAccessible =
        true
}
