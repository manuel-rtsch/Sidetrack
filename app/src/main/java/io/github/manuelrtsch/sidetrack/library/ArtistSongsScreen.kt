package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.listFade
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.EndOfListEgg
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.TrackRow
import io.github.manuelrtsch.sidetrack.core.artistRadioAction
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.mediaRowKeys
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.rememberReturnPosition
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.section
import io.github.manuelrtsch.sidetrack.ui.ListItemRequester
import io.github.manuelrtsch.sidetrack.ui.declare
import io.github.manuelrtsch.sidetrack.ui.listCursorItem
import io.github.manuelrtsch.sidetrack.ui.listCursorKeys
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListItemModifier

/**
 * The artist's whole catalogue, in the same row batches every other list uses.
 *
 * A page rather than a third section on [ArtistScreen]: that screen is a summary (tiles, top
 * tracks, albums), and a catalogue as long as the discography belongs behind its own Back action,
 * like History and Artist radio. [ArtistScreen] links here under Top tracks, and only when the
 * service has a catalogue to show — see [ServiceCapabilities.supportsArtistSongs].
 *
 * The play tile queues the whole catalogue, not just the rows that have arrived: the pages behind
 * Load more still grow the tail, so the queue matches the list once they do.
 */
@Composable
fun ArtistSongsScreen(
    artist: Artist,
    songs: List<Track>,
    saved: SavedUiState,
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    hasMore: Boolean,
    loadingMore: Boolean,
    /** The last page failed; the rows above stay and the footer offers it again. */
    moreFailed: Boolean,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onPlayPause: () -> Unit,
    onTrack: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onEnsureSavedTrack: (Track) -> Unit,
    onLoadMore: () -> Unit,
    onNowPlaying: () -> Unit,
    onArtwork: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onRadio: () -> Unit = {},
    canRadio: Boolean = false,
    onSaveTo: ((Track) -> Unit)? = null,
    onUndoQueueReplace: () -> Unit = {}
) {
    val resources = LocalContext.current.resources
    ArtistPageScaffold(
        artist = artist,
        saved = saved,
        chrome = chrome,
        onBack = onBack,
        onEnsureSavedTrack = onEnsureSavedTrack,
        onAddToQueue = onAddToQueue,
        onSaveTo = onSaveTo,
        onDismissNotice = onDismissNotice,
        onNowPlaying = onNowPlaying,
        onDismissNowPlaying = onDismissNowPlaying,
        onUndoQueueReplace = onUndoQueueReplace,
        // Both artist pages offer the same radio: one press reaches it from either.
        radio = if (canRadio) artistRadioAction(resources, onRadio) else null
    ) { rows, listState, padding ->
        val songsFocus = rememberLoadMoreFocus()
        // Tiles, then the "All songs" label, then the rows.
        val songsBase = 2
        LaunchedEffect(artist.id) { songsFocus.reset() }
        // The tiles and the rows: the "All songs" label between them is not a place — nothing
        // focusable stands on it, so a step skips it the way the eye does.
        // The tiles lead the list: a hold among the rows stops on the first one, and only a fresh
        // press climbs up onto the header, the way a hold stops on the last row at the other end.
        val cursor = rememberListCursor(padding, listState, listOf(rows.focus), topChrome = 1)
        cursor.declare(
            buildList {
                add(0)
                addAll(songsBase until songsBase + songs.size + (if (hasMore) 1 else 0))
            }
        )
        LoadMoreFocus(songsFocus, cursor, songs.size, loadingMore, firstItemListIndex = songsBase)
        val songKeys = remember(songs) { mediaRowKeys(songs) }
        // Coming back from Save to (or from Now Playing) keeps the row the user was on.
        rememberReturnPosition(
            listState = listState,
            identity = artist.id,
            rowKeys = songKeys,
            cursorKey = rows.focus.focusedKey,
            requestRow = rows.bar.rows::request,
            firstRowIndex = songsBase
        )
        SidekitList(
            padding,
            modifier = Modifier.listCursorKeys(cursor),
            state = listState,
            focusScroll = false
        ) {
            // A value, not the running counter: an item composes after the builder has walked the
            // whole list, so a captured counter would put the header's requester on the last row.
            val tilesIndex = 0
            var rowIndex = tilesIndex
            item(key = "tiles") {
                ArtistTiles(
                    artist,
                    playback,
                    onPlay,
                    onPlayPause,
                    onArtwork,
                    listState,
                    tilesIndex,
                    rememberListItemModifier(cursor, tilesIndex)
                )
            }
            rowIndex += 1
            item(key = "songsLabel") {
                SectionLabel(resources.getString(R.string.artist_all_songs))
            }
            rowIndex += 1
            itemsIndexed(
                songs,
                key = { index, _ -> songKeys[index] },
                contentType = { _, _ -> "track" }
            ) { index, track ->
                TrackRow(
                    songKeys[index],
                    track,
                    rows,
                    Modifier
                        .listFade(listState, songsBase + index)
                        .then(rememberListItemModifier(cursor, songsBase + index)),
                    audio = playback.audioFor(track)
                ) { onTrack(track) }
            }
            rowIndex += songs.size
            if (hasMore) {
                val moreIndex = songsBase + songs.size
                item(key = "songsMore") {
                    ListItemRequester(cursor, moreIndex, songsFocus.moreFocus)
                    LoadMoreRow(
                        resources.getString(R.string.artist_more_songs),
                        loadingMore,
                        onLoadMore = {
                            songsFocus.onLoadMore(songs.size)
                            onLoadMore()
                        },
                        Modifier
                            .listFade(listState, moreIndex)
                            .listCursorItem(cursor, moreIndex),
                        focusState = songsFocus,
                        failed = moreFailed
                    )
                }
            } else {
                item(key = "egg") {
                    EndOfListEgg(songs.size)
                }
            }
        }
    }
}
