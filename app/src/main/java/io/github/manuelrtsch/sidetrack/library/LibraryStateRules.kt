package io.github.manuelrtsch.sidetrack.library

import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.PlaylistActions
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.core.MediaKeys
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.libraryItemId
import io.github.manuelrtsch.sidetrack.core.mediaRowKey
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.playlistActions
import io.github.manuelrtsch.sidetrack.section

// The pure half of the library: how server pages, save toggles and follow toggles fold into
// SidetrackUiState.
//
// These are extension functions rather than methods on the ViewModel because they are pure state
// transforms. They read no service, no coroutines and no Android types: the keys they need are
// passed in, which makes every branch here testable on its own.

internal fun SidetrackUiState.withSectionSaved(
    filter: LibraryFilter,
    items: List<Any>
): SidetrackUiState = when (filter) {
    LibraryFilter.LikedSongs, LibraryFilter.Audiobooks -> copy(
        savedTrackIds = savedTrackIds + items.filterIsInstance<Track>().map { it.key.encode() }
    )

    LibraryFilter.Albums -> copy(
        savedCollectionKeys =
            savedCollectionKeys + items.filterIsInstance<Album>().map { it.key.encode() }
    )

    LibraryFilter.Playlists -> copy(
        savedCollectionKeys =
            savedCollectionKeys + items.filterIsInstance<Playlist>().map { it.key.encode() }
    )

    LibraryFilter.Shows -> copy(
        savedCollectionKeys =
            savedCollectionKeys + items.filterIsInstance<Show>().map { it.key.encode() }
    )

    LibraryFilter.Artists -> copy(
        followedArtistIds =
            followedArtistIds + items.filterIsInstance<Artist>().map { it.key.encode() }
    )
}

/**
 * Server pages add to the known state; they never discard items learned from another page.
 * Only the saved hints are adopted, which is why this delegates to [withSectionSaved].
 */
internal fun SidetrackUiState.withLibrarySaved(
    filter: LibraryFilter,
    items: List<Any>
): SidetrackUiState = withSectionSaved(filter, items)

/**
 * Prepends a just-saved item to its library section and to that category's cached page set.
 *
 * The cached page is patched rather than dropped so the save shows up the moment the user walks
 * back to that category. A category that was never opened has no page to patch: its first fetch
 * will bring the saved item anyway.
 */
internal fun SidetrackUiState.withLibraryItemAdded(
    filter: LibraryFilter,
    item: Any,
    keys: MediaKeys
): SidetrackUiState {
    val id = libraryItemId(item) ?: return this
    val section =
        listOf(item) + librarySections[filter].orEmpty().filterNot { libraryItemId(it) == id }
    val page = libraryPages[filter]
    return copy(
        librarySections = librarySections + (filter to section.take(CATALOG_PAGE_SIZE)),
        libraryPages = if (page == null) {
            libraryPages
        } else {
            val items = listOf(item) + page.items.filterNot { libraryItemId(it) == id }
            val added = items.size > page.items.size
            val visibleCount = (page.visibleCount + if (added) 1 else 0).coerceAtMost(items.size)
            libraryPages + (filter to page.copy(items = items, visibleCount = visibleCount))
        }
    )
}

/** Removes a just-unsaved item from its library section and from that category's cached page set. */
internal fun SidetrackUiState.withLibraryItemRemoved(
    filter: LibraryFilter,
    id: String,
    keys: MediaKeys
): SidetrackUiState {
    fun matches(item: Any) = libraryItemId(item) == id

    val page = libraryPages[filter]
    val removedFromPage = page?.items?.any(::matches) == true
    val removedKeys = (page?.items.orEmpty() + librarySections[filter].orEmpty())
        .filter(::matches)
        .mapTo(mutableSetOf(), ::mediaRowKey)
    val order = libraryOrders[filter]?.takeIf { removedKeys.isNotEmpty() }?.filterNot {
        it in
            removedKeys
    }
    return copy(
        librarySections = librarySections.mapValues { (section, items) ->
            if (section == filter) items.filterNot(::matches) else items
        },
        libraryOrders = if (order == null) libraryOrders else libraryOrders + (filter to order),
        libraryPages = if (page == null) {
            libraryPages
        } else {
            val items = if (removedFromPage) page.items.filterNot(::matches) else page.items
            val removedIndex = page.items.indexOfFirst(::matches)
            val visibleCount = if (removedIndex >= 0 && removedIndex < page.visibleCount) {
                page.visibleCount - 1
            } else {
                page.visibleCount
            }
            libraryPages + (
                filter to page.copy(
                    items = items,
                    // Removing a row makes space for the next server page, even when the list was full.
                    hasMore = if (removedFromPage) true else page.hasMore,
                    visibleCount = visibleCount.coerceIn(0, items.size)
                )
                )
        }
    )
}

/**
 * Patches the row count on every cached copy of a playlist: the open category page, the preload
 * preview, a search result and the Add-to picker all render `Playlist.trackCount`.
 */
internal fun SidetrackUiState.withPlaylistTrackCount(key: MediaKey, count: Int): SidetrackUiState {
    val encoded = key.encode()
    fun Playlist.updated(): Playlist = if (this.key.encode() == encoded &&
        trackCount != count
    ) {
        copy(trackCount = count)
    } else {
        this
    }

    fun Any.updated(): Any = if (this is Playlist) this.updated() else this

    // Every cached search playlist renders trackCount too, so patch each one.
    val search = searchPages.mapValues { (_, byScope) ->
        byScope.mapValues { (_, page) -> page.copy(items = page.items.map { it.updated() }) }
    }
    return copy(
        librarySections = librarySections.mapValues { (_, items) -> items.map { it.updated() } },
        libraryPages = libraryPages.mapValues { (_, page) ->
            page.copy(items = page.items.map { it.updated() })
        },
        searchPages = search,
        playlistChoices = playlistChoices.map { it.updated() }
    )
}

/**
 * Records that [playlist] already holds the track keyed by [trackKey], so the Add-to picker marks
 * the row instead of offering a duplicate add. Idempotent: a repeat mark changes nothing.
 */
internal fun SidetrackUiState.withContainedPlaylist(
    trackKey: MediaKey,
    playlist: MediaKey
): SidetrackUiState = withContainedPlaylists(trackKey, setOf(playlist))

/** The set form the picker's cache pre-mark uses: one update for every playlist it found. */
internal fun SidetrackUiState.withContainedPlaylists(
    trackKey: MediaKey,
    playlists: Set<MediaKey>
): SidetrackUiState {
    if (playlists.isEmpty()) return this
    val track = trackKey.encode()
    val keys = playlists.mapTo(mutableSetOf()) { it.encode() }
    val current = playlistMembership[track].orEmpty()
    if (keys.all { it in current }) return this
    return copy(playlistMembership = playlistMembership + (track to (current + keys)))
}

/**
 * Drops the mark [PlaylistController.undoAdd] just earned back: the playlist no longer holds the
 * track, so the picker must offer the add again.
 */
internal fun SidetrackUiState.withoutContainedPlaylist(
    trackKey: MediaKey,
    playlist: MediaKey
): SidetrackUiState {
    val track = trackKey.encode()
    val playlistKey = playlist.encode()
    val current = playlistMembership[track] ?: return this
    val next = current - playlistKey
    return if (next.isEmpty()) {
        copy(playlistMembership = playlistMembership - track)
    } else {
        copy(playlistMembership = playlistMembership + (track to next))
    }
}

/**
 * Patches a renamed playlist in every cached copy: the open page, the library section, a search
 * result and the Add-to picker. The name is the only field a rename changes.
 */
internal fun SidetrackUiState.withPlaylistRenamed(key: MediaKey, name: String): SidetrackUiState {
    val encoded = key.encode()
    fun Playlist.updated(): Playlist = if (this.key.encode() == encoded &&
        this.name != name
    ) {
        copy(name = name)
    } else {
        this
    }
    fun Any.updated(): Any = if (this is Playlist) this.updated() else this

    val cached = collections[encoded] ?: return this
    return copy(
        collections = collections + (encoded to cached.copy(title = name)),
        librarySections = librarySections.mapValues { (_, items) -> items.map { it.updated() } },
        libraryPages = libraryPages.mapValues { (_, page) ->
            page.copy(items = page.items.map { it.updated() })
        },
        searchPages = searchPages.mapValues { (_, byScope) ->
            byScope.mapValues { (_, page) -> page.copy(items = page.items.map { it.updated() }) }
        },
        playlistChoices = playlistChoices.map { it.updated() }
    )
}

/**
 * Drops a deleted playlist from every cache. Its page is removed as well, so walking back to the
 * Playlists list and then to search cannot resurrect a row the service no longer has.
 */
internal fun SidetrackUiState.withPlaylistRemoved(key: MediaKey): SidetrackUiState {
    val encoded = key.encode()
    fun Playlist.matches(): Boolean = this.key.encode() == encoded
    fun Any.removed(): Any? = if (this is Playlist && matches()) null else this

    fun LibraryPage.cleaned(): LibraryPage = copy(items = items.mapNotNull { it.removed() })

    return copy(
        collections = collections - encoded,
        savedCollectionKeys = savedCollectionKeys - encoded,
        librarySections = librarySections.mapValues { (_, items) ->
            items.mapNotNull { it.removed() }
        },
        libraryPages = libraryPages.mapValues { (_, page) -> page.cleaned() },
        searchPages = searchPages.mapValues { (_, byScope) ->
            byScope.mapValues { (_, page) -> page.cleaned() }
        },
        playlistChoices = playlistChoices.filterNot { it.matches() }
    )
}

fun libraryItemFor(collection: Collection): Any? = when (collection.type) {
    CollectionType.Album -> Album(
        id = collection.id,
        title = collection.title,
        artist = collection.credit,
        artistId = "",
        year = collection.year,
        artRes = collection.artRes,
        tracks = collection.items.filterIsInstance<Track>(),
        artUrl = collection.artUrl,
        trackCount = collection.totalItems,
        service = collection.service
    )

    CollectionType.Playlist -> Playlist(
        id = collection.id,
        name = collection.title,
        owner = collection.credit,
        ownerId = collection.artistId,
        artRes = collection.artRes,
        tracks = collection.items.filterIsInstance<Track>(),
        artUrl = collection.artUrl,
        trackCount = collection.totalItems,
        actions = collection.playlistActions ?: PlaylistActions.None,
        service = collection.service,
        // A page that learned the running time keeps it once it becomes a library row again.
        durationMs = collection.totalDurationMs
    )

    CollectionType.Show -> Show(
        id = collection.id,
        name = collection.title,
        publisher = collection.credit,
        artRes = collection.artRes,
        episodes = collection.items.filterIsInstance<Episode>(),
        artUrl = collection.artUrl,
        episodeCount = collection.totalItems,
        description = collection.description,
        service = collection.service
    )
}

fun libraryFilterFor(type: CollectionType): LibraryFilter = when (type) {
    CollectionType.Album -> LibraryFilter.Albums
    CollectionType.Playlist -> LibraryFilter.Playlists
    CollectionType.Show -> LibraryFilter.Shows
}
