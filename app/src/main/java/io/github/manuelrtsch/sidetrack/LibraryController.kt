package io.github.manuelrtsch.sidetrack

import android.os.SystemClock
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope

/**
 * The library's face to the rest of the app: the play-from-page use cases, plus the seam the
 * screens and the ViewModel talk to. The paging itself lives in the collaborators it is built
 * from — [LibraryCategories] for the category previews and the open category, [CollectionPages]
 * for the collection pages, [ArtistPages] for the artist pages — each owning one area of the
 * library screen under the same rule set: the first page replaces, later pages append, a response
 * for a page the user left is dropped, and one failing page must not erase the others.
 */
internal class LibraryController(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val mediaKeys: MediaKeys,
    private val driver: PlaybackDriver,
    private val supportedFilters: () -> Set<LibraryFilter>,
    private val online: () -> Boolean,
    private val hints: SavedHints,
    private val notify: (UiText) -> Unit,
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    private val tasks: TaskRegistry,
    private val scope: CoroutineScope
) {

    private val categories: LibraryCategories =
        LibraryCategories(store, catalog, supportedFilters, online, now, tasks, scope)

    private val collections: CollectionPages =
        CollectionPages(store, catalog, mediaKeys, hints, online, tasks)

    private val artists: ArtistPages = ArtistPages(store, catalog, mediaKeys, hints, online, tasks)

    private fun catalogNotice(error: Exception): UiText = catalogNotice(error, online())

    /** Every page this controller can have in flight, for sign-out. */
    private fun isPage(key: TaskKey): Boolean = when (key) {
        is TaskKey.Library, is TaskKey.LibraryMore,
        is TaskKey.Collection, is TaskKey.CollectionMore,
        is TaskKey.Artist, is TaskKey.ArtistMore,
        is TaskKey.ArtistSongs, is TaskKey.ArtistSongsMore -> true

        else -> false
    }

    /** Drops the account's pages. Called when the user signs out. */
    fun reset() {
        categories.reset()
        tasks.cancelWhere(::isPage)
    }

    /**
     * Retries every page that failed for want of a connection. The network coming back is the
     * retry: leaving an artist on "Couldn't load" until the user finds the button makes a
     * recovered service look broken.
     */
    fun retryFailed() {
        store.value.artistErrors.keys.toList().forEach(artists::retryArtist)
        store.value.collectionErrors.keys.toList().forEach { key ->
            MediaKey.decode(key)?.let(collections::retryCollection)
        }
    }

    fun collection(type: CollectionType, id: String): Collection? = collections.collection(type, id)

    fun collection(key: MediaKey): Collection? = collections.collection(key)

    fun artist(id: String): Artist? = artists.artist(id)

    fun albumsBy(artist: Artist): List<Album> = artists.albumsBy(artist)

    fun topTracks(artist: Artist): List<Track> = artists.topTracks(artist)

    fun artistSongs(artist: Artist): List<Track> = artists.artistSongs(artist)

    fun ensureCollection(type: CollectionType, id: String) = collections.ensureCollection(type, id)

    fun ensureCollection(key: MediaKey) = collections.ensureCollection(key)

    fun openCollection(type: CollectionType, id: String, reopened: Boolean = false) =
        collections.openCollection(type, id, reopened)

    fun openCollection(key: MediaKey, reopened: Boolean = false) =
        collections.openCollection(key, reopened)

    fun retryCollection(type: CollectionType, id: String) = collections.retryCollection(type, id)

    fun retryCollection(key: MediaKey) = collections.retryCollection(key)

    fun loadMoreCollection(type: CollectionType, id: String) =
        collections.loadMoreCollection(type, id)

    fun loadMoreCollection(key: MediaKey) = collections.loadMoreCollection(key)

    fun loadMoreArtistAlbums(artist: Artist) = artists.loadMoreArtistAlbums(artist)

    fun loadMoreArtistTracks(artist: Artist) = artists.loadMoreArtistTracks(artist)

    fun openArtistSongs(artist: Artist, reopened: Boolean = false) =
        artists.openArtistSongs(artist, reopened)

    fun ensureArtistSongs(artist: Artist) = artists.ensureArtistSongs(artist)

    fun retryArtistSongs(artist: Artist) = artists.retryArtistSongs(artist)

    fun loadMoreArtistSongs(artist: Artist) = artists.loadMoreArtistSongs(artist)

    suspend fun loadAll(collection: Collection): Collection = collections.loadAll(collection)

    suspend fun loadAllArtistSongs(artist: Artist): List<Track> = artists.loadAllArtistSongs(artist)

    suspend fun loadAllArtistTracks(artist: Artist): List<Track> =
        artists.loadAllArtistTracks(artist)

    fun openArtist(id: String, reopened: Boolean = false) = artists.openArtist(id, reopened)

    fun ensureArtist(id: String) = artists.ensureArtist(id)

    fun retryArtist(id: String) = artists.retryArtist(id)

    fun setFilter(filter: LibraryFilter) = categories.setFilter(filter)

    fun open(filter: LibraryFilter = store.value.filter, reopened: Boolean = false) =
        categories.open(filter, reopened)

    fun ensure(filter: LibraryFilter = store.value.filter) = categories.ensure(filter)

    fun reload(filter: LibraryFilter) = categories.reload(filter)

    fun loadSections() = categories.loadSections()

    fun loadMoreLibrary() = categories.loadMoreLibrary()

    /** Revalidates the open category, for the error page's retry action. */
    fun retry() = categories.retry()

    /**
     * Plays [collection] from [index] in collection context. The page already on screen starts at
     * once and the pages behind "See more" grow the tail in the background, so a long playlist
     * opens on its first note instead of a spinner, and a page that cannot be loaded leaves the
     * tap playing rather than doing nothing.
     */
    fun playCollection(collection: Collection, index: Int) {
        // The page is the queue's origin, so its row in a library and its own play tile know the
        // audio came from here even after the user has navigated away and back.
        driver.play(collection.items, index, collection.key)
        // An unplayable row never became the context, so there is no queue to extend.
        if (store.value.current?.id != collection.items.getOrNull(index)?.id) return
        extendPlayedCollection(collection)
    }

    /**
     * Shuffle play on [collection]: the queue picks its first row, and the pages behind "See more"
     * grow the shuffled tail like any other start. The page owns the start, so the queue keeps the
     * page as its origin and its order as the backup — turning shuffle off returns the rest of the
     * list, not whatever played before.
     */
    fun playCollectionShuffled(collection: Collection) {
        driver.playShuffled(collection.items, collection.key)
        // The start is a random row, so the page's own key is what says the queue is this page's:
        // a page with nothing playable never adopted it.
        if (store.value.origin != collection.key) return
        extendPlayedCollection(collection)
    }

    /** Grows the tail of a page that has just started, page by page, without delaying playback. */
    private fun extendPlayedCollection(collection: Collection) {
        if (!collection.hasMore) return
        val key = mediaKeys.collection(collection.type, collection.id)
        // A second tap while the first load runs is already playing, and its completion extends
        // the same queue, so there is nothing to start. It is the same key as the footer's page:
        // both are fetching the rest of this collection, and one at a time is enough.
        val page = collection.items
        extendTail(TaskKey.CollectionMore(key), "extendPlayedCollection key=$key", page) {
            collections.loadAll(collection).items
        }
    }

    /**
     * Fetches the pages still behind a started queue's footer and grows the queue with them, once
     * they arrive. A failure only says what did not load: the queue keeps playing what it has.
     */
    private fun extendTail(
        taskKey: TaskKey,
        log: String,
        page: List<MediaItem>,
        fetch: suspend () -> List<MediaItem>
    ) {
        tasks.start(taskKey) {
            try {
                driver.extendCollection(page, fetch())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SidetrackDebug.log("viewModel.$log failed", e)
                store.update { it.say(UiText.of(R.string.notice_playing_loaded, catalogNotice(e))) }
            }
        }
    }

    /**
     * Plays the artist's whole top-tracks list, from the page that is already loaded. Pages still
     * behind "See more tracks" grow the tail once they arrive, so the queue still matches the
     * list the page shows instead of whichever page the user happened to have expanded.
     */
    fun playArtist(artist: Artist) {
        val id = artist.id
        val page = topTracks(artist)
        val hasMore = store.value.artistTrackHasMore[id] == true
        if (page.isEmpty()) {
            notify(UiText.of(R.string.library_no_top_tracks))
            return
        }
        driver.play(page, 0, artist.key)
        if (!hasMore) return
        extendTail(TaskKey.ArtistMore(id), "playArtist id=$id", page) {
            artists.loadAllArtistTracks(artist)
        }
    }

    /**
     * Plays the artist's catalogue from the "All songs" page, extending the tail with the pages
     * still behind Load more, so the queue matches the list the screen is showing.
     */
    fun playArtistSongs(artist: Artist) {
        val id = artist.id
        val page = artistSongs(artist)
        if (page.isEmpty()) {
            notify(UiText.of(R.string.library_no_songs_for_artist))
            return
        }
        driver.play(page, 0, artist.key)
        if (store.value.artistSongHasMore[id] != true) return
        extendTail(TaskKey.ArtistSongsMore(id), "playArtistSongs id=$id", page) {
            artists.loadAllArtistSongs(artist)
        }
    }
}
