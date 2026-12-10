package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.input.KeypadModule
import io.github.manuelrtsch.sidetrack.account.AccountScreen
import io.github.manuelrtsch.sidetrack.account.PasswordSignInDefaults
import io.github.manuelrtsch.sidetrack.account.SignInScreen
import io.github.manuelrtsch.sidetrack.app.LoadingScreen
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.StatusScreen
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.PlaylistUiState
import io.github.manuelrtsch.sidetrack.core.ReadingScreen
import io.github.manuelrtsch.sidetrack.core.SearchUiState
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.EpisodeProgress
import io.github.manuelrtsch.sidetrack.data.KnownServices
import io.github.manuelrtsch.sidetrack.data.NavidromeDemo
import io.github.manuelrtsch.sidetrack.keypad.SidetrackKeyboardScreen
import io.github.manuelrtsch.sidetrack.keypad.SidetrackKeypadGuideScreen
import io.github.manuelrtsch.sidetrack.keypad.SidetrackKeypadModuleScreen
import io.github.manuelrtsch.sidetrack.library.ArtistSongsScreen
import io.github.manuelrtsch.sidetrack.library.HistoryScreen
import io.github.manuelrtsch.sidetrack.library.LibraryPage
import io.github.manuelrtsch.sidetrack.library.SidetrackArtworkScreen
import io.github.manuelrtsch.sidetrack.library.collapsed
import io.github.manuelrtsch.sidetrack.onboarding.SidetrackOnboardingContent
import io.github.manuelrtsch.sidetrack.playback.NowPlayingScreen
import io.github.manuelrtsch.sidetrack.playback.PlaybackScreen
import io.github.manuelrtsch.sidetrack.playback.QueueScreen
import io.github.manuelrtsch.sidetrack.playback.SleepTimerScreen
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.playback.Transport
import io.github.manuelrtsch.sidetrack.playlist.EditPlaylistScreen
import io.github.manuelrtsch.sidetrack.playlist.PlaylistAddResult
import io.github.manuelrtsch.sidetrack.playlist.PlaylistAddSongsScreen
import io.github.manuelrtsch.sidetrack.playlist.SaveToScreen
import io.github.manuelrtsch.sidetrack.podcast.ShowScreen
import io.github.manuelrtsch.sidetrack.search.SearchResultsScreen
import io.github.manuelrtsch.sidetrack.search.SearchScreen
import io.github.manuelrtsch.sidetrack.settings.AudioQualityScreen
import io.github.manuelrtsch.sidetrack.settings.ChangelogEntryScreen
import io.github.manuelrtsch.sidetrack.settings.ChangelogScreen
import io.github.manuelrtsch.sidetrack.settings.LicenceTextScreen
import io.github.manuelrtsch.sidetrack.settings.LicencesScreen
import io.github.manuelrtsch.sidetrack.settings.ServicePickerScreen
import io.github.manuelrtsch.sidetrack.settings.SettingsScreen
import io.github.manuelrtsch.sidetrack.settings.SidetrackLocalSettings
import io.github.manuelrtsch.sidetrack.settings.changelogEntries
import io.github.manuelrtsch.sidetrack.settings.licences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SidetrackScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun shoot(name: String, content: @Composable () -> Unit) {
        compose.setContent { SidekitPreviewFrame { content() } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("screenshots/$name.png")
    }

    private val state = screenshotState()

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
        HomeShot(state.copy(transport = Transport.Paused), SleepTimerState.Countdown(30, 1_800_000L, 23))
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

    /** The Library's order mode: the bar becomes Cancel / Done and the list is the draft. */
    @Test
    fun libraryReorder() {
        val chrome = ChromeState()
        compose.setContent { SidekitPreviewFrame(chrome = chrome) { LibraryShot(state) } }
        compose.waitForIdle()
        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()
        compose.onNodeWithText("Order").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("screenshots/sidetrack_library_reorder.png")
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
            runBlocking { MockSpotifyDataSource.collection(CollectionType.Album, "night_signals") }!!,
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
        val show = runBlocking { MockSpotifyDataSource.collection(CollectionType.Show, "long_way_home") }!!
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
        NowPlayingScreen(
            state.copy(current = episode, transport = Transport.Playing).playback,
            state.copy(current = episode, transport = Transport.Playing).saved,
            state.copy(current = episode, transport = Transport.Playing).chrome,
            playbackPositionMs = MutableStateFlow(68_000L),
            sleepTimer = MutableStateFlow(SleepTimerState.Off),
            onBack = {},
            onPlayPause = {},
            onPrevious = {},
            onNext = {},
            onSeek = {},
            onSkipBack = {},
            onSkipForward = {},
            onShuffle = {},
            onRepeat = {},
            onSave = {},
            onOpenQueue = {},
            onRadio = {},
            onAlbum = {},
            onShow = {},
            onArtist = {},
            onSleepTimer = {},
            onEpisodeNotes = {},
            onDismissNotice = {}
        )
    }

    @Test fun notes() = shoot("sidetrack_notes") {
        ReadingScreen(
            title = "The Last Bus",
            body = "The last bus leaves before the town wakes up. This is what it sounds like from the back seat: " +
                "the driver counting change, the heater clicking on, and a town that has not decided whether " +
                "it is still yesterday. Recorded over three nights, with the permission of everyone aboard.",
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
        val album = runBlocking { MockSpotifyDataSource.collection(CollectionType.Album, "night_signals") }!!
        SidetrackArtworkScreen(
            artRes = album.artRes,
            artUrl = null,
            label = "${album.title} artwork",
            onBack = {}
        )
    }

    @Composable
    private fun NowPlayingShot() = NowPlayingUnderTest(state)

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
        QueueScreen(
            // A queue that has been playing for a while, so the current row's line is visible.
            state.playback.at(80_000L),
            state.chrome,
            onBack = {},
            onNowPlaying = {},
            onSleepTimer = {},
            onJump = {},
            onMoveUpcoming = { _, _ -> },
            onCommitReorder = {},
            onRemove = { -1 },
            onClearUpcoming = { emptyList() },
            onRestoreUpcoming = {},
            onRestoreRemoved = { _, _ -> },
            onShuffle = {},
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    @Test fun queueEmptyTail() = shoot("sidetrack_queue_empty_tail") {
        QueueScreen(
            // The current row is playing and nothing is up next, so the status block has the page
            // below it to centre in instead of a list item's unbounded height.
            state.playback.at(80_000L).copy(upcoming = emptyList()),
            state.chrome,
            onBack = {},
            onNowPlaying = {},
            onSleepTimer = {},
            onJump = {},
            onMoveUpcoming = { _, _ -> },
            onCommitReorder = {},
            onRemove = { -1 },
            onClearUpcoming = { emptyList() },
            onRestoreUpcoming = {},
            onRestoreRemoved = { _, _ -> },
            onShuffle = {},
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    @Test fun settings() = shoot("sidetrack_settings") {
        SettingsScreen(
            state.account,
            state.chrome,
            serviceName = "Spotify",
            onBack = {},
            onPlayback = {},
            onClearCache = {},
            onAccount = {},
            onDismissNotice = {},
            onAppearance = {},
            onAbout = {}
        )
    }

    @Test fun audioQuality() = shoot("sidetrack_audio_quality") {
        AudioQualityScreen(
            state.account,
            state.chrome,
            onBack = {},
            onSelect = {},
            onDismissNotice = {}
        )
    }

    @Test fun account() = shoot("sidetrack_account") {
        AccountScreen(
            state.account.copy(signedIn = true),
            state.chrome,
            serviceName = "Spotify",
            onBack = {},
            onSignOut = {},
            onDismissNotice = {}
        )
    }

    @Test fun playback() = shoot("sidetrack_playback") {
        PlaybackScreen(
            state.account,
            state.chrome,
            onBack = {},
            onAudioQuality = {},
            onAutoplay = {},
            onNormalization = {},
            onGapless = {},
            onDismissNotice = {}
        )
    }

    @Test fun loading() = shoot("sidetrack_loading") {
        LoadingScreen(title = "Loading artist")
    }

    @Test fun statusEmpty() = shoot("sidetrack_status_empty") {
        StatusScreen("Nothing here", hint = "A hint line")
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
        NowPlayingScreen(
            state.playback.copy(current = null),
            state.saved,
            state.chrome,
            playbackPositionMs = MutableStateFlow(0L),
            sleepTimer = MutableStateFlow(SleepTimerState.Off),
            onBack = {},
            onPlayPause = {},
            onPrevious = {},
            onNext = {},
            onSeek = {},
            onSkipBack = {},
            onSkipForward = {},
            onShuffle = {},
            onRepeat = {},
            onSave = {},
            onOpenQueue = {},
            onRadio = {},
            onAlbum = {},
            onShow = {},
            onArtist = {},
            onSleepTimer = {},
            onEpisodeNotes = {},
            onDismissNotice = {}
        )
    }

    @Test fun onboarding() = shoot("sidetrack_welcome") {
        SidetrackOnboardingContent(
            module = KeypadModule.T9,
            showKeypadBack = true,
            keypadBackEnabled = false,
            onOpenKeyboard = {},
            onAbout = {},
            onDone = {},
            onStepForward = {},
            onSkip = {}
        )
    }

    @Test fun keypadModule() = shoot("sidetrack_keypad_module") {
        SidetrackKeypadModuleScreen(
            module = KeypadModule.T9,
            onBack = {},
            onSelect = {}
        )
    }

    @Test fun keypadGuide() = shoot("sidetrack_keypad_guide") {
        SidetrackOnboardingContent(
            module = KeypadModule.T9,
            step = 1,
            onAbout = {},
            onDone = {},
            onStepBack = {},
            onStepForward = {}
        )
    }

    @Test fun makeItYours() = shoot("sidetrack_make_it_yours") {
        SidetrackOnboardingContent(
            module = KeypadModule.T9,
            step = 2,
            canSetQuality = true,
            onAppearance = {},
            onAbout = {},
            onDone = {},
            onStepBack = {},
            onSkip = {}
        )
    }

    @Test fun keyboard() = shoot("sidetrack_keyboard") {
        SidetrackKeyboardScreen(onBack = {}, onOpenGuide = {})
    }

    @Test fun keypadGuidePage() = shoot("sidetrack_keypad_guide_page") {
        SidetrackKeypadGuideScreen(onBack = {})
    }

    @Test fun signIn() = shoot("sidetrack_sign_in") {
        SignInScreen(
            SidetrackUiState(signedIn = false).chrome,
            onBack = {},
            onSignIn = {},
            onDismissNotice = {}
        )
    }

    @Test fun servicePicker() = shoot("sidetrack_service_picker") {
        ServicePickerScreen(
            services = KnownServices,
            onSelect = { true },
            onAbout = {}
        )
    }

    @Test fun signInPending() = shoot("sidetrack_sign_in_pending") {
        SignInScreen(
            SidetrackUiState(signedIn = false).chrome,
            onBack = {},
            onSignIn = {},
            onDismissNotice = {},
            serviceName = "Spotify",
            pending = true
        )
    }

    @Test fun navidromeSignIn() = shoot("sidetrack_sign_in_navidrome") {
        SignInScreen(
            SidetrackUiState(signedIn = false).chrome,
            onBack = {},
            onSignIn = {},
            onDismissNotice = {},
            serviceName = "Navidrome",
            passwordAuth = true,
            defaults = PasswordSignInDefaults(
                NavidromeDemo.SERVER_URL,
                NavidromeDemo.USERNAME,
                NavidromeDemo.PASSWORD
            )
        )
    }

/** The demo playlist as its owner sees it, so the page offers its editor. */
    internal fun editablePlaylist(): Collection = runBlocking { MockSpotifyDataSource.collection(CollectionType.Playlist, "late_night") }!!
        .copy(playlistActions = PlaylistActions.All)
}
