package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ArtworkTile
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.ContextPlayTile
import io.github.manuelrtsch.sidetrack.core.DismissOnScroll
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.TrackRows
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberTrackRows
import io.github.manuelrtsch.sidetrack.core.rowActionBarActions
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.sidetrackBar
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions

/**
 * The chrome shared by an artist page and its "All songs" page: the contextual row actions sit on
 * the [rememberTrackRows] bar, and the top bar is the standard sidetrack one with Back on the left
 * and the artist's radio beside it when the service can offer one.
 * Returns the row state the caller feeds to the list, and the actions for the scaffold.
 */
@Composable
internal fun artistPageChrome(
    saved: SavedUiState,
    onBack: () -> Unit,
    onEnsureSavedTrack: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onSaveTo: ((Track) -> Unit)?,
    chrome: ChromeUiState,
    onDismissNotice: () -> Unit,
    onNowPlaying: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit,
    /** Both artist pages offer the same radio; null when the service has none. */
    radio: SideAction? = null
): Pair<TrackRows, List<SideAction>> {
    val rows = rememberTrackRows(
        saved,
        onEnsureSavedTrack,
        onAddToQueue,
        onSaveTo = onSaveTo
    )
    val resources = LocalContext.current.resources
    val back = remember { sidetrackBack(resources.getString(R.string.action_back), onBack).first() }
    val actions = rowActionBarActions(
        rows.bar,
        sidetrackBar(
            chrome,
            onDismissNotice,
            onNowPlaying,
            onDismissNowPlaying,
            back,
            extra = listOfNotNull(radio),
            onUndoQueueReplace = onUndoQueueReplace,
            resources = LocalContext.current.resources
        ),
        resources = LocalContext.current.resources
    )
    return rows to actions
}

/**
 * The scaffold the two artist pages share. Keeping the chrome call and the scaffold here means
 * their argument lists cannot drift, and the content receives the row state the list needs.
 */
@Composable
internal fun ArtistPageScaffold(
    artist: Artist,
    saved: SavedUiState,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onEnsureSavedTrack: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onSaveTo: ((Track) -> Unit)?,
    onDismissNotice: () -> Unit,
    onNowPlaying: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit,
    radio: SideAction?,
    content: @Composable (TrackRows, LazyListState, PaddingValues) -> Unit
) {
    val (rows, actions) = artistPageChrome(
        saved = saved,
        onBack = onBack,
        onEnsureSavedTrack = onEnsureSavedTrack,
        onAddToQueue = onAddToQueue,
        onSaveTo = onSaveTo,
        chrome = chrome,
        onDismissNotice = onDismissNotice,
        onNowPlaying = onNowPlaying,
        onDismissNowPlaying = onDismissNowPlaying,
        onUndoQueueReplace = onUndoQueueReplace,
        radio = radio
    )
    SidekitScaffold(
        title = artist.name,
        modifier = Modifier.dismissRowActionsOnVerticalKey(rows.bar),
        actions = actions,
        options = sidetrackOptions(LocalContext.current.resources, onNowPlaying = onNowPlaying)
    ) { padding ->
        val listState = rememberLazyListState()
        rows.bar.DismissOnScroll(listState)
        content(rows, listState, padding)
    }
}

/** The two media tiles at the top of an artist's page: the play-context tile and the artwork. */
@Composable
internal fun ArtistTiles(
    artist: Artist,
    playback: PlaybackUiState,
    onPlay: () -> Unit,
    onPlayPause: () -> Unit,
    onArtwork: () -> Unit,
    listState: LazyListState,
    rowIndex: Int,
    /** The list item's own modifiers, so the tiles can hold the list's cursor. */
    modifier: Modifier = Modifier,
    /** Extra tiles after the two base ones; an artist page adds its Follow tile here. */
    follow: (@Composable RowScope.() -> Unit)? = null
) {
    SidekitItemRow(Modifier.listFade(listState, rowIndex).then(modifier)) {
        ContextPlayTile(
            artist.key,
            playback.origin,
            playback.transport,
            onPlay,
            onPlayPause,
            Modifier.weight(1f)
        )
        ArtworkTile(
            artist.artRes,
            stringResource(R.string.a11y_artwork_of, artist.name),
            Modifier.weight(1f),
            artist.artUrl,
            onClick = onArtwork
        )
        if (follow != null) follow()
    }
}
