package io.github.manuelrtsch.sidetrack.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.listFade
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState

/**
 * The header item every collection page opens its list with: the page's play control, its cover and
 * the square that saves it or opens its editor (see [CollectionTilesRow]).
 *
 * The index is read from a value, never from a running counter: an item composes after the builder
 * has walked the whole list, so a captured counter would name the last row and bind the header's
 * requester to a place it does not stand on. The caller keeps counting from its own `tilesIndex`
 * for the rows that follow.
 */
fun LazyListScope.collectionHeaderItem(
    listState: LazyListState,
    cursor: ListCursorState,
    offset: Int,
    collection: Collection,
    playback: PlaybackUiState,
    playFocus: FocusRequester,
    onPlay: () -> Unit,
    onPlayPause: () -> Unit,
    onArtwork: () -> Unit,
    savedCollection: Boolean,
    onSave: () -> Unit,
    onEdit: (() -> Unit)? = null,
    showSave: Boolean = true,
    playLabel: String? = null,
    pauseLabel: String? = null
) {
    item(key = "tiles") {
        SidekitItemRow(
            Modifier.listFade(listState, offset)
                .then(rememberListItemModifier(cursor, offset))
        ) {
            CollectionTilesRow(
                collection = collection,
                playback = playback,
                modifier = Modifier.weight(1f),
                playFocus = playFocus,
                onPlay = onPlay,
                onPlayPause = onPlayPause,
                onArtwork = onArtwork,
                savedCollection = savedCollection,
                onSave = onSave,
                onEdit = onEdit,
                showSave = showSave,
                playLabel = playLabel,
                pauseLabel = pauseLabel
            )
        }
    }
}
