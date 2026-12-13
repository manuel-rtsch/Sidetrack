package io.github.manuelrtsch.sidetrack

import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.input.KeypadModule
import io.github.manuelrtsch.sidetrack.data.EpisodeProgress
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * Browsing and playback screens: home, collections, search and the playing states. The settings,
 * sign-in and keypad screens live in [SidetrackSetupScreenshotTest].
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SidetrackScreenshotTest : SidetrackScreenshots() {
    @Test fun home() = shoot("sidetrack_home") {
        HomeShot(state, SleepTimerState.Off)
    }

    @Test fun homeWithSleepTimer() = shoot("sidetrack_home_sleep_timer") {
        HomeShot(state, SleepTimerState.Countdown(30, 1_800_000L, 23))
    }

    @Test fun homePaused() = shoot("sidetrack_home_paused") {
        HomeShot(state.copy(transport = Transport.Paused), SleepTimerState.Off)
    }

    @Test fun homePausedWithSleepTimer() = shoot("sidetrack_home_paused_timer") {
        HomeShot(
            state.copy(transport = Transport.Paused),
            SleepTimerState.Countdown(30, 1_800_000L, 23)
        )
    }

    @Test fun homeEmpty() = shoot("sidetrack_home_empty") {
        HomeShot(state.copy(recent = emptyList()), SleepTimerState.Off)
    }

    @Test fun homeSleepTimerFinished() = shoot("sidetrack_home_sleep_timer_finished") {
        HomeShot(state.copy(transport = Transport.Paused), SleepTimerState.Finished)
    }

    @Test fun nowPlayingNotice() = shoot("sidetrack_now_playing_notice") {
        HomeShot(state.copy(nowPlayingNotice = state.current), SleepTimerState.Off)
    }

    @Test fun history() = shoot("sidetrack_history") {
        val episode = MockSpotifyDataSource.shows.first().episodes.first()
        HistoryScreen(
            state.copy(recent = listOf(episode) + state.recent).playback,
            state.copy(recent = listOf(episode) + state.recent).chrome,
            onBack = {},
            onPlay = {},
            onAddToQueue = {},
            onRemove = { null },
            onNowPlaying = {},
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    @Test fun library() = shoot("sidetrack_library") {
        LibraryShot(state)
    }

    @Test fun saveTo() = shoot("sidetrack_save_to") {
        SaveToScreen(
            MockSpotifyDataSource.albums.first().tracks.first(),
            PlaylistUiState(choices = MockSpotifyDataSource.playlists.take(4), loaded = true),
            saved = false,
            state.chrome,
            onBack = {},
            onLoadMore = {},
            onRetry = {},
            onLike = {},
            onAdd = { PlaylistAddResult.Failed },
            onRemove = { _, _ -> false },
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    @Test fun album() = shoot("sidetrack_album") {
        CollectionShot(
            runBlocking {
                MockSpotifyDataSource.collection(CollectionType.Album, "night_signals")
            }!!,
            state
        )
    }

    @Test fun playlist() = shoot("sidetrack_playlist") {
        // A playlist the account owns: its third tile is Edit rather than Save, because the editor
        // now owns the name, the rows and the deletion.
        CollectionShot(editablePlaylist(), state, onEdit = {})
    }

    @Test fun playlistEdit() = shoot("sidetrack_playlist_edit") {
        EditPlaylistScreen(
            editablePlaylist(),
            state.chrome,
            onBack = {},
            onSave = { true },
            onAddSongs = {},
            onDelete = { true },
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    @Test fun playlistAdd() = shoot("sidetrack_playlist_add") {
        PlaylistAddSongsScreen(
            editablePlaylist().copy(items = emptyList(), totalItems = 0),
            state.recent.filterIsInstance<Track>(),
            state.chrome,
            onBack = {},
            onAdd = { PlaylistAddResult.Added(0) },
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    @Test fun show() = shoot("sidetrack_show") {
        val show = runBlocking {
            MockSpotifyDataSource.collection(CollectionType.Show, "long_way_home")
        }!!
        // The latest episode is the one playing, so the shot carries the live progress line and the
        // position counters the collapsed rows now show.
        val playing = state.playback.copy(
            current = show.items.first(),
            transport = Transport.Playing,
            origin = show.key
        )
        ShowScreen(
            show,
            state.saved,
            playing,
            state.chrome,
            episodeProgress = mapOf(
                "lw5" to EpisodeProgress("lw5", 1_200_000L, 2_529_000L, 0L, completed = false)
            ),
            onBack = {},
            onPlay = {},
            onPlayPause = {},
            onItem = {},
            onSave = {},
            onAddLatestToQueue = {},
            onAddItemToQueue = {},
            onNowPlaying = {},
            onArtwork = {},
            onLoadMore = {},
            loadingMore = false,
            onShowNotes = {},
            onEpisodeNotes = {},
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    @Test fun nowPlayingEpisode() = shoot("sidetrack_now_playing_episode") {
        val episode = MockSpotifyDataSource.shows.first().episodes.last()
        NowPlayingScreenShot(
            state.copy(current = episode, transport = Transport.Playing).playback,
            68_000L
        )
    }

    @Test fun notes() = shoot("sidetrack_notes") {
        ReadingScreen(
            title = "The Last Bus",
            body =
                "The last bus leaves before the town wakes up. This is what it sounds like from " +
                    "the back seat: the driver counting change, the heater clicking on, and a " +
                    "town that has not decided whether it is still yesterday. Recorded over " +
                    "three nights, with the permission of everyone aboard.",
            label = "Episode notes",
            missingHint = "These notes are no longer available. Open the show again to read them.",
            onBack = {}
        )
    }

    @Test fun changelog() = shoot("sidetrack_changelog") {
        ChangelogScreen(
            entries = changelogEntries(RuntimeEnvironment.getApplication()),
            onBack = {},
            onOpen = {}
        )
    }

    @Test fun licences() = shoot("sidetrack_licences") {
        LicencesScreen(onBack = {}, onOpen = {})
    }

    @Test fun licenceText() = shoot("sidetrack_licence_text") {
        LicenceTextScreen(software = "Sidetrack", onBack = {})
    }

    @Test fun changelogEntry() = shoot("sidetrack_changelog_entry") {
        ChangelogEntryScreen(
            entry = changelogEntries(RuntimeEnvironment.getApplication()).first(),
            onBack = {}
        )
    }

    @Test fun artist() = shoot("sidetrack_artist") { ArtistShot(state) }

    @Test fun artistSongs() = shoot("sidetrack_artist_songs") {
        val artist = MockSpotifyDataSource.artists.first()
        ArtistSongsScreen(
            artist,
            runBlocking { MockSpotifyDataSource.topTracks(artist).items },
            state.saved,
            state.playback,
            state.chrome,
            hasMore = true,
            loadingMore = false,
            moreFailed = false,
            onBack = {},
            onPlay = {},
            onPlayPause = {},
            onTrack = {},
            onAddToQueue = {},
            onEnsureSavedTrack = {},
            onLoadMore = {},
            onNowPlaying = {},
            onArtwork = {},
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    @Test fun searchLanding() = shoot("sidetrack_search_landing") {
        SearchScreen(
            SearchUiState(
                query = "night",
                searchHistory = listOf("night", "aurora", "midnight radio")
            ),
            state.chrome,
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

    @Test fun search() = shoot("sidetrack_search") {
        SearchResultsScreen(
            state.copy(query = "night").search,
            state.copy(query = "night").saved,
            state.copy(query = "night").chrome,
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

    @Test fun artwork() = shoot("sidetrack_artwork") {
        val album = runBlocking {
            MockSpotifyDataSource.collection(CollectionType.Album, "night_signals")
        }!!
        SidetrackArtworkScreen(
            artRes = album.artRes,
            artUrl = null,
            label = "${album.title} artwork",
            onBack = {}
        )
    }

    @Test fun nowPlaying() = shoot("sidetrack_now_playing") { NowPlayingShot() }

    // An armed timer has no baseline of its own: NowPlayingControlsTest pins the control's
    // description and its green tint, so a shot showing the same square armed adds nothing. The
    // Home shots keep the timer because the tile's overline icon changes branch there.

    @Test
    fun nowPlayingBackdrop() {
        val settings = SidetrackLocalSettings(RuntimeEnvironment.getApplication())
        settings.nowPlayingBackdrop = true
        try {
            shoot("sidetrack_now_playing_backdrop") { NowPlayingShot() }
        } finally {
            settings.nowPlayingBackdrop = false
        }
    }

    @Test fun sleepTimer() = shoot("sidetrack_sleep_timer") {
        SleepTimerScreen(
            sleepTimer = MutableStateFlow(SleepTimerState.Countdown(30, 1_800_000L, 23)),
            onBack = {},
            onOff = {},
            onDuration = {},
            onEndOfTrack = {}
        )
    }

    @Test fun queue() = shoot("sidetrack_queue") {
        // A queue that has been playing for a while, so the current row's line is visible.
        QueueScreenShot(state.playback.at(80_000L))
    }

    @Test fun queueEmptyTail() = shoot("sidetrack_queue_empty_tail") {
        // The current row is playing and nothing is up next, so the status block has the page
        // below it to centre in instead of a list item's unbounded height.
        QueueScreenShot(state.playback.at(80_000L).copy(upcoming = emptyList()))
    }

    @Test fun libraryEmpty() = shoot("sidetrack_library_empty") {
        LibraryShot(
            state.copy(
                filter = LibraryFilter.Albums,
                libraryPages = mapOf(LibraryFilter.Albums to LibraryPage(emptyList())),
                librarySections = mapOf(LibraryFilter.Albums to emptyList())
            )
        )
    }

    @Test fun nowPlayingEmpty() = shoot("sidetrack_now_playing_empty") {
        NowPlayingScreenShot(state.playback.copy(current = null), 0L)
    }
}
