package io.github.manuelrtsch.sidetrack.core

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.ui.RowGutterState

/**
 * One row of a media list, whatever the item is: the tile, its gutter and the verbs that belong to
 * a list rather than to a page.
 *
 * Library and Search draw the same item types in the same lists, so they draw them through this
 * one dispatcher. Only what is genuinely per screen stays a parameter: the key (a category can
 * repeat a row, search ranks duplicates), the duration (search is about finding a result, not how
 * long it is) and the verbs the service offers, which arrive as one [MediaRowActions] bundle.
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
    /**
     * Whether a row wears its saved/followed mark. False wherever the page already answers the
     * question — every library category is all-saved by definition — so the mark is information,
     * not decoration. Search is the surface that turns it on.
     */
    showMembership: Boolean = false,
    /** The verbs this row offers: what the service can do, and what the row does with them. */
    actions: MediaRowActions,
    /**
     * While a reorder owns the list, a tap on the row body picks that row up instead of leaving the
     * page. Null leaves the row's own destination in place.
     */
    reorderClick: ((Any) -> Unit)? = null
) {
    val badge = if (showMembership) savedBadge(item, saved) else null
    val pickUp = reorderClick
    when (item) {
        is Track -> TrackRow(
            key,
            item,
            rows,
            modifier,
            bodyModifier,
            // A track wearing chapters is a book: its length belongs on the Now Playing screen,
            // not on a tile that reads as a song row.
            showDuration = showDuration && item.chapters.isEmpty(),
            audio = playback.audioFor(item),
            savedBadge = badge,
            focusRequester = focusRequester
        ) { if (pickUp != null) pickUp(item) else actions.onTrack(item) }

        is Playlist -> PlaylistGutterRow(
            key = key,
            playlist = item,
            focus = gutters,
            bar = rows.bar,
            ui = CollectionRowUi(
                modifier = modifier,
                bodyModifier = bodyModifier,
                focusRequester = focusRequester,
                audio = playback.audioFor(item),
                savedBadge = badge,
                saved = item.key.encode() in saved.savedCollectionKeys,
                canSave = actions.canSaveCollection,
                onSave = { actions.onSaveCollection(item) },
                onAddToQueue = { actions.onQueuePlaylist(item) },
                onClick = { if (pickUp != null) pickUp(item) else actions.onPlaylist(item) }
            )
        )

        is Album -> AlbumGutterRow(
            key = key,
            album = item,
            focus = gutters,
            bar = rows.bar,
            ui = CollectionRowUi(
                modifier = modifier,
                bodyModifier = bodyModifier,
                focusRequester = focusRequester,
                audio = playback.audioFor(item),
                savedBadge = badge,
                saved = item.key.encode() in saved.savedCollectionKeys,
                canSave = actions.canSaveCollection,
                onSave = { actions.onSaveCollection(item) },
                onAddToQueue = { actions.onQueueAlbum(item) },
                onClick = { if (pickUp != null) pickUp(item) else actions.onAlbum(item) }
            )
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
            savedBadge = badge,
            canFollow = actions.canFollow,
            canRadio = actions.canRadio,
            followed = item.key.encode() in saved.followedArtistIds,
            onFollow = { actions.onFollow(item) },
            onRadio = { actions.onRadio(item) },
            onClick = { if (pickUp != null) pickUp(item) else actions.onArtist(item) }
        )

        is Show -> ShowGutterRow(
            key = key,
            show = item,
            focus = gutters,
            bar = rows.bar,
            ui = CollectionRowUi(
                modifier = modifier,
                bodyModifier = bodyModifier,
                focusRequester = focusRequester,
                audio = playback.audioFor(item),
                savedBadge = badge,
                saved = item.key.encode() in saved.savedCollectionKeys,
                canSave = actions.canSaveCollection,
                onSave = { actions.onSaveCollection(item) },
                onAddToQueue = { actions.onAddLatestShowToQueue(item) },
                onClick = { if (pickUp != null) pickUp(item) else actions.onShow(item) }
            )
        )
    }
}
