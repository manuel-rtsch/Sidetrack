package io.github.manuelrtsch.sidetrack

/*
 * The library half of the ViewModel's action surface: collection and artist pages, their
 * first-page/next-page loading, and playback of a whole collection. Each is a pure forward to
 * the LibraryController that owns the area.
 */

fun SidetrackViewModel.collection(type: CollectionType, id: String): Collection? =
    library.collection(type, id)

fun SidetrackViewModel.collection(key: MediaKey): Collection? = library.collection(key)

fun SidetrackViewModel.artist(id: String): Artist? = library.artist(id)

fun SidetrackViewModel.albumsBy(artist: Artist): List<Album> = library.albumsBy(artist)

fun SidetrackViewModel.topTracks(artist: Artist): List<Track> = library.topTracks(artist)

fun SidetrackViewModel.ensureCollection(type: CollectionType, id: String) =
    library.ensureCollection(type, id)

fun SidetrackViewModel.ensureCollection(key: MediaKey) = library.ensureCollection(key)

/** Opens a collection page on its first page: a list left paged deeper reopens at one batch. */
fun SidetrackViewModel.openCollection(type: CollectionType, id: String, reopened: Boolean = false) =
    library.openCollection(type, id, reopened)

fun SidetrackViewModel.openCollection(key: MediaKey, reopened: Boolean = false) =
    library.openCollection(key, reopened)

/**
 * Warms a row's detail page while it merely holds focus, so opening it is cache-only. Only
 * collections are prefetched: `ensureArtist` still fans out into three serial calls (and the
 * Subsonic adapter turns those into one request per album), so firing it while the user browses
 * a list of artists would cost more than the tap it saves.
 */
fun SidetrackViewModel.prefetch(entry: LibraryEntry) {
    when (entry) {
        is Album, is Playlist, is Show -> library.ensureCollection(entry.key)
        else -> Unit
    }
}

fun SidetrackViewModel.retryCollection(type: CollectionType, id: String) =
    library.retryCollection(type, id)

fun SidetrackViewModel.retryCollection(key: MediaKey) = library.retryCollection(key)

fun SidetrackViewModel.loadMoreCollection(type: CollectionType, id: String) =
    library.loadMoreCollection(type, id)

fun SidetrackViewModel.loadMoreCollection(key: MediaKey) = library.loadMoreCollection(key)

fun SidetrackViewModel.loadMoreArtistAlbums(artist: Artist) = library.loadMoreArtistAlbums(artist)

fun SidetrackViewModel.loadMoreArtistTracks(artist: Artist) = library.loadMoreArtistTracks(artist)

fun SidetrackViewModel.artistSongs(artist: Artist): List<Track> = library.artistSongs(artist)

fun SidetrackViewModel.openArtistSongs(artist: Artist, reopened: Boolean = false) =
    library.openArtistSongs(artist, reopened)

fun SidetrackViewModel.retryArtistSongs(artist: Artist) = library.retryArtistSongs(artist)

fun SidetrackViewModel.loadMoreArtistSongs(artist: Artist) = library.loadMoreArtistSongs(artist)

fun SidetrackViewModel.playArtistSongs(artist: Artist) = library.playArtistSongs(artist)

fun SidetrackViewModel.ensureArtist(id: String) = library.ensureArtist(id)

/** Opens an artist page on its first page, albums and tracks alike. */
fun SidetrackViewModel.openArtist(id: String, reopened: Boolean = false) =
    library.openArtist(id, reopened)

fun SidetrackViewModel.retryArtist(id: String) = library.retryArtist(id)

fun SidetrackViewModel.playCollection(collection: Collection, index: Int) =
    library.playCollection(collection, index)

fun SidetrackViewModel.playCollectionShuffled(collection: Collection) =
    library.playCollectionShuffled(collection)

fun SidetrackViewModel.playArtist(artist: Artist) = library.playArtist(artist)

fun SidetrackViewModel.setFilter(filter: LibraryFilter) = library.setFilter(filter)

fun SidetrackViewModel.loadMoreLibrary() = library.loadMoreLibrary()

/**
 * Opening the Library: the category goes back to its first page, and the cache-first fetch
 * only runs when that category is missing or ageing.
 */
fun SidetrackViewModel.openLibrary(reopened: Boolean = false) = library.open(reopened = reopened)

/**
 * Warms the remaining library categories, one after another, once the Library is actually on
 * screen. Starting it at sign-in spent the requests on a screen the user might never open.
 */
fun SidetrackViewModel.warmLibrarySections() = library.loadSections()

fun SidetrackViewModel.retryLibrary() = library.retry()
