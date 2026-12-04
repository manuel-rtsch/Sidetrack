package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import io.github.manuelrtsch.sidetrack.ui.RowGutterState

/**
 * One row of a media list, whatever the item is: the tile, its gutter and the verbs that belong to
 * a list rather than to a page.
 *
 * Library and Search draw the same item types in the same lists, so they draw them through this
 * one dispatcher. Only what is genuinely per screen stays a parameter: the key (a category can
 * repeat a row, search ranks duplicates), the duration (search is about finding a result, not how
 * long it is) and which verbs the service offers.
 *
 * The [key] comes from the screen's `mediaRowKeys` pass rather than being derived here: the lazy
 * list's key, the gutter's identity and the viewport's remembered row must be the same string, and
 * formatting it twice per row would also let a duplicated row disagree with itself.
 */
@Composable
internal fun MediaListRow(
    key: String,
    item: Any,
    modifier: Modifier,
    bodyModifier: Modifier,
    rows: TrackRows,
    gutters: RowGutterState,
    /** What the list says about playback; each row asks it for the marker it should show. */
    playback: PlaybackUiState,
    focusRequester: FocusRequester? = null,
    /** False on screens where the duration is not part of the decision, such as search. */
    showDuration: Boolean = true,
    /** The saved and followed sets, so a collection row can show its membership toggle's state. */
    saved: SavedUiState,
    /** Saving an album, playlist or show from its row: the same optimistic write the page tile uses. */
    onSaveCollection: (LibraryEntry) -> Unit,
    /** Follow/Unfollow from an artist row; only offered where the service supports it. */
    canFollow: Boolean,
    onFollow: (Artist) -> Unit,
    /** Artist radio from an artist row's first slot; only offered where the service supports it. */
    canRadio: Boolean,
    onRadio: (Artist) -> Unit,
    onQueueAlbum: (Album) -> Unit,
    onQueuePlaylist: (Playlist) -> Unit,
    onAddLatestShowToQueue: (Show) -> Unit,
    onTrack: (Track) -> Unit,
    onPlaylist: (Playlist) -> Unit,
    onAlbum: (Album) -> Unit,
    onArtist: (Artist) -> Unit,
    onShow: (Show) -> Unit
) {
    when (item) {
        is Track -> TrackRow(
            key,
            item,
            rows,
            modifier,
            bodyModifier,
            showDuration = showDuration,
            audio = playback.audioFor(item),
            focusRequester = focusRequester
        ) { onTrack(item) }

        is Playlist -> PlaylistGutterRow(
            key = key,
            playlist = item,
            focus = gutters,
            bar = rows.bar,
            modifier = modifier,
            bodyModifier = bodyModifier,
            focusRequester = focusRequester,
            audio = playback.audioFor(item),
            saved = item.key.encode() in saved.savedCollectionKeys,
            onSave = { onSaveCollection(item) },
            onAddToQueue = { onQueuePlaylist(item) },
            onClick = { onPlaylist(item) }
        )

        is Album -> AlbumGutterRow(
            key = key,
            album = item,
            focus = gutters,
            bar = rows.bar,
            modifier = modifier,
            bodyModifier = bodyModifier,
            focusRequester = focusRequester,
            audio = playback.audioFor(item),
            saved = item.key.encode() in saved.savedCollectionKeys,
            onSave = { onSaveCollection(item) },
            onAddToQueue = { onQueueAlbum(item) },
            onClick = { onAlbum(item) }
        )

        is Artist -> ArtistGutterRow(
            key = key,
            artist = item,
            focus = gutters,
            bar = rows.bar,
            modifier = modifier,
            bodyModifier = bodyModifier,
            focusRequester = focusRequester,
            audio = playback.audioFor(item),
            canFollow = canFollow,
            canRadio = canRadio,
            followed = item.key.encode() in saved.followedArtistIds,
            onFollow = { onFollow(item) },
            onRadio = { onRadio(item) },
            onClick = { onArtist(item) }
        )

        is Show -> ShowGutterRow(
            key = key,
            show = item,
            focus = gutters,
            bar = rows.bar,
            modifier = modifier,
            bodyModifier = bodyModifier,
            focusRequester = focusRequester,
            audio = playback.audioFor(item),
            saved = item.key.encode() in saved.savedCollectionKeys,
            onSave = { onSaveCollection(item) },
            onAddLatestToQueue = { onAddLatestShowToQueue(item) },
            onClick = { onShow(item) }
        )
    }
}
