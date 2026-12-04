package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.listFade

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
    /** Extra tiles after the two base ones; an artist page adds its Follow tile here. */
    follow: (@Composable RowScope.() -> Unit)? = null
) {
    SidekitItemRow(Modifier.listFade(listState, rowIndex)) {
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
            "${artist.name} artwork",
            Modifier.weight(1f),
            artist.artUrl,
            onClick = onArtwork
        )
        if (follow != null) follow()
    }
}
