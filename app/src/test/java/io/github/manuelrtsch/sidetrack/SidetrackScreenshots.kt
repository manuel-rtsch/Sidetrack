package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule

/**
 * The shared harness for the two Roborazzi suites: the compose rule, the shooting helper, the
 * one fixture state every shot draws from and the per-screen shot wrappers that only vary in
 * what is playing. The concrete classes differ in which screens they shoot —
 * [SidetrackScreenshotTest] covers browsing and playback, [SidetrackSetupScreenshotTest] the
 * settings, sign-in and keypad onboarding around them.
 */
abstract class SidetrackScreenshots {
    @get:Rule val compose = createComposeRule()

    internal fun shoot(name: String, content: @Composable () -> Unit) {
        compose.setContent { SidekitPreviewFrame { content() } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("screenshots/$name.png")
    }

    internal val state = screenshotState()

    // The Now Playing shots differ only in what is playing and where in it the playhead sits; the
    // rest of the wiring is the same set of no-op callbacks.
    @Composable
    internal fun NowPlayingScreenShot(playback: PlaybackUiState, positionMs: Long) {
        NowPlayingScreen(
            playback,
            state.saved,
            state.chrome,
            playbackPositionMs = MutableStateFlow(positionMs),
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

    // The two queue shots differ only in the playback they are handed (a full tail, then no tail).
    @Composable
    internal fun QueueScreenShot(playback: PlaybackUiState) {
        QueueScreen(
            playback,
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

    @Composable
    internal fun NowPlayingShot() = NowPlayingUnderTest(state)

    /** The demo playlist as its owner sees it, so the page offers its editor. */
    internal fun editablePlaylist(): Collection = runBlocking {
        MockSpotifyDataSource.collection(CollectionType.Playlist, "late_night")
    }!!
        .copy(playlistActions = PlaylistActions.All)
}
