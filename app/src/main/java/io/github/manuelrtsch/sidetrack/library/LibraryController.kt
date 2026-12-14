package io.github.manuelrtsch.sidetrack.library

import android.os.SystemClock
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.Page
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.catalogNotice
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.MediaKeys
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loadMorePage
import io.github.manuelrtsch.sidetrack.core.mediaRowKey
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.serverAddress
import io.github.manuelrtsch.sidetrack.library.LibraryOrderRepository
import io.github.manuelrtsch.sidetrack.library.LibraryOrderStore
import io.github.manuelrtsch.sidetrack.library.orderLibraryItems
import io.github.manuelrtsch.sidetrack.library.orderedItems
import io.github.manuelrtsch.sidetrack.playback.PlaybackDriver
import io.github.manuelrtsch.sidetrack.playlist.SavedHints
import io.github.manuelrtsch.sidetrack.section
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Paging for everything the library shows — category previews, open category, collection and
 * artist pages — under one rule set: the first page replaces, later pages append, a response for
 * a category the user left is dropped, and one failing category must not erase the others.
 */
internal class LibraryController(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val mediaKeys: MediaKeys,
    private val driver: PlaybackDriver,
    private val session: ServiceRuntime?,
    private val supportedFilters: () -> Set<LibraryFilter>,
    private val online: () -> Boolean,
    private val hints: SavedHints,
    private val orderStore: LibraryOrderStore,
    private val notify: (UiText) -> Unit,
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    private val tasks: TaskRegistry,
    private val scope: CoroutineScope
) {

    private var librarySectionsJob: Job? = null

    private val orders = LibraryOrderRepository(
        store = orderStore,
        service = { session?.service ?: ServiceId.Local },
        serverAddress = { session?.serverAddress }
    )

    init {
        // The order is loaded before the first library projection can paint.
        store.update { it.copy(libraryOrders = orders.forFilters()) }
    }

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
        librarySectionsJob?.cancel()
        tasks.cancelWhere(::isPage)
        // An order belongs to the account that made it; see LibraryOrderRepository.clearAll.
        orders.clearAll()
    }

    fun collection(type: CollectionType, id: String): Collection? =
        collection(mediaKeys.media(type, id))

    fun collection(key: MediaKey): Collection? = store.value.collections[key.encode()]

    fun artist(id: String): Artist? = store.value.artists[id]

    fun albumsBy(artist: Artist): List<Album> = store.value.artistAlbums[artist.id].orEmpty()

    fun topTracks(artist: Artist): List<Track> = store.value.artistTracks[artist.id].orEmpty()

    fun artistSongs(artist: Artist): List<Track> = store.value.artistSongs[artist.id].orEmpty()

    fun ensureCollection(type: CollectionType, id: String) =
        ensureCollection(mediaKeys.media(type, id))

    fun openCollection(type: CollectionType, id: String, reopened: Boolean = false) =
        openCollection(mediaKeys.media(type, id), reopened)

    fun retryCollection(type: CollectionType, id: String) =
        retryCollection(mediaKeys.media(type, id))

    fun loadMoreCollection(type: CollectionType, id: String) =
        loadMoreCollection(mediaKeys.media(type, id))

    /**
     * Opens a collection page on its first page, then fetches it if it was never opened. A playlist
     * paged deeper and left comes back as the batch of rows it opened with — unless this is a
     * return from the page above, where the rows it had are the rows its position points at.
     */
    fun openCollection(key: MediaKey, reopened: Boolean = false) {
        if (!reopened) {
            val cacheKey = key.encode()
            store.update {
                val collection = it.collections[cacheKey] ?: return@update it
                if (collection.items.size <= CATALOG_PAGE_SIZE) return@update it
                val firstPage = collection.copy(
                    items = collection.items.take(CATALOG_PAGE_SIZE),
                    hasMore = true
                )
                it.copy(collections = it.collections + (cacheKey to firstPage))
            }
        }
        ensureCollection(key)
    }

    fun ensureCollection(key: MediaKey) {
        val cacheKey = key.encode()
        val snapshot = store.value
        if (cacheKey in snapshot.collections) return
        tasks.start(TaskKey.Collection(cacheKey)) {
            try {
                val collection = catalog.collection(key, 0, CATALOG_PAGE_SIZE)
                val saved = if (collection == null) null else hints.savedCollection(key, cacheKey)
                store.update {
                    val keys = it.savedCollectionKeys.toMutableSet()
                    if (saved != null) {
                        if (saved) keys.add(cacheKey) else keys.remove(cacheKey)
                    }
                    it.copy(
                        collections = if (collection ==
                            null
                        ) {
                            it.collections
                        } else {
                            it.collections + (cacheKey to collection)
                        },
                        savedCollectionKeys = keys,
                        collectionErrors = it.collectionErrors - cacheKey
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SidetrackDebug.log("viewModel.ensureCollection key=$cacheKey failed", e)
                store.update {
                    it.copy(collectionErrors = it.collectionErrors + (cacheKey to catalogNotice(e)))
                }
            }
        }
    }

    fun retryCollection(key: MediaKey) {
        val cacheKey = key.encode()
        if (tasks.isRunning(TaskKey.Collection(cacheKey))) return
        store.update { it.copy(collectionErrors = it.collectionErrors - cacheKey) }
        ensureCollection(key)
    }

    fun loadMoreCollection(key: MediaKey) {
        val cacheKey = key.encode()
        val snapshot = store.value
        val collection = snapshot.collections[cacheKey] ?: return
        if (!collection.hasMore || tasks.isRunning(TaskKey.CollectionMore(cacheKey))) return
        tasks.start(TaskKey.CollectionMore(cacheKey)) {
            try {
                val next = catalog.collection(key, collection.items.size, CATALOG_PAGE_SIZE)
                store.update { state ->
                    val current = state.collections[cacheKey] ?: return@update state
                    // A page the catalog does not have is the end of the list; a page it could not
                    // deliver is not, and keeps its footer (see the catch below).
                    val page = if (next ==
                        null
                    ) {
                        current.copy(hasMore = false)
                    } else {
                        current.append(next)
                    }
                    state.copy(collections = state.collections + (cacheKey to page))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The rows and the footer stay: the failure becomes a notice and a retry row, so a
                // dropped page cannot hide the rest of the collection.
                val message = catalogNotice(e)
                tasks.fail(TaskKey.CollectionMore(cacheKey), message)
                store.update { it.say(message) }
            }
        }
    }

    fun loadMoreArtistAlbums(artist: Artist) = tasks.loadMorePage(
        store = store,
        taskKey = TaskKey.ArtistMore(artist.id),
        hasMore = store.value.artistAlbumHasMore[artist.id] == true,
        offset = store.value.artistAlbums[artist.id].orEmpty().size,
        fetch = { offset, limit -> catalog.albums(artist.key, offset, limit) },
        notice = ::catalogNotice,
        merge = { current, items, more ->
            current.copy(
                artistAlbums =
                    current.artistAlbums +
                        (
                            artist.id to
                                (current.artistAlbums[artist.id].orEmpty() + items).distinctBy {
                                    mediaRowKey(it)
                                }
                            ),
                artistAlbumHasMore = current.artistAlbumHasMore + (artist.id to more)
            )
        }
    )

    fun loadMoreArtistTracks(artist: Artist) = tasks.loadMorePage(
        store = store,
        taskKey = TaskKey.ArtistMore(artist.id),
        hasMore = store.value.artistTrackHasMore[artist.id] == true,
        offset = store.value.artistTracks[artist.id].orEmpty().size,
        fetch = { offset, limit -> catalog.topTracks(artist.key, offset, limit) },
        notice = ::catalogNotice,
        merge = { current, items, more ->
            current.copy(
                artistTracks =
                    current.artistTracks +
                        (
                            artist.id to
                                (current.artistTracks[artist.id].orEmpty() + items).distinctBy {
                                    mediaRowKey(it)
                                }
                            ),
                artistTrackHasMore = current.artistTrackHasMore + (artist.id to more)
            )
        }
    )

    /**
     * Opens the artist's "All songs" page on its first page: a catalogue paged deeper and left
     * comes back as the batch it opened with, like every other paged list here. A return keeps the
     * rows; see [open].
     */
    fun openArtistSongs(artist: Artist, reopened: Boolean = false) {
        val id = artist.id
        if (!reopened) {
            store.update {
                val songs = it.artistSongs[id] ?: return@update it
                if (songs.size <= CATALOG_PAGE_SIZE) return@update it
                it.copy(
                    artistSongs = it.artistSongs + (id to songs.take(CATALOG_PAGE_SIZE)),
                    artistSongHasMore = it.artistSongHasMore + (id to true)
                )
            }
        }
        ensureArtistSongs(artist)
    }

    fun ensureArtistSongs(artist: Artist) {
        val id = artist.id
        // Present means the page has answered, even with an empty list: retrying an empty catalogue
        // would ask the same question on every visit.
        if (id in store.value.artistSongs) return
        tasks.start(TaskKey.ArtistSongs(id)) {
            try {
                val page = catalog.artistSongs(artist.key, 0, CATALOG_PAGE_SIZE)
                store.update {
                    it.copy(
                        artistSongs =
                            it.artistSongs + (id to page.items.distinctBy { track -> track.id }),
                        artistSongHasMore = it.artistSongHasMore + (id to page.hasMore)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = catalogNotice(e)
                tasks.fail(TaskKey.ArtistSongs(id), message)
                store.update { it.say(message) }
            }
        }
    }

    fun retryArtistSongs(artist: Artist) {
        val id = artist.id
        store.update {
            it.copy(
                artistSongs = it.artistSongs - id,
                artistSongHasMore = it.artistSongHasMore - id
            )
        }
        ensureArtistSongs(artist)
    }

    fun loadMoreArtistSongs(artist: Artist) = tasks.loadMorePage(
        store = store,
        taskKey = TaskKey.ArtistSongsMore(artist.id),
        hasMore = store.value.artistSongHasMore[artist.id] == true,
        offset = store.value.artistSongs[artist.id].orEmpty().size,
        fetch = { offset, limit -> catalog.artistSongs(artist.key, offset, limit) },
        notice = ::catalogNotice,
        merge = { current, items, more ->
            current.copy(
                artistSongs =
                    current.artistSongs +
                        (
                            artist.id to
                                (current.artistSongs[artist.id].orEmpty() + items).distinctBy {
                                    mediaRowKey(it)
                                }
                            ),
                artistSongHasMore = current.artistSongHasMore + (artist.id to more)
            )
        }
    )

    suspend fun loadAll(collection: Collection): Collection {
        var current = collection
        while (current.hasMore) {
            val next =
                catalog.collection(
                    mediaKeys.media(current.type, current.id),
                    current.items.size,
                    CATALOG_PAGE_SIZE
                )
                    ?: break
            current = current.append(next)
            store.update {
                it.copy(
                    collections =
                        it.collections + (mediaKeys.collection(current.type, current.id) to current)
                )
            }
        }
        return current
    }

    /**
     * Opens an artist page on its first page: both the albums and the tracks list are cut back to
     * the batch they opened with, and both footers offer the rest again. A return from the page
     * above keeps them as they were; see [open].
     */
    fun openArtist(id: String, reopened: Boolean = false) {
        if (!reopened) {
            store.update {
                val albums = it.artistAlbums[id].orEmpty()
                val tracks = it.artistTracks[id].orEmpty()
                val moreAlbums = albums.size > CATALOG_PAGE_SIZE
                val moreTracks = tracks.size > CATALOG_PAGE_SIZE
                if (!moreAlbums && !moreTracks) {
                    it
                } else {
                    it.copy(
                        artistAlbums = if (moreAlbums) {
                            it.artistAlbums +
                                (id to albums.take(CATALOG_PAGE_SIZE))
                        } else {
                            it.artistAlbums
                        },
                        artistTracks = if (moreTracks) {
                            it.artistTracks +
                                (id to tracks.take(CATALOG_PAGE_SIZE))
                        } else {
                            it.artistTracks
                        },
                        artistAlbumHasMore = if (moreAlbums) {
                            it.artistAlbumHasMore + (id to true)
                        } else {
                            it.artistAlbumHasMore
                        },
                        artistTrackHasMore = if (moreTracks) {
                            it.artistTrackHasMore + (id to true)
                        } else {
                            it.artistTrackHasMore
                        }
                    )
                }
            }
        }
        ensureArtist(id)
    }

    fun ensureArtist(id: String) {
        val snapshot = store.value
        if (id in snapshot.artists) return
        tasks.start(TaskKey.Artist(id)) {
            try {
                val artist = catalog.artist(mediaKeys.artist(id))
                if (artist == null) return@start
                val albums = catalog.albums(artist.key, 0, CATALOG_PAGE_SIZE)
                val tracks = catalog.topTracks(artist.key, 0, CATALOG_PAGE_SIZE)
                val followedKey = artist.key.encode()
                val followed = hints.followedArtist(mediaKeys.artist(id), followedKey)
                store.update {
                    val ids = it.followedArtistIds.toMutableSet()
                    if (followed != null) {
                        if (followed) ids.add(followedKey) else ids.remove(followedKey)
                    }
                    it.copy(
                        artists = it.artists + (id to artist),
                        artistAlbums =
                            it.artistAlbums + (id to albums.items.distinctBy { album -> album.id }),
                        artistTracks =
                            it.artistTracks + (id to tracks.items.distinctBy { track -> track.id }),
                        artistAlbumHasMore = it.artistAlbumHasMore + (id to albums.hasMore),
                        artistTrackHasMore = it.artistTrackHasMore + (id to tracks.hasMore),
                        followedArtistIds = ids,
                        artistErrors = it.artistErrors - id
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SidetrackDebug.log("viewModel.ensureArtist id=$id failed", e)
                store.update {
                    it.copy(artistErrors = it.artistErrors + (id to catalogNotice(e)))
                }
            }
        }
    }

    /** Retries an artist that failed to load. */
    fun retryArtist(id: String) {
        if (tasks.isRunning(TaskKey.Artist(id))) return
        store.update { it.copy(artistErrors = it.artistErrors - id) }
        ensureArtist(id)
    }

    /**
     * Retries every page that failed for want of a connection. The network coming back is the
     * retry: leaving an artist on "Couldn't load" until the user finds the button makes a
     * recovered service look broken.
     */
    fun retryFailed() {
        store.value.artistErrors.keys.toList().forEach(::retryArtist)
        store.value.collectionErrors.keys.toList().forEach { key ->
            MediaKey.decode(key)?.let(::retryCollection)
        }
    }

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
        tasks.start(TaskKey.CollectionMore(key)) {
            try {
                driver.extendCollection(page, loadAll(collection).items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SidetrackDebug.log("viewModel.extendPlayedCollection key=$key failed", e)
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
        tasks.start(TaskKey.ArtistMore(id)) {
            try {
                driver.extendCollection(page, loadAllArtistTracks(artist))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SidetrackDebug.log("viewModel.playArtist id=$id failed", e)
                store.update { it.say(UiText.of(R.string.notice_playing_loaded, catalogNotice(e))) }
            }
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
        tasks.start(TaskKey.ArtistSongsMore(id)) {
            try {
                driver.extendCollection(page, loadAllArtistSongs(artist))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SidetrackDebug.log("viewModel.playArtistSongs id=$id failed", e)
                store.update { it.say(UiText.of(R.string.notice_playing_loaded, catalogNotice(e))) }
            }
        }
    }

    suspend fun loadAllArtistSongs(artist: Artist): List<Track> = drainArtistPages<Track>(
        items = artistSongs(artist),
        hasMore = store.value.artistSongHasMore[artist.id] == true,
        pageSize = CATALOG_PAGE_SIZE,
        fetch = { offset, limit -> catalog.artistSongs(artist.key, offset, limit) }
    ) { items, more ->
        store.update {
            it.copy(
                artistSongs = it.artistSongs + (artist.id to items),
                artistSongHasMore = it.artistSongHasMore + (artist.id to more)
            )
        }
    }

    suspend fun loadAllArtistTracks(artist: Artist): List<Track> = drainArtistPages<Track>(
        items = topTracks(artist),
        hasMore = store.value.artistTrackHasMore[artist.id] == true,
        pageSize = CATALOG_PAGE_SIZE,
        fetch = { offset, limit -> catalog.topTracks(artist.key, offset, limit) }
    ) { items, more ->
        store.update {
            it.copy(
                artistTracks = it.artistTracks + (artist.id to items),
                artistTrackHasMore = it.artistTrackHasMore + (artist.id to more)
            )
        }
    }

    /**
     * Every page still behind the artist's footer, folded in as they arrive so a queue that is
     * growing in the background also grows the list the screen is drawing.
     */
    private suspend fun <T : Any> drainArtistPages(
        items: List<T>,
        hasMore: Boolean,
        pageSize: Int,
        fetch: suspend (offset: Int, limit: Int) -> Page<T>,
        save: (List<T>, Boolean) -> Unit
    ): List<T> {
        var all = items
        var more = hasMore
        while (more) {
            val page = fetch(all.size, pageSize)
            all = (all + page.items).distinctBy { mediaRowKey(it) }
            more = page.hasMore
            save(all, more)
        }
        return all
    }

    /**
     * Shows [filter]. Its rows come from the cache when the category has been opened before, so
     * walking playlists → albums → playlists is a few keypresses and no request.
     */
    fun setFilter(filter: LibraryFilter) {
        // A category the service cannot fill is not a choice: the row disables it, and this guard
        // keeps a programmatic or restored selection from landing on an empty page.
        val supported =
            filter.takeIf { it in supportedFilters() } ?: supportedFilters().firstOrNull()
                ?: LibraryFilter.LikedSongs
        store.update { if (it.filter == supported) it else it.copy(filter = supported) }
        open(supported)
    }

    /**
     * Opens one category: back to its first page, then the cache-first fetch [ensure] describes.
     *
     * Entry is the one moment a list may shrink. A category paged deeper and then left is opened
     * again on the page it started with, rather than on however far the last visit scrolled, and
     * because the first page is cached this costs no request.
     */
    fun open(filter: LibraryFilter = store.value.filter, reopened: Boolean = false) {
        // A return is not an entry: the list keeps the pages the user loaded, because the reading
        // position the screen kept points at a row among them. Only an entry collapses.
        if (!reopened) {
            store.update {
                val page = it.libraryPages[filter] ?: return@update it
                if (!page.isExpanded) {
                    it
                } else {
                    it.copy(
                        libraryPages =
                            it.libraryPages + (filter to page.collapsed(CATALOG_PAGE_SIZE))
                    )
                }
            }
        }
        ensure(filter)
    }

    /**
     * Cache-first entry point for one category: fetches only an unknown, failed or ageing one, and
     * only ever revalidates behind a list that is already on screen. This is what opening the
     * Library calls, so coming back from a playlist paints instead of refetching.
     */
    fun ensure(filter: LibraryFilter = store.value.filter) {
        if (!store.value.signedIn) return
        if (tasks.isRunning(TaskKey.Library(filter))) return
        val page = store.value.libraryPages[filter]
        val fresh =
            page != null && page.error == null &&
                now() - page.fetchedAt < LIBRARY_CACHE_FRESH_FOR_MS
        // Background work leaves an expanded list alone: replacing it would renumber the rows the
        // user is standing on. Only an explicit refresh may replace one.
        if (fresh || page?.isExpanded == true) return
        fetch(filter)
    }

    /** Fetches [filter]'s first page regardless of its age, replacing whatever the cache held. */
    fun refresh(filter: LibraryFilter = store.value.filter) {
        if (!store.value.signedIn) return
        if (tasks.isRunning(TaskKey.Library(filter))) return
        fetch(filter)
    }

    /** Forgets [filter] so the next [ensure] fetches it again. */
    fun invalidate(filter: LibraryFilter) {
        store.update { it.copy(libraryPages = it.libraryPages - filter) }
    }

    /** Forgets [filter] and fetches it again, for a change the app itself just made. */
    fun reload(filter: LibraryFilter) {
        invalidate(filter)
        ensure(filter)
    }

    private fun fetch(filter: LibraryFilter) {
        val existing = store.value.libraryPages[filter]
        // An error left over from an earlier attempt is retired while the retry runs. A list that
        // already has rows keeps them, its place and its height: the screen only draws the record
        // for an empty page.
        store.update {
            it.copy(
                libraryPages = if (existing?.error != null) {
                    it.libraryPages + (filter to existing.copy(error = null))
                } else {
                    it.libraryPages
                }
            )
        }
        tasks.start(TaskKey.Library(filter)) { fetchPage(filter) }
    }

    /**
     * Fetches and stores one category's first page.
     *
     * Asked for one row beyond the page so an exactly-full first page still reports “no more”
     * when the catalog has no total, while only the page itself is kept. The result is written as
     * both a page and a section preview: the warm-up and an opened category share one request.
     */
    private suspend fun fetchPage(filter: LibraryFilter) {
        try {
            val page = catalog.library(filter.section(), 0, CATALOG_PAGE_SIZE + 1)
            val items = page.items.take(CATALOG_PAGE_SIZE)
            // Prefer the category total over the delivered rows: a catalog may drop an entry whose
            // metadata failed to load, and an item-based check would then hide the next page.
            val count = page.total ?: page.items.size
            val hasMore = page.hasMore || count > CATALOG_PAGE_SIZE
            val section = orderLibraryItems(items, orders.forFilter(filter))
            store.update {
                it.withLibrarySaved(filter, items).copy(
                    // Stored under its own category even when the user has moved on: that is the
                    // point of the cache, and it makes a fast round trip free.
                    libraryPages = it.libraryPages + (filter to LibraryPage(items, hasMore, now())),
                    librarySections = it.librarySections + (filter to section),
                    librarySectionHasMore = if (hasMore) {
                        it.librarySectionHasMore + filter
                    } else {
                        it.librarySectionHasMore - filter
                    }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SidetrackDebug.log("viewModel.loadLibrary filter=$filter failed", e)
            val message = catalogNotice(e)
            store.update {
                val cached = it.libraryPages[filter]?.items?.isNotEmpty() == true
                // A list the user can still read beats an error page: the failure becomes a
                // notice and the rows stay where they are.
                val next = it.copy(
                    libraryPages = if (cached) {
                        it.libraryPages
                    } else {
                        it.libraryPages +
                            (filter to LibraryPage(fetchedAt = now(), error = message))
                    }
                )
                if (cached) next.say(message) else next
            }
        }
    }

    /**
     * Brings one category's preview into the cache, or waits for the fetch that is already doing
     * it. Waiting on the shared [TaskKey.Library] is what keeps an opened Library from launching a
     * second first-page request while the warm-up is still on that category.
     */
    private suspend fun warm(filter: LibraryFilter) {
        val cached = store.value.libraryPages[filter]
        // Any settled page is already a preview; replacing it would collapse a list the user has
        // paged into, and `ensure` owns refresh once the category is open.
        if (cached != null && cached.error == null) {
            store.update {
                it.copy(
                    librarySections = it.librarySections + (
                        filter to
                            cached.orderedItems(orders.forFilter(filter)).take(CATALOG_PAGE_SIZE)
                        ),
                    librarySectionHasMore = if (cached.hasMore) {
                        it.librarySectionHasMore + filter
                    } else {
                        it.librarySectionHasMore - filter
                    }
                )
            }
            return
        }
        val started = tasks.start(TaskKey.Library(filter)) { fetchPage(filter) }
        // Null means an opened category already owns the key; either way its page is what the
        // preview needs, so wait for that same job instead of starting another request.
        (started ?: tasks.job(TaskKey.Library(filter)))?.join()
    }

    /**
     * Warms every library category once the Library is open, publishing each one as it arrives.
     * The open category goes first so entering the Library lands on the page the user is waiting
     * for, not at the end of a five-category queue.
     *
     * It is a cache warmer, not a page: a preview failure is stored on its category, where the
     * screen's own failed page reports it and the next open retries it.
     */
    fun loadSections() {
        if (!store.value.signedIn) return
        librarySectionsJob?.cancel()
        librarySectionsJob = scope.launch {
            val current = store.value.filter
            val order = (listOf(current) + supportedFilters()).distinct()
            for (filter in order) {
                ensureActive()
                warm(filter)
            }
        }
    }

    /** Pages the open category further, merging into its cached page set. */
    fun loadMoreLibrary() {
        val filter = store.value.filter
        val page = store.value.libraryPages[filter] ?: return
        tasks.loadMorePage(
            store = store,
            taskKey = TaskKey.LibraryMore(filter),
            // A page cannot extend a list whose first page has not arrived.
            hasMore = page.hasMore && !tasks.isRunning(TaskKey.Library(filter)),
            offset = page.items.size,
            fetch = { offset, limit -> catalog.library(filter.section(), offset, limit) },
            notice = ::catalogNotice,
            merge = { state, next, more ->
                val current = state.libraryPages[filter]
                if (current == null) {
                    state
                } else {
                    val merged = (current.items + next).distinctBy(::mediaRowKey)
                    state.withLibrarySaved(filter, merged).copy(
                        libraryPages = state.libraryPages + (
                            filter to
                                current.copy(
                                    items = merged,
                                    hasMore = more,
                                    visibleCount = merged.size
                                )
                            )
                    )
                }
            }
        )
    }

    /** Saves one category's draft order; the caller commits only on Done. */
    fun saveOrder(filter: LibraryFilter = store.value.filter, keys: List<String>) {
        orders.save(filter, keys)
        store.update { it.copy(libraryOrders = orders.forFilters()) }
    }

    /** Clears one category's saved order and returns the list to provider order. */
    fun resetOrder(filter: LibraryFilter = store.value.filter) {
        orders.clear(filter)
        store.update { it.copy(libraryOrders = orders.forFilters()) }
    }

    /** Reloads the active account's orders after a sign-in or server change. */
    fun reloadOrders() {
        store.update { it.copy(libraryOrders = orders.forFilters()) }
    }

    /** Revalidates the open category, for the error page's retry action. */
    fun retry() {
        refresh()
    }

    private fun Collection.append(next: Collection): Collection = copy(
        items = items + next.items,
        totalItems = next.totalItems,
        hasMore = next.hasMore
    )
}
