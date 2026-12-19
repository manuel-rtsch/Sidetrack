package io.github.manuelrtsch.sidetrack.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import io.github.manuelrtsch.sidetrack.Chapter
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.StatusScreen
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.chapterAt
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.Cover
import io.github.manuelrtsch.sidetrack.core.IconTile
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.RepeatTile
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.StartingTile
import io.github.manuelrtsch.sidetrack.core.TileTone
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.episodeNotesOption
import io.github.manuelrtsch.sidetrack.core.focusRequesterOrNothing
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.likeGlyph
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.openQueueOption
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saveToButton
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.sidetrackBar
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.core.sleepTimerButton
import io.github.manuelrtsch.sidetrack.core.songRadioOption
import io.github.manuelrtsch.sidetrack.core.toggleAction
import io.github.manuelrtsch.sidetrack.core.transportToggleTone
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.github.manuelrtsch.sidetrack.mediaIdOrNull
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.podcast.EpisodeNowPlayingBody
import io.github.manuelrtsch.sidetrack.ui.CompactCorner
import io.github.manuelrtsch.sidetrack.ui.mediaRowSubtext
import io.github.manuelrtsch.sidetrack.ui.rememberShapeIndication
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
    Seek(
        playbackPositionMs.collectAsStateWithLifecycle(),
        durationMs,
        onSeek,
        modifier,
        buffering,
        middle
    )
}

/**
 * "Chapter X" for the position's chapter, for the seek row's middle slot — the spot where the song
 * layouts carry their album widget. Derived from the position flow so only a chapter crossing
 * recomposes it, not the clock; the caller decides whether the slot exists at all.
 */
@Composable
internal fun ChapterIndicator(
    chapters: List<Chapter>,
    playbackPositionMs: StateFlow<Long>,
    modifier: Modifier = Modifier,
    color: Color = SidekitTheme.colors.surfaceA6
) {
    val resources = LocalContext.current.resources
    val position by playbackPositionMs.collectAsStateWithLifecycle()
    // The number only changes when the position crosses a chapter start, so the derived value keeps
    // the 10x/s clock out of composition.
    val chapterNumber by remember(position, chapters) {
        derivedStateOf {
            chapters.indexOf(chapters.chapterAt(position) ?: return@derivedStateOf 0) + 1
        }
    }
    if (chapterNumber > 0) {
        SidekitText(
            resources.getString(R.string.now_playing_chapter, chapterNumber),
            modifier,
            style = SidekitTheme.typography.small,
            color = color
        )
    }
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
    /** The Membership target list for the playing track, or null when the account cannot edit
     * playlists and Save stays the one-press like. */
    onSaveTo: ((Track) -> Unit)? = null,
    onOpenQueue: () -> Unit,
    onRadio: () -> Unit,
    onAlbum: () -> Unit,
    onShow: () -> Unit,
    onArtist: () -> Unit,
    onSleepTimer: () -> Unit,
    onEpisodeNotes: () -> Unit,
    onDismissNotice: () -> Unit,
    /** False when the session cannot write the account's library, so Save is not offered at all. */
    showSave: Boolean = true,
    onUndoQueueReplace: () -> Unit = {}
) {
    val current = playback.current
    val savedCurrent = current?.let { it.key.encode() in saved.savedTrackIds } ?: false
    val backdrop = rememberNowPlayingBackdropSetting()
    val backdropped = current is Track && backdrop.enabled
    // The timer's state is not read here any more: the bar no longer has an entry for it, so only the
    // row itself collects the flow and a running countdown stops recomposing the whole screen.
    // Episodes have no saved-track endpoint, so Save is a track-only action. Liked Songs is the
    // outlined heart as an action and the filled heart while liked. What the press does is the
    // account's: one that can edit playlists opens the Save-to page, so — like the row's Save-to
    // action — the square takes no direction and stays accent in both states, its description saying
    // whether the track is already in Liked Songs; one that cannot keeps the one-press like, green
    // while liked, the same pair the sleep timer and Shuffle use.
    val resources = LocalContext.current.resources
    val save = remember(current?.id, savedCurrent, onSaveTo != null, showSave) {
        (current as? Track)?.takeIf { showSave }?.let { track ->
            val saveTo = onSaveTo
            if (saveTo != null) {
                saveToButton(savedCurrent, track.title, resources) { saveTo(track) }
            } else {
                toggleAction(
                    key = "save",
                    icon = likeGlyph,
                    onIcon = SidekitIcon.FavoriteFill,
                    offLabel = resources.getString(R.string.a11y_now_playing_like, track.title),
                    onLabel = resources.getString(R.string.a11y_now_playing_liked, track.title),
                    on = savedCurrent,
                    onClick = onSave
                )
            }
        }
    }
    // The timer is a control, not a destination: it belongs in the bar beside Back with Save, where
    // its tint says on or off and its description says how long is left. On the screen it had to be
    // a line of small coloured text, which nobody reads and which fights the two times for width.
    val timer by sleepTimer.collectAsStateWithLifecycle()
    val timerButton =
        remember(timer, resources) { sleepTimerButton(timer, resources, onSleepTimer) }
    val back = remember { sidetrackBack(resources.getString(R.string.action_back), onBack).first() }
    val actions = sidetrackBar(
        chrome,
        onDismissNotice,
        onOpenNowPlaying = {},
        onDismissNowPlaying = {},
        onUndoQueueReplace = onUndoQueueReplace,
        resources = resources,
        continueWith = back,
        extra = listOfNotNull(timerButton, save),
        showNowPlayingNotice = false
    )
    // Two entries, both labelled: the queue names its verb, and the item's own shortcut names what it
    // makes. The sleep timer is not here any more — it is the row above the seek bar, which is where
    // its state already was, so one control says both what it is and whether it is armed.
    val options = if (current == null) {
        emptyList()
    } else {
        sidetrackOptions(
            resources,
            openQueueOption(resources, onOpenQueue),
            when (current) {
                is Track -> songRadioOption(resources, onRadio)
                is Episode -> episodeNotesOption(resources, onEpisodeNotes)
            }
        )
    }
    // Where the keypad lands on entry: the screen exists for this one control, and Back and the
    // action bar are one Down or Up away from it. Every body (song, backdropped song, episode)
    // attaches the same requester to its play/pause slot, so the landing place does not depend on
    // which layout the current item happens to use. requestFocus can fail in the frame between
    // composition and layout, hence the runCatching, as elsewhere.
    val playPauseFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { ignoreFailure { playPauseFocus.requestFocus() } }
    // Where the title and artist actually sit, in root coordinates. The body measures it because
    // its spacers are weights: the backdrop cannot predict the block from the panel's height.
    var textBlock by remember { mutableStateOf<Rect?>(null) }
    Box(Modifier.fillMaxSize()) {
        if (backdropped) {
            // The artwork is the screen: behind the scaffold, so it can run under the chrome,
            // which the canvas paints after the screens. The body has no cover tile of its own.
            ArtworkBackdrop(
                current,
                onOpenAlbum = onAlbum,
                modifier = Modifier.matchParentSize(),
                textBlock = textBlock
            )
        }
        SidekitScaffold(title = null, actions = actions, options = options) { padding ->
            if (current == null) {
                // The same status block the queue and the library use: vinyl, title and hint, so an
                // empty Now Playing reads like every other empty page instead of a bare line of text.
                StatusScreen(
                    resources.getString(R.string.state_nothing_playing),
                    Modifier.fillMaxSize().padding(padding),
                    hint = resources.getString(R.string.now_playing_nothing_hint)
                )
            } else {
                when (val item = current) {
                    is Track -> if (backdropped) {
                        BackdroppedNowPlayingBody(
                            playback,
                            item,
                            playbackPositionMs,
                            padding,
                            playPauseFocus = playPauseFocus,
                            onPlayPause = onPlayPause,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onSeek = onSeek,
                            onShuffle = onShuffle,
                            onRepeat = onRepeat,
                            onAlbum = onAlbum,
                            onArtist = onArtist,
                            onTextBlock = { textBlock = it }
                        )
                    } else {
                        SongNowPlayingBody(
                            playback,
                            item,
                            playbackPositionMs,
                            Modifier.fillMaxSize().padding(padding),
                            playPauseFocus = playPauseFocus,
                            onPlayPause = onPlayPause,
                            onPrevious = onPrevious,
                            onNext = onNext,
                            onSeek = onSeek,
                            onShuffle = onShuffle,
                            onRepeat = onRepeat,
                            onAlbum = onAlbum,
                            onArtist = onArtist
                        )
                    }

                    is Episode -> EpisodeNowPlayingBody(
                        playback,
                        item,
                        playbackPositionMs,
                        Modifier.fillMaxSize().padding(padding),
                        playPauseFocus = playPauseFocus,
                        onPlayPause = onPlayPause,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onSeek = onSeek,
                        onSkipBack = onSkipBack,
                        onSkipForward = onSkipForward,
                        onOpenShow = onShow,
                        onOpenEpisodeNotes = onEpisodeNotes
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
    modifier: Modifier = Modifier,
    playPauseFocus: FocusRequester? = null,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onAlbum: () -> Unit,
    onArtist: () -> Unit
) {
    val resources = LocalContext.current.resources
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val art = minOf(maxWidth, maxHeight)
            Cover(
                track.artRes,
                Modifier.size(art),
                shape = SidekitTheme.shapes.item,
                bordered = true,
                contentDescription = stringResource(R.string.a11y_artwork_of, track.title),
                artUrl = track.artUrl,
                onClick = onAlbum,
                onClickLabel = resources.getString(R.string.a11y_open_album)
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
            val artistLine = mediaRowSubtext(track).text
            if (artistLine.isNotBlank()) {
                // The link wraps the words, not the screen: the Column centres it, and the ring
                // then hugs the line instead of drawing a full-width stadium under the title. The
                // padding sits inside the clickable so the ring keeps its distance from the glyphs.
                SidekitText(
                    artistLine,
                    Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = rememberShapeIndication(RoundedCornerShape(CompactCorner)),
                            enabled = artistAction != null,
                            onClickLabel = resources.getString(R.string.a11y_open_artist),
                            role = Role.Button,
                            onClick = { artistAction?.invoke() }
                        )
                        .padding(horizontal = 12.dp),
                    style = SidekitTheme.typography.label,
                    color = SidekitTheme.colors.surfaceA6
                )
            }
        }
        // Only the seek bar reads the position flow, so its ticks recompose this small composable
        // rather than the screen. Between the two times: the cover is the album, so the only thing
        // this layout puts in the middle slot is the chapter number of a chaptered item.
        NowPlayingSeek(
            playbackPositionMs,
            track.durationMs,
            onSeek,
            buffering = playback.transport == Transport.Buffering,
            middle = track.chapters.takeIf { it.isNotEmpty() }?.let { chapters ->
                { ChapterIndicator(chapters, playbackPositionMs) }
            }
        )
        SongTransportRow(
            playback,
            onPlayPause = onPlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            onShuffle = onShuffle,
            onRepeat = onRepeat,
            playPauseFocus = playPauseFocus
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
    onRepeat: () -> Unit,
    playPauseFocus: FocusRequester? = null
) {
    val resources = LocalContext.current.resources
    SidekitItemRow {
        IconTile(
            SidekitIcon.Shuffle,
            resources.getString(
                if (playback.shuffle) R.string.a11y_shuffle_on else R.string.a11y_shuffle_off
            ),
            onShuffle,
            tone = transportToggleTone(playback.shuffle),
            weight = 0.85f
        )
        IconTile(
            SidekitIcon.SkipPrevious,
            resources.getString(R.string.action_previous),
            onPrevious,
            weight = 0.85f
        )
        if (playback.transport == Transport.Starting) {
            StartingTile(onPlayPause, Modifier.weight(1.2f).focusRequesterOrNothing(playPauseFocus))
        } else {
            IconTile(
                if (playback.isPlaying) SidekitIcon.Pause else SidekitIcon.PlayArrow,
                resources.getString(
                    if (playback.isPlaying) R.string.action_pause else R.string.action_play
                ),
                onPlayPause,
                modifier = Modifier.focusRequesterOrNothing(playPauseFocus),
                tone = TileTone.Play,
                weight = 1.2f
            )
        }
        IconTile(
            SidekitIcon.SkipNext,
            resources.getString(R.string.action_next),
            onNext,
            weight = 0.85f
        )
        RepeatTile(playback.repeat, onRepeat)
    }
}
