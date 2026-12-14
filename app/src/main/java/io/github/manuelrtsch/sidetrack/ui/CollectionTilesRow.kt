package io.github.manuelrtsch.sidetrack.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.core.ArtworkTile
import io.github.manuelrtsch.sidetrack.core.ContextPlayTile
import io.github.manuelrtsch.sidetrack.core.IconTile
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.TileTone
import io.github.manuelrtsch.sidetrack.core.savedCollectionGlyph

/**
 * The header row every collection page opens with: the page's play control, its cover, and the one
 * square that either saves the page or opens its editor.
 *
 * Shared by the library's collection page and the podcast show page so the two cannot drift: they
 * are the same page shape, and the show page differs only in the words its play control speaks.
 * The caller owns the row's place in the list, so it passes the modifier the list cursor built.
 */
@Composable
fun RowScope.CollectionTilesRow(
    collection: Collection,
    playback: PlaybackUiState,
    modifier: Modifier,
    playFocus: FocusRequester,
    onPlay: () -> Unit,
    onPlayPause: () -> Unit,
    onArtwork: () -> Unit,
    savedCollection: Boolean,
    onSave: () -> Unit,
    /** Non-null when the page can change something: the square becomes Edit instead of Save. */
    onEdit: (() -> Unit)? = null,
    showSave: Boolean = true,
    playLabel: String? = null,
    pauseLabel: String? = null
) {
    val resources = LocalContext.current.resources
    // The page that has its own words for the control names them; the rest take the shared ones.
    val play = playLabel ?: stringResource(R.string.action_play)
    val pause = pauseLabel ?: stringResource(R.string.action_pause)
    ContextPlayTile(
        collection.key,
        playback.origin,
        playback.transport,
        onPlay,
        onPlayPause,
        Modifier.weight(1f).focusRequester(playFocus),
        playLabel = play,
        pauseLabel = pause
    )
    ArtworkTile(
        collection.artRes,
        stringResource(R.string.a11y_artwork_of, collection.title),
        Modifier.weight(1f),
        collection.artUrl,
        onClick = onArtwork
    )
    when {
        // The editor owns the name, the rows and the deletion, so the page offers the way in
        // rather than a membership toggle it no longer needs: the playlist is in the library as an
        // object the account owns.
        onEdit != null -> IconTile(
            SidekitIcon.Edit,
            resources.getString(R.string.a11y_edit),
            onEdit
        )

        showSave -> IconTile(
            savedCollectionGlyph(savedCollection),
            if (savedCollection) {
                resources.getString(R.string.a11y_saved)
            } else {
                resources.getString(R.string.action_save)
            },
            onSave,
            tone = if (savedCollection) TileTone.Active else TileTone.Neutral
        )
    }
}
