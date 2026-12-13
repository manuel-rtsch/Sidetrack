package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import kotlinx.coroutines.CancellationException

/**
 * Paging for the artist pages — the header, the albums, the top tracks, the "All songs" list — and
 * the drains that fold the pages behind a footer into one list. The rules match the rest of the
 * library: the first page replaces, later pages append, and a failing page keeps the rows it has.
 */
internal class ArtistPages(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val mediaKeys: MediaKeys,
    private val hints: SavedHints,
    private val online: () -> Boolean,
    private val tasks: TaskRegistry
) {

    private fun catalogNotice(error: Exception): UiText = catalogNotice(error, online())

    fun artist(id: String): Artist? = store.value.artists[id]

    fun albumsBy(artist: Artist): List<Album> = store.value.artistAlbums[artist.id].orEmpty()

    fun topTracks(artist: Artist): List<Track> = store.value.artistTracks[artist.id].orEmpty()

    fun artistSongs(artist: Artist): List<Track> = store.value.artistSongs[artist.id].orEmpty()

    /**
     * Appends a fetched page to the keyed list it extends, dropping rows the list already holds:
     * a page can repeat an item across a refresh, and the row must only appear once.
     */
    private fun <T : LibraryEntry> mergePage(
        pages: Map<String, List<T>>,
        key: String,
        items: List<T>
    ): Map<String, List<T>> =
        pages + (key to ((pages[key].orEmpty() + items).distinctBy { mediaRowKey(it) }))

    fun loadMoreArtistAlbums(artist: Artist) = tasks.loadMorePage(
        store = store,
        taskKey = TaskKey.ArtistMore(artist.id),
        hasMore = store.value.artistAlbumHasMore[artist.id] == true,
        offset = store.value.artistAlbums[artist.id].orEmpty().size,
        fetch = { offset, limit -> catalog.albums(artist.key, offset, limit) },
        notice = ::catalogNotice,
        merge = { current, items, more ->
            current.copy(
                artistAlbums = mergePage<Album>(current.artistAlbums, artist.id, items),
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
                artistTracks = mergePage<Track>(current.artistTracks, artist.id, items),
                artistTrackHasMore = current.artistTrackHasMore + (artist.id to more)
            )
        }
    )

    /**
     * Opens the artist's "All songs" page on its first page: a catalogue paged deeper and left
     * comes back as the batch it opened with, like every other paged list here. A return from the
     * page above keeps the rows; only an entry collapses.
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
                artistSongs = mergePage<Track>(current.artistSongs, artist.id, items),
                artistSongHasMore = current.artistSongHasMore + (artist.id to more)
            )
        }
    )

    /**
     * Opens an artist page on its first page: both the albums and the tracks list are cut back to
     * the batch they opened with, and both footers offer the rest again. A return from the page
     * above keeps them as they were; only an entry collapses.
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
}
