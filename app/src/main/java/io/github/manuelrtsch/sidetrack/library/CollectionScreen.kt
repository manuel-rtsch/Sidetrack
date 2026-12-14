package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.EndOfListEgg
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ArtworkTile
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.ContextPlayTile
import io.github.manuelrtsch.sidetrack.core.DismissOnScroll
import io.github.manuelrtsch.sidetrack.core.GutterMediaRow
import io.github.manuelrtsch.sidetrack.core.IconTile
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.TileTone
import io.github.manuelrtsch.sidetrack.core.TrackRow
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.addToQueueOption
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.mediaContentType
import io.github.manuelrtsch.sidetrack.core.mediaRowKeys
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playShuffledOption
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.rememberReturnPosition
import io.github.manuelrtsch.sidetrack.core.rememberTrackRows
import io.github.manuelrtsch.sidetrack.core.rowActionBarActions
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.savedCollectionGlyph
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.sidetrackBar
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.mediaIdOrNull
import io.github.manuelrtsch.sidetrack.podcast.formatPublishedDate
import io.github.manuelrtsch.sidetrack.ui.InfoLine
import io.github.manuelrtsch.sidetrack.ui.ListItemRequester
import io.github.manuelrtsch.sidetrack.ui.collectionInfo
import io.github.manuelrtsch.sidetrack.ui.declare
import io.github.manuelrtsch.sidetrack.ui.listCursorItem
import io.github.manuelrtsch.sidetrack.ui.listCursorKeys
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListItemModifier
import io.github.manuelrtsch.sidetrack.ui.rowSubtext

@Composable
fun CollectionScreen(
    collection: Collection,
    saved: SavedUiState,
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    /** Starts this page on one of its rows with the rest shuffled behind it. */
    onPlayShuffled: () -> Unit,
    onPlayPause: () -> Unit,
    onItem: (Int) -> Unit,
    onSave: () -> Unit,
    onArtist: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddItemToQueue: (MediaItem) -> Unit,
    onEnsureSavedTrack: (Track) -> Unit,
    onNowPlaying: () -> Unit,
    onArtwork: () -> Unit,
    onLoadMore: () -> Unit,
    loadingMore: Boolean,
    /** The last page did not arrive: the rows stay and the footer offers the page again. */
    moreFailed: Boolean = false,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    /** Generated pages such as Song radio re-use the collection body but cannot be saved. */
    showSave: Boolean = true,
    /**
     * Off where a station's own start is already the list the user asked for, and for any page
     * with a single row: there is nothing to shuffle, so the entry would be a dead button.
     */
    showPlayShuffled: Boolean = true,
    onSaveTo: ((Track) -> Unit)? = null,
    /**
     * Opens the playlist editor, which owns the name, the rows and the deletion. Non-null when the
     * service and the playlist's own permissions let this page change something; that also trades
     * the Save tile for Edit, so a playlist the account owns keeps its page to play from.
     */
    onEdit: (() -> Unit)? = null,
    /** Opens the notes of an episode inside a playlist; playlists can hold episodes too. */
    onEpisodeNotes: (Episode) -> Unit = {},
    onUndoQueueReplace: () -> Unit = {}
) {
    // One key list for the rows and their lazy keys.
    val entryKeys = remember(collection.items) { mediaRowKeys(collection.items) }
    val rows = rememberTrackRows(
        saved,
        onEnsureSavedTrack,
        onAddItemToQueue,
        onSaveTo = onSaveTo
    )
    val savedCollection = collection.key.encode() in saved.savedCollectionKeys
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
            onUndoQueueReplace = onUndoQueueReplace,
            resources = LocalContext.current.resources
        ),
        resources = LocalContext.current.resources
    )
    // The header keeps the three primary actions: play, artwork and save-or-edit. The artist lives
    // in the metadata line below it, so collections keep the same triage layout without a third
    // Options entry.
    //
    // A playlist the account can edit trades Save for Edit: the playlist is already in the library
    // as an object it owns, and everything else about it — the name, the rows, the deletion — now
    // belongs to the edit page. Options therefore keeps its two entries (Queue, Play shuffled).
    //
    // Play shuffled spends the slot Now playing used to hold: the music surface that can go there
    // in one press (Back, artwork, the now-playing notice) does not need a third way in, while a
    // page cannot otherwise start itself shuffled without also shuffling whatever plays next.
    val options = sidetrackOptions(
        resources,
        collection.items.firstOrNull()?.let { addToQueueOption(resources, onClick = onAddToQueue) },
        playShuffledOption(collection.items.size, showPlayShuffled, resources, onPlayShuffled)
    )
    SidekitScaffold(
        title = collection.title,
        modifier = Modifier.dismissRowActionsOnVerticalKey(rows.bar),
        actions = actions,
        options = options
    ) { padding ->
        val listState = rememberLazyListState()
        rows.bar.DismissOnScroll(listState)
        val playFocus = remember { FocusRequester() }
        val moreFocus = rememberLoadMoreFocus()
        LaunchedEffect(collection.type, collection.id) { moreFocus.reset() }
        // Coming back from Save to, the artwork page or the editor is not a new visit: the rows
        // keep the slot they were scrolled to and the row that had the cursor keeps it. A page
        // reached for the first time (or a link that swapped the collection underneath this route)
        // still starts at the top, on the Play tile.
        rememberReturnPosition(
            listState = listState,
            identity = "${collection.type}/${collection.key.encode()}",
            rowKeys = entryKeys,
            cursorKey = rows.focus.focusedKey,
            requestRow = rows.bar.rows::request,
            entryFocus = { runCatching { playFocus.requestFocus() } },
            firstRowIndex = 2
        )
        // The tiles, the credit line when it leads somewhere, and the rows: the cursor's span is
        // the page's own shape. A credit line with no destination is not a place — nothing
        // focusable stands on it, so a step skips it the way the eye does.
        val hasArtistLink = collection.type == CollectionType.Album &&
            collection.artistId.mediaIdOrNull() != null
        // The tiles lead the list, and on an album page the artist credit is a stop of its own
        // above the rows. Both are chrome: a hold among the rows stops on the first one, and only a
        // fresh press steps up onto the credit, then onto the tiles.
        val cursor = rememberListCursor(
            padding,
            listState,
            listOf(rows.focus),
            topChrome = if (hasArtistLink) 2 else 1
        )
        cursor.declare(
            buildList {
                add(0)
                if (hasArtistLink) add(1)
                addAll(2 until 2 + collection.items.size + (if (collection.hasMore) 1 else 0))
            }
        )
        LoadMoreFocus(
            moreFocus,
            cursor,
            collection.items.size,
            loadingMore,
            firstItemListIndex = 2
        )
        val rowKeys = entryKeys
        SidekitList(
            padding,
            modifier = Modifier.listCursorKeys(cursor),
            state = listState,
            focusScroll = false
        ) {
            // The header's index is read from a value, never from the running counter: an item
            // composes after the builder has walked the whole list, so a captured counter would
            // name the last row and bind the header's requester to a place it does not stand on.
            val tilesIndex = 0
            var rowIndex = tilesIndex
            item(key = "tiles") {
                SidekitItemRow(
                    Modifier
                        .listFade(listState, tilesIndex)
                        .then(rememberListItemModifier(cursor, tilesIndex))
                ) {
                    ContextPlayTile(
                        collection.key,
                        playback.origin,
                        playback.transport,
                        onPlay,
                        onPlayPause,
                        Modifier.weight(1f).focusRequester(playFocus)
                    )
                    ArtworkTile(
                        collection.artRes,
                        stringResource(R.string.a11y_artwork_of, collection.title),
                        Modifier.weight(1f),
                        collection.artUrl,
                        onClick = onArtwork
                    )
                    if (onEdit != null) {
                        // The editor owns the name, the rows and the deletion, so the page offers
                        // the way in rather than a membership toggle it no longer needs: the
                        // playlist is in the library as an object the account owns.
                        IconTile(SidekitIcon.Edit, resources.getString(R.string.a11y_edit), onEdit)
                    } else if (showSave) {
                        IconTile(
                            savedCollectionGlyph(savedCollection),
                            if (savedCollection) {
                                resources.getString(
                                    R.string.a11y_saved
                                )
                            } else {
                                resources.getString(R.string.action_save)
                            },
                            onSave,
                            tone = if (savedCollection) TileTone.Active else TileTone.Neutral
                        )
                    }
                }
            }
            rowIndex += 1
            val metaIndex = rowIndex
            item(key = "meta") {
                // An album's credit is the one line here that leads somewhere; a playlist's owner,
                // a show's publisher and a station's seed are names, not destinations.
                val artistLink = onArtist.takeIf {
                    collection.type == CollectionType.Album &&
                        collection.artistId.mediaIdOrNull() != null
                }
                InfoLine(
                    collectionInfo(collection),
                    Modifier
                        .padding(start = 12.dp, end = 12.dp)
                        .listFade(listState, metaIndex)
                        .then(rememberListItemModifier(cursor, metaIndex)),
                    onClick = artistLink,
                    onClickLabel = stringResource(R.string.a11y_open_artist)
                )
            }
            rowIndex += 1
            val base = rowIndex
            // Albums and shows share one cover, so a position number is the useful left column.
            // Playlist tracks have their own artwork, which is more informative than a list index.
            val showTrackArt = collection.type == CollectionType.Playlist
            itemsIndexed(
                collection.items,
                key = { index, _ -> rowKeys[index] },
                contentType = { _, item -> mediaContentType(item) }
            ) { index, item ->
                val key = rowKeys[index]
                val listIndex = base + index
                val modifier = Modifier
                    .listFade(listState, listIndex)
                    .then(rememberListItemModifier(cursor, listIndex))
                if (item is Track) {
                    TrackRow(
                        key,
                        item,
                        rows,
                        modifier,
                        index = if (showTrackArt) null else index,
                        showArt = showTrackArt,
                        audio = playback.audioFor(item)
                    ) { onItem(index) }
                } else {
                    GutterMediaRow(
                        key,
                        item,
                        rows.focus,
                        rows.bar,
                        modifier,
                        index = if (showTrackArt) null else index,
                        showArt = showTrackArt,
                        subtext = rowSubtext(
                            if (item is Episode) {
                                formatPublishedDate(
                                    item.published
                                )
                            } else {
                                item.creator
                            }
                        ),
                        audio = playback.audioFor(item),
                        onAddToQueue = onAddItemToQueue,
                        onNotes = if (item is Episode) {
                            { onEpisodeNotes(item) }
                        } else {
                            null
                        },
                        onClick = { onItem(index) }
                    )
                }
            }
            rowIndex += collection.items.size
            if (collection.hasMore) {
                val moreIndex = rowIndex
                item(key = "more") {
                    ListItemRequester(cursor, moreIndex, moreFocus.moreFocus)
                    LoadMoreRow(
                        if (collection.type ==
                            CollectionType.Show
                        ) {
                            resources.getString(R.string.more_episodes)
                        } else {
                            resources.getString(R.string.more_tracks)
                        },
                        loadingMore,
                        onLoadMore = {
                            moreFocus.onLoadMore(collection.items.size)
                            onLoadMore()
                        },
                        Modifier
                            .listFade(listState, moreIndex)
                            .listCursorItem(cursor, moreIndex),
                        focusState = moreFocus,
                        failed = moreFailed
                    )
                }
            } else {
                item(key = "egg") {
                    EndOfListEgg(collection.items.size)
                }
            }
        }
    }
}
