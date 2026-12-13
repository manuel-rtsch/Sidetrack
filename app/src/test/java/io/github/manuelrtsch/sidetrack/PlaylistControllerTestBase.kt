package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.MediaLibraryWriter
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import io.github.manuelrtsch.sidetrack.test.SilentMediaCatalog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope

/**
 * The shared harness for the playlist controller tests: the fixture tracks and playlists, the
 * cached-target builder, and the fake catalog and writer the controllers run against. The tests
 * themselves live in [PlaylistControllerTest].
 */
internal abstract class PlaylistControllerTestBase {
    protected val first = track("first")
    protected val second = track("second")
    protected val third = track("third")

    protected fun SidetrackUiState.playlistRow(id: String): Playlist = libraryPages.values
        .flatMap { it.items }
        .filterIsInstance<Playlist>()
        .first { it.id == id }

    /** A cached "target" playlist, the store holding it, and the writer the controller writes through. */
    protected class CachedTarget(
        val target: Playlist,
        val collection: Collection,
        val store: UiStateStore,
        val writer: FakeWriter,
        val controller: PlaylistController
    )

    /**
     * The "target" playlist holding [items], its page already in the cache, and the writer the
     * controller writes through. The library row carries the same count, so the tests can watch it
     * move with the page.
     */
    protected fun TestScope.cachedTarget(
        items: List<Track> = listOf(first),
        writer: FakeWriter = FakeWriter(),
        subtitle: String = "You"
    ): CachedTarget {
        val target = playlist("target", PlaylistActions.All).copy(trackCount = items.size)
        val cached = collection("target", items, PlaylistActions.All, subtitle)
        val store = store(
            collections = mapOf(target.key.encode() to cached),
            libraryPages = mapOf(LibraryFilter.Playlists to LibraryPage(listOf(target)))
        )
        return CachedTarget(
            target,
            cached,
            store,
            writer,
            controller(FakeCatalog(), store, this, writer = writer)
        )
    }

    protected fun store(
        collections: Map<String, Collection> = emptyMap(),
        libraryPages: Map<LibraryFilter, LibraryPage> = emptyMap()
    ) = UiStateStore(
        SidetrackUiState(signedIn = true, collections = collections, libraryPages = libraryPages)
    )

    protected fun controller(
        catalog: MediaCatalog,
        store: UiStateStore,
        scope: kotlinx.coroutines.CoroutineScope,
        writer: MediaLibraryWriter? = FakeWriter()
    ) = PlaylistController(
        store = store,
        catalog = catalog,
        writer = writer,
        capabilities = { ServiceCapabilities.All },
        onCreated = {},
        online = { true },
        scope = scope,
        tasks = TaskRegistry(store, scope)
    )

    protected fun track(id: String) = Track(
        id = id,
        title = id.replaceFirstChar { it.uppercase() },
        artist = "Artist",
        artistId = "artist",
        albumId = "album",
        artRes = 0,
        durationMs = 180_000L
    )

    protected fun playlist(id: String, actions: PlaylistActions) = Playlist(
        id = id,
        name = id.replaceFirstChar { it.uppercase() },
        owner = "You",
        ownerId = null,
        artRes = 0,
        tracks = emptyList(),
        actions = actions
    )

    protected fun collection(
        id: String,
        items: List<Track>,
        actions: PlaylistActions,
        subtitle: String = "You"
    ) = Collection(
        type = CollectionType.Playlist,
        id = id,
        title = id.replaceFirstChar { it.uppercase() },
        subtitle = subtitle,
        artRes = 0,
        items = items,
        playlistActions = actions
    )

    protected class FakeCatalog(private val playlistPages: Map<Int, List<Playlist>> = emptyMap()) :
        SilentMediaCatalog(ServiceCapabilities.All) {
        val requestedOffsets = mutableListOf<Int>()

        override suspend fun library(
            section: LibrarySection,
            offset: Int,
            limit: Int
        ): Page<LibraryEntry> {
            if (section != LibrarySection.Playlists) return Page()
            requestedOffsets += offset
            return Page(
                items = playlistPages[offset].orEmpty(),
                total = playlistPages.values.sumOf { it.size },
                hasMore = playlistPages.keys.any { it > offset }
            )
        }

        override suspend fun resolvePlaybackSource(item: MediaItem): PlaybackSource =
            PlaybackSource(id = item.key.encode(), uri = "")
    }

    protected class FakeWriter(
        val addIndex: Int = 3,
        /** What `playlistContains` answers; null keeps the plain "add anyway" behaviour. */
        val contains: Boolean? = null,
        /** Holds the write open so a test can press the same button again mid-flight. */
        val gate: CompletableDeferred<Unit>? = null
    ) : MediaLibraryWriter {
        var addCalls = 0
        var containsCalls = 0
        var containsPlaylist: MediaKey? = null
        var containsItem: MediaItem? = null
        var createCalls = 0
        var addedPlaylist: MediaKey? = null
        var addedItem: MediaItem? = null
        var removedCalls = 0
        var removedPlaylist: MediaKey? = null
        var removedItem: MediaItem? = null
        var removedIndex: Int? = null
        val removedIndexes = mutableListOf<Int?>()
        var createdName: String? = null
        var createdSeed: List<MediaKey>? = null
        var renamedCalls = 0
        var renamedPlaylist: MediaKey? = null
        var renamedName: String? = null
        var deletedCalls = 0
        var deletedPlaylist: MediaKey? = null

        override suspend fun isSaved(item: MediaKey): Boolean? = null
        override suspend fun isFollowed(artist: MediaKey): Boolean? = null
        override suspend fun setSaved(item: MediaKey, saved: Boolean) = Unit
        override suspend fun setFollowed(artist: MediaKey, followed: Boolean) = Unit

        override suspend fun playlistContains(playlist: MediaKey, item: MediaItem): Boolean? {
            containsCalls++
            containsPlaylist = playlist
            containsItem = item
            return contains
        }

        override suspend fun addToPlaylist(playlist: MediaKey, item: MediaItem): Int? {
            addCalls++
            gate?.await()
            addedPlaylist = playlist
            addedItem = item
            return addIndex
        }

        override suspend fun removeFromPlaylist(playlist: MediaKey, item: MediaItem, index: Int?) {
            removedCalls++
            removedPlaylist = playlist
            removedItem = item
            removedIndex = index
            removedIndexes += index
        }

        override suspend fun renamePlaylist(playlist: MediaKey, name: String): Boolean {
            renamedCalls++
            renamedPlaylist = playlist
            renamedName = name
            return true
        }

        override suspend fun deletePlaylist(playlist: MediaKey): Boolean {
            deletedCalls++
            deletedPlaylist = playlist
            return true
        }

        override suspend fun createPlaylist(name: String, seed: List<MediaKey>): Playlist {
            createCalls++
            createdName = name
            createdSeed = seed
            gate?.await()
            return Playlist(
                id = "created",
                name = name,
                owner = "You",
                ownerId = null,
                artRes = 0,
                tracks = emptyList(),
                actions = PlaylistActions.All
            )
        }
    }
}
