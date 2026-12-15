package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.playback.NowPlayingScreen
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The Now Playing screen with every callback stubbed. It exists so the screenshot suite and the
 * backdrop toggle test drive the same call instead of drifting apart.
 */
@Composable
internal fun NowPlayingUnderTest(
    state: SidetrackUiState,
    timer: SleepTimerState = SleepTimerState.Off,
    onAlbum: () -> Unit = {},
    onSleepTimer: () -> Unit = {},
    onSave: () -> Unit = {},
    onSaveTo: ((Track) -> Unit)? = null,
    showSave: Boolean = true
) {
    val position = remember { MutableStateFlow(68_000L) }
    val sleepTimer = remember(timer) { MutableStateFlow(timer) }
    NowPlayingScreen(
        state.playback,
        state.saved,
        state.chrome,
        playbackPositionMs = position,
        sleepTimer = sleepTimer,
        onBack = {},
        onPlayPause = {},
        onPrevious = {},
        onNext = {},
        onSeek = {},
        onSkipBack = {},
        onSkipForward = {},
        onShuffle = {},
        onRepeat = {},
        onSave = onSave,
        onSaveTo = onSaveTo,
        showSave = showSave,
        onOpenQueue = {},
        onRadio = {},
        onAlbum = onAlbum,
        onShow = {},
        onArtist = {},
        onSleepTimer = onSleepTimer,
        onEpisodeNotes = {},
        onDismissNotice = {}
    )
}
