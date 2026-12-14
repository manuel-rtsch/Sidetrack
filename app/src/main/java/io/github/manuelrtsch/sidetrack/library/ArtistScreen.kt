package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.EndOfListEgg
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.IconTile
import io.github.manuelrtsch.sidetrack.core.LibraryRow
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.SeeMoreRow
import io.github.manuelrtsch.sidetrack.core.TileTone
import io.github.manuelrtsch.sidetrack.core.TrackRow
import io.github.manuelrtsch.sidetrack.core.artistRadioAction
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.mediaRowKeys
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.rememberReturnPosition
import io.github.manuelrtsch.sidetrack.core.requesterFor
import io.github.manuelrtsch.sidetrack.core.rowFocusTarget
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.section
import io.github.manuelrtsch.sidetrack.ui.AlbumRowContext
import io.github.manuelrtsch.sidetrack.ui.ListFocusGlide
import io.github.manuelrtsch.sidetrack.ui.albumRowSubtext
import io.github.manuelrtsch.sidetrack.ui.rowSubtext

@Composable
fun ArtistScreen(
    artist: Artist,
    albums: List<Album>,
    tracks: List<Track>,
    saved: SavedUiState,
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onPlayPause: () -> Unit,
    onTrack: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAlbum: (Album) -> Unit,
    onEnsureSavedTrack: (Track) -> Unit,
    onFollow: () -> Unit,
    onRadio: () -> Unit,
    onNowPlaying: () -> Unit,
    onArtwork: () -> Unit,
    onLoadMoreAlbums: () -> Unit,
    onLoadMoreTracks: () -> Unit,
    albumHasMore: Boolean,
    trackHasMore: Boolean,
    loadingMore: Boolean,
    /** The artist's last page failed; both footers offer it again, since they share one request. */
    moreFailed: Boolean = false,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    canFollow: Boolean = true,
    canRadio: Boolean = true,
    onSaveTo: ((Track) -> Unit)? = null,
    /** Opens the artist's "All songs" page; null leaves the link off, on services without one. */
    onAllSongs: (() -> Unit)? = null,
    onUndoQueueReplace: () -> Unit = {}
) {
    val resources = LocalContext.current.resources
    val followed = artist.key.encode() in saved.followedArtistIds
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
        val tracksFocus = rememberLoadMoreFocus()
        val albumsFocus = rememberLoadMoreFocus()
        // Tiles, then the "Top tracks" label, then the tracks. The album section follows the
        // tracks, their Load more row and the "All songs" link, so its base moves with the track page.
        val tracksBase = 2
        val albumsBase =
            tracksBase + tracks.size + (if (trackHasMore) 1 else 0) +
                (if (onAllSongs != null) 1 else 0) +
                1
        LaunchedEffect(artist.id) {
            tracksFocus.reset()
            albumsFocus.reset()
        }
        // Opening an album from the list below and coming back lands on the row it was opened
        // from. The two sections share one position: only the track rows register a key, so an
        // album row falls back to the slot it stood in.
        rememberReturnPosition(
            listState = listState,
            identity = artist.id,
            rowKeys = remember(tracks, albums) { mediaRowKeys(tracks) + mediaRowKeys(albums) },
            cursorKey = rows.focus.focusedKey,
            requestRow = rows.bar.rows::request,
            firstRowIndex = tracksBase
        )
        LoadMoreFocus(
            tracksFocus,
            listState,
            tracks.size,
            loadingMore,
            firstItemListIndex = tracksBase
        )
        LoadMoreFocus(
            albumsFocus,
            listState,
            albums.size,
            loadingMore,
            firstItemListIndex = albumsBase
        )
        val trackKeys = remember(tracks) { mediaRowKeys(tracks) }
        val albumKeys = remember(albums) { mediaRowKeys(albums) }
        // The artist's name is already the page title, so repeating it under every top track
        // says nothing. The album is the useful second line; fall back on the artist for a track
        // whose album has not been loaded yet.
        val albumTitles = remember(albums) { albums.associate { it.id to it.title } }
        val focusSpec = ListFocusGlide(padding, listState, rows.focus)
        SidekitList(padding, modifier = focusSpec, state = listState, focusScroll = false) {
            var rowIndex = 0
            item(key = "tiles") {
                ArtistTiles(artist, playback, onPlay, onPlayPause, onArtwork, listState, rowIndex) {
                    if (canFollow) {
                        IconTile(
                            if (followed) SidekitIcon.Artist else SidekitIcon.ArtistBorder,
                            if (followed) {
                                resources.getString(
                                    R.string.a11y_following
                                )
                            } else {
                                resources.getString(R.string.action_follow)
                            },
                            onFollow,
                            tone = if (followed) TileTone.Active else TileTone.Neutral
                        )
                    }
                }
            }
            rowIndex += 1
            item(key = "topLabel") {
                SectionLabel(resources.getString(R.string.artist_top_tracks))
            }
            rowIndex += 1
            itemsIndexed(
                tracks,
                key = { index, _ -> trackKeys[index] },
                contentType = { _, _ -> "track" }
            ) { index, track ->
                TrackRow(
                    trackKeys[index],
                    track,
                    rows,
                    Modifier.listFade(listState, tracksBase + index),
                    subtext = rowSubtext(albumTitles[track.albumId] ?: track.artist),
                    audio = playback.audioFor(track),
                    focusRequester = tracksFocus.requesterFor(index)
                ) { onTrack(track) }
            }
            rowIndex += tracks.size
            if (trackHasMore) {
                val moreIndex = rowIndex
                item(key = "tracksMore") {
                    LoadMoreRow(
                        resources.getString(R.string.more_tracks),
                        loadingMore,
                        onLoadMore = {
                            tracksFocus.onLoadMore(tracks.size)
                            onLoadMoreTracks()
                        },
                        Modifier.listFade(listState, moreIndex),
                        focusState = tracksFocus,
                        failed = moreFailed
                    )
                }
                rowIndex += 1
            }
            if (onAllSongs != null) {
                val allSongsIndex = rowIndex
                item(key = "allSongs") {
                    SeeMoreRow(
                        resources.getString(R.string.artist_all_songs),
                        loading = false,
                        onClick = onAllSongs,
                        modifier = Modifier.listFade(listState, allSongsIndex),
                        // The albums follow this row, so a held Down keeps travelling through it
                        // into them instead of stopping here.
                        endsList = false
                    )
                }
                rowIndex += 1
            }
            item(key = "albumsLabel") {
                SectionLabel(resources.getString(R.string.category_albums))
            }
            rowIndex += 1
            itemsIndexed(
                albums,
                key = { index, _ -> albumKeys[index] },
                contentType = { _, _ -> "album" }
            ) { index, album ->
                LibraryRow(
                    album.artRes,
                    album.title,
                    albumRowSubtext(album, AlbumRowContext.ArtistPage),
                    Modifier.listFade(listState, albumsBase + index)
                        .rowFocusTarget(albumsFocus, index),
                    artUrl = album.artUrl,
                    audio = playback.audioFor(album)
                ) { onAlbum(album) }
            }
            rowIndex += albums.size
            if (albumHasMore) {
                val moreIndex = rowIndex
                item(key = "albumsMore") {
                    LoadMoreRow(
                        resources.getString(R.string.more_albums),
                        loadingMore,
                        onLoadMore = {
                            albumsFocus.onLoadMore(albums.size)
                            onLoadMoreAlbums()
                        },
                        Modifier.listFade(listState, moreIndex),
                        focusState = albumsFocus,
                        failed = moreFailed
                    )
                }
            } else if (!trackHasMore) {
                // The page's end: both sections exhausted, one egg for the whole scroll.
                item(key = "egg") {
                    EndOfListEgg(tracks.size + albums.size)
                }
            }
        }
    }
}
