package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.playback.rowText
import io.github.manuelrtsch.sidetrack.playback.statusDescription
import kotlinx.coroutines.flow.StateFlow

/**
 * The seek bar on its own, so only it recomposes when the playback position ticks. Reading the
 * position inside this small composable keeps the 10x/s position updates away from the rest of
 * the Now Playing layout (artwork, transport, action bar).
 */
@Composable
internal fun NowPlayingSeek(
    playbackPositionMs: StateFlow<Long>,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    buffering: Boolean = false,
    middle: (@Composable () -> Unit)? = null
) {
    // The state object, not its value: the value ticks five times a second and [Seek] reads it in
    // its draw lambda, so collecting it here as a value would recompose this row on every tick.
    Seek(playbackPositionMs.collectAsStateWithLifecycle(), durationMs, onSeek, modifier, buffering, middle)
}

@Composable
fun NowPlayingScreen(
    playback: PlaybackUiState,
    saved: SavedUiState,
    chrome: ChromeUiState,
    playbackPositionMs: StateFlow<Long>,
    sleepTimer: StateFlow<SleepTimerState>,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onSave: () -> Unit,
    onOpenQueue: () -> Unit,
    onRadio: () -> Unit,
    onAlbum: () -> Unit,
    onShow: () -> Unit,
    onArtist: () -> Unit,
    onSleepTimer: () -> Unit,
    onEpisodeNotes: () -> Unit,
    onDismissNotice: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    val current = playback.current
    val savedCurrent = current?.let { it.key.encode() in saved.savedTrackIds } ?: false
    val backdrop = rememberNowPlayingBackdropSetting()
    val backdropped = current is Track && backdrop.enabled
    // The timer's state is not read here any more: the bar no longer has an entry for it, so only the
    // row itself collects the flow and a running countdown stops recomposing the whole screen.
    // Episodes have no saved-track endpoint, so Save is a track-only action.
    val save = remember(current?.id, savedCurrent) {
        (current as? Track)?.let {
            toggleAction(
                key = "save",
                icon = SidekitIcon.BookmarkBorder,
                offLabel = "Save",
                onLabel = "Saved",
                on = savedCurrent,
                onClick = onSave,
                onIcon = SidekitIcon.Bookmark
            )
        }
    }
    val back = remember { sidetrackBack("Back", onBack).first() }
    val actions = sidetrackBar(
        chrome,
        onDismissNotice,
        onOpenNowPlaying = {},
        onDismissNowPlaying = {},
        onUndoQueueReplace = onUndoQueueReplace,
        continueWith = back,
        extra = listOfNotNull(save),
        showNowPlayingNotice = false
    )
    // Two entries, both labelled: the queue names its verb, and the item's own shortcut names what it
    // makes. The sleep timer is not here any more — it is the row above the seek bar, which is where
    // its state already was, so one control says both what it is and whether it is armed.
    val options = if (current == null) {
        emptyList()
    } else {
        sidetrackOptions(
            openQueueOption(onOpenQueue),
            when (current) {
                is Track -> songRadioOption(onRadio)
                is Episode -> episodeNotesOption(onEpisodeNotes)
            }
        )
    }
    Box(Modifier.fillMaxSize()) {
        if (backdropped) {
            // The artwork is the screen: behind the scaffold, so it can run under the chrome,
            // which the canvas paints after the screens. The body has no cover tile of its own.
            ArtworkBackdrop(current, onOpenAlbum = onAlbum, modifier = Modifier.matchParentSize())
            // Full-bleed scrim anchored to the real chrome, not a fraction of the screen: black from
            // the bottom edge to the action bar's top, then a fade to transparent where the transport
            // row starts, since the body's transport is the last thing in the content. Measured here
            // instead of on the whole screen, which keeps the scaffold out of this subcomposition.
            BoxWithConstraints(Modifier.matchParentSize()) {
                val spacing = SidekitTheme.spacing
                val actionBarTop = maxHeight - spacing.pagePadding - spacing.actionBarHeight
                val transportTop = actionBarTop - spacing.pageGap - spacing.itemHeight
                val scrimHeight = maxHeight - transportTop
                val blackAt = ((actionBarTop - transportTop) / scrimHeight).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(scrimHeight)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                blackAt to Color.Black,
                                1f to Color.Black
                            )
                        )
                )
            }
        }
        SidekitScaffold(title = null, actions = actions, options = options) { padding ->
            if (current == null) {
                // The same status block the queue and the library use: vinyl, title and hint, so an
                // empty Now Playing reads like every other empty page instead of a bare line of text.
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    StatusScreen(
                        "Nothing playing",
                        Modifier.fillMaxWidth(),
                        hint = "Pick something from your library"
                    )
                }
            } else {
                when (val item = current) {
                    is Track -> if (backdropped) {
                        BackdroppedNowPlayingBody(
                            playback,
                            item,
                            playbackPositionMs,
                            sleepTimer,
                            padding,
                            onPlayPause = onPlayPause,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onSeek = onSeek,
                            onShuffle = onShuffle,
                            onRepeat = onRepeat,
                            onAlbum = onAlbum,
                            onArtist = onArtist,
                            onSleepTimer = onSleepTimer
                        )
                    } else {
                        SongNowPlayingBody(
                            playback,
                            item,
                            playbackPositionMs,
                            sleepTimer,
                            Modifier.fillMaxSize().padding(padding),
                            onPlayPause = onPlayPause,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onSeek = onSeek,
                            onShuffle = onShuffle,
                            onRepeat = onRepeat,
                            onAlbum = onAlbum,
                            onArtist = onArtist,
                            onSleepTimer = onSleepTimer
                        )
                    }

                    is Episode -> EpisodeNowPlayingBody(
                        playback,
                        item,
                        playbackPositionMs,
                        sleepTimer,
                        Modifier.fillMaxSize().padding(padding),
                        onPlayPause = onPlayPause,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onSeek = onSeek,
                        onSkipBack = onSkipBack,
                        onSkipForward = onSkipForward,
                        onOpenShow = onShow,
                        onOpenEpisodeNotes = onEpisodeNotes,
                        onSleepTimer = onSleepTimer
                    )
                }
            }
        }
    }
}

/**
 * A song on Now Playing: the cover as a tile, then title and artist, then the seek row — which
 * carries the sleep timer between its times — and the song transport. This is the screen's base
 * layout; [NowPlayingBackdrop] is the alternative that spends the cover on the background instead.
 */
@Composable
private fun SongNowPlayingBody(
    playback: PlaybackUiState,
    track: Track,
    playbackPositionMs: StateFlow<Long>,
    sleepTimer: StateFlow<SleepTimerState>,
    modifier: Modifier = Modifier,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onAlbum: () -> Unit,
    onArtist: () -> Unit,
    onSleepTimer: () -> Unit
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val art = minOf(maxWidth, maxHeight)
            Cover(
                track.artRes,
                Modifier.size(art),
                shape = SidekitTheme.shapes.item,
                bordered = true,
                contentDescription = "${track.title} artwork",
                artUrl = track.artUrl,
                onClick = onAlbum,
                onClickLabel = "Open album"
            )
        }
        // The artist line is a destination only when the service gave us an artist page to open.
        val artistAction = onArtist.takeIf { track.artistId.mediaIdOrNull() != null }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SidekitText(
                track.title,
                Modifier.fillMaxWidth(),
                style = SidekitTheme.typography.headline,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
            if (track.creator.isNotBlank()) {
                SidekitText(
                    track.creator,
                    Modifier.fillMaxWidth().clickable(
                        enabled = artistAction != null,
                        onClickLabel = "Open artist",
                        role = Role.Button,
                        onClick = { artistAction?.invoke() }
                    ),
                    style = SidekitTheme.typography.label,
                    color = SidekitTheme.colors.surfaceA6,
                    textAlign = TextAlign.Center
                )
            }
        }
        // Only the seek bar reads the position flow, so its ticks recompose this small composable
        // rather than the screen. The timer rides in the row between the two times, which the seek
        // bar already spends on progress: a control that needs no row of its own.
        NowPlayingSeek(
            playbackPositionMs,
            track.durationMs,
            onSeek,
            buffering = playback.transport == Transport.Buffering,
            middle = { NowPlayingSleepTimer(sleepTimer, onSleepTimer) }
        )
        SongTransportRow(
            playback,
            onPlayPause = onPlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            onShuffle = onShuffle,
            onRepeat = onRepeat
        )
    }
}

/** The five song tiles, shared by the base layout and [BackdroppedNowPlayingBody]. */
@Composable
internal fun SongTransportRow(
    playback: PlaybackUiState,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit
) {
    SidekitItemRow {
        IconTile(
            SidekitIcon.Shuffle,
            if (playback.shuffle) "Shuffle on" else "Shuffle off",
            onShuffle,
            tone = if (playback.shuffle) TileTone.On else TileTone.Neutral,
            weight = 0.85f
        )
        IconTile(SidekitIcon.SkipPrevious, "Previous", onPrevious, weight = 0.85f)
        if (playback.transport == Transport.Starting) {
            StartingTile(onPlayPause, Modifier.weight(1.2f))
        } else {
            IconTile(
                if (playback.isPlaying) SidekitIcon.Pause else SidekitIcon.PlayArrow,
                if (playback.isPlaying) "Pause" else "Play",
                onPlayPause,
                tone = TileTone.Play,
                weight = 1.2f
            )
        }
        IconTile(SidekitIcon.SkipNext, "Next", onNext, weight = 0.85f)
        RepeatTile(playback.repeat, onRepeat)
    }
}

/**
 * The sleep timer's one control on Now Playing: the destination and its state in a 48 dp chip, sitting
 * in the seek row's band between the elapsed time and the duration. It is always there, because a
 * timer that is not armed has no state to show and would otherwise have no way in from the player;
 * the words say what the press opens, and the colour and the words together say whether it is armed.
 * Options has no entry for it, so the screen has one timer, not two.
 */
@Composable
internal fun NowPlayingSleepTimer(sleepTimer: StateFlow<SleepTimerState>, onOpenSleepTimer: () -> Unit) {
    val timer by sleepTimer.collectAsStateWithLifecycle()
    val armed = timer.active
    val tint = if (armed) SidekitTheme.colors.successA1 else SidekitTheme.colors.surfaceA6
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(SidekitTheme.shapes.control)
            .clickable(
                onClickLabel = "Open sleep timer",
                role = Role.Button,
                onClick = onOpenSleepTimer
            )
            // The description spells the state out for someone who cannot see the colour; it sits
            // inside the clickable's node, which merges it with the press and the row's text.
            .semantics { contentDescription = timer.statusDescription() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SidekitIconImage(SidekitIcon.Bedtime, size = 24.dp, tint = tint)
        SidekitText(timer.rowText(), style = SidekitTheme.typography.small, color = tint)
    }
}
