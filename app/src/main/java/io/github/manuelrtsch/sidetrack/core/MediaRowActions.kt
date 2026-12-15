package io.github.manuelrtsch.sidetrack.core

import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.LibraryEntry
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track

/**
 * The verbs a media list row offers, as one bundle.
 *
 * Every list of media rows — the Library's category, a result set, and whatever else grows a row
 * list later — draws the same five row types and therefore needs the same thirteen callbacks plus
 * the two capability flags that decide which of them a service can honour. Carried as individual
 * parameters they were repeated three times over: in the screen's signature, in the navigation
 * graph's wiring and in the shared row dispatcher. They travel together because they are chosen
 * together, and a new row verb is then one field here rather than a parameter on every surface
 * that draws a row.
 *
 * What is deliberately *not* here: the state the rows read ([SavedUiState], [PlaybackUiState]) and
 * the screen's own navigation. State is what the list is looking at and changes on every tick,
 * while this is what a row can *do*, which is fixed for the life of the screen.
 */
internal class MediaRowActions(
    /** Saving an album, playlist or show from its row: the same optimistic write the page tile uses. */
    val onSaveCollection: (LibraryEntry) -> Unit = {},
    /** Whether a collection row may offer Save/Unsave; false when no account can write. */
    val canSaveCollection: Boolean = true,
    /** Follow/Unfollow from an artist row; only offered where the service supports it. */
    val canFollow: Boolean = true,
    val onFollow: (Artist) -> Unit = {},
    /** Artist radio from an artist row's first slot; only offered where the service supports it. */
    val canRadio: Boolean = true,
    val onRadio: (Artist) -> Unit = {},
    val onQueueAlbum: (Album) -> Unit = {},
    val onQueuePlaylist: (Playlist) -> Unit = {},
    val onAddLatestShowToQueue: (Show) -> Unit = {},
    /** Playing a track row: its body is a destination, not a menu. */
    val onTrack: (Track) -> Unit = {},
    val onPlaylist: (Playlist) -> Unit = {},
    val onAlbum: (Album) -> Unit = {},
    val onArtist: (Artist) -> Unit = {},
    val onShow: (Show) -> Unit = {},
    /** Warms a focused row's detail page; see [prefetchOnFocus]. */
    val onPrefetch: (LibraryEntry) -> Unit = {}
)
