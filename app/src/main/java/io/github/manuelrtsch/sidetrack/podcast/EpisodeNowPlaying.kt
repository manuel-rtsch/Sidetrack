package io.github.manuelrtsch.sidetrack.podcast

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.action.LocalHeaderOptionsInset
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.Cover
import io.github.manuelrtsch.sidetrack.core.IconTile
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SkipTile
import io.github.manuelrtsch.sidetrack.core.StartingTile
import io.github.manuelrtsch.sidetrack.core.TileTone
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.focusRequesterOrNothing
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.NowPlayingScreen
import io.github.manuelrtsch.sidetrack.playback.NowPlayingSeek
import io.github.manuelrtsch.sidetrack.playback.PODCAST_SKIP_MS
import io.github.manuelrtsch.sidetrack.playback.Transport
import io.github.manuelrtsch.sidetrack.playback.isPlaying
import io.github.manuelrtsch.sidetrack.ui.mediaRowSubtext
import kotlinx.coroutines.flow.StateFlow

/*
 * The podcast Now Playing layout: the show's cover beside the episode's name, then the notes, the
 * sleep-timer record, the seek bar and the [PODCAST_SKIP_MS] transport.
 *
 * A separate file for the same reason [NowPlayingBackdrop] is: an adaptation of the screen, not
 * the screen; the shared chrome and widgets stay in [NowPlayingScreen].
 */

/**
 * The show's cover in the episode header: enough to recognise the show at a glance, small enough
 * that the episode's name and notes are what the panel is about.
 */
private val EpisodeCoverSize = 100.dp

/**
 * An episode on Now Playing. A podcast is read as much as it is heard, so the show's cover sits
 * beside the episode's name instead of taking the top square for itself: the notes are the one
 * thing this screen has more of than a song.
 */
@Composable
internal fun EpisodeNowPlayingBody(
    playback: PlaybackUiState,
    episode: Episode,
    playbackPositionMs: StateFlow<Long>,
    modifier: Modifier = Modifier,
    playPauseFocus: FocusRequester? = null,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onOpenShow: () -> Unit,
    onOpenEpisodeNotes: () -> Unit
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        EpisodeHeader(episode, onOpenShow = onOpenShow)
        val notes = remember(episode.description) { plainPodcastText(episode.description) }
        if (notes.isNotBlank()) {
            EpisodeNotes(notes, onOpenEpisodeNotes = onOpenEpisodeNotes)
        }
        Spacer(Modifier.weight(1f))
        // Only the seek bar subscribes to the playback position flow, so the 10x/s position ticks
        // recompose just this small composable, not the whole screen. The timer sits in the band
        // between the two times, where it costs the episode header no height.
        NowPlayingSeek(
            playbackPositionMs,
            episode.durationMs,
            onSeek,
            buffering = playback.transport == Transport.Buffering
        )
        EpisodeTransportRow(
            transport = playback.transport,
            onPlayPause = onPlayPause,
            onPrevious = onPrevious,
            onNext = onNext,
            onSkipBack = onSkipBack,
            onSkipForward = onSkipForward,
            playPauseFocus = playPauseFocus
        )
    }
}

/**
 * The show's cover beside the episode's identity, read as one card; both open the show. The show
 * name sits one step below the title, in the notes' own size, so the card fits beside the cover:
 * the title keeps `body` (36) for two lines, the show drops to `caption` (28), which keeps a long
 * name on one line in the ~264 dp left by the cover and the header's Options corner.
 */
@Composable
private fun EpisodeHeader(episode: Episode, onOpenShow: () -> Unit) {
    val resources = LocalContext.current.resources
    Row(
        // The card sits under the shared header, sharing its row with the touch Options button.
        // Now Playing publishes no title, so the button's space is not reserved for it: Sidekit
        // publishes the inset and the card takes it here. Zero on the keypad, which has no button.
        Modifier.fillMaxWidth().padding(end = LocalHeaderOptionsInset.current),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(
            episode.artRes,
            Modifier.size(EpisodeCoverSize),
            shape = SidekitTheme.shapes.item,
            bordered = true,
            contentDescription = stringResource(R.string.a11y_artwork_of, episode.title),
            artUrl = episode.artUrl,
            onClick = onOpenShow,
            onClickLabel = resources.getString(R.string.a11y_open_show),
            requestSquare = EpisodeCoverSize
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SidekitText(
                episode.title,
                Modifier.fillMaxWidth(),
                style = SidekitTheme.typography.body,
                maxLines = 2
            )
            val showLine = mediaRowSubtext(episode).text
            if (showLine.isNotBlank()) {
                SidekitText(
                    showLine,
                    Modifier.fillMaxWidth().clickable(
                        onClickLabel = resources.getString(R.string.a11y_open_show),
                        role = Role.Button,
                        onClick = onOpenShow
                    ),
                    style = SidekitTheme.typography.caption,
                    color = SidekitTheme.colors.surfaceA6,
                    maxLines = 2
                )
            }
        }
    }
}

/**
 * The first lines of the episode notes, left-aligned so the block reads as a paragraph instead of
 * a centred caption, and four lines deep because that is the height the cover gave back. A tap
 * opens the full notes.
 */
@Composable
private fun EpisodeNotes(notes: String, onOpenEpisodeNotes: () -> Unit) {
    SidekitText(
        notes,
        Modifier
            .fillMaxWidth()
            // A little air under the card: the show name and the notes share a size, so the gap is
            // what keeps them from reading as one paragraph.
            .padding(top = 4.dp)
            .clickable(
                onClickLabel = LocalContext.current.resources.getString(
                    R.string.a11y_podcast_read_episode_notes
                ),
                role = Role.Button,
                onClick = onOpenEpisodeNotes
            ),
        style = SidekitTheme.typography.caption,
        color = SidekitTheme.colors.surfaceA6,
        maxLines = 4
    )
}

/**
 * Podcasts do not repeat or shuffle. The two outer tiles are the podcast controls a song player
 * does not need: rewind and fast-forward by [PODCAST_SKIP_MS].
 */
@Composable
private fun EpisodeTransportRow(
    transport: Transport,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    playPauseFocus: FocusRequester? = null
) {
    val resources = LocalContext.current.resources
    val skipSeconds = PODCAST_SKIP_MS / 1_000L
    SidekitItemRow {
        SkipTile(
            "−$skipSeconds",
            resources.getString(R.string.a11y_episode_skip_back, skipSeconds),
            onSkipBack
        )
        IconTile(
            SidekitIcon.SkipPrevious,
            resources.getString(R.string.a11y_episode_previous),
            onPrevious,
            weight = 0.85f
        )
        if (transport == Transport.Starting) {
            StartingTile(onPlayPause, Modifier.weight(1.2f).focusRequesterOrNothing(playPauseFocus))
        } else {
            IconTile(
                if (transport.isPlaying) SidekitIcon.Pause else SidekitIcon.PlayArrow,
                resources.getString(
                    if (transport.isPlaying) R.string.action_pause else R.string.action_play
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
        SkipTile(
            "+$skipSeconds",
            resources.getString(R.string.a11y_episode_skip_forward, skipSeconds),
            onSkipForward
        )
    }
}
