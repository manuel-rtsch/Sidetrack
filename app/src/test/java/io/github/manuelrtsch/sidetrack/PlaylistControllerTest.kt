package io.github.manuelrtsch.sidetrack

import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.NoticeKind
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.delete
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.MediaLibraryWriter
import io.github.manuelrtsch.sidetrack.library.LibraryPage
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import io.github.manuelrtsch.sidetrack.playlist.PlaylistAddResult
import io.github.manuelrtsch.sidetrack.playlist.PlaylistController
import io.github.manuelrtsch.sidetrack.playlist.PlaylistEdits
import io.github.manuelrtsch.sidetrack.playlist.PlaylistRemoval
import io.github.manuelrtsch.sidetrack.test.SilentMediaCatalog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistControllerTest {

    private val first = track("first")
    private val second = track("second")
    private val third = track("third")

    @Test
    fun `picker keeps only playlists that accept items`() = runTest {
        val editable = playlist("editable", PlaylistActions.All)
        val readOnly = playlist("readonly", PlaylistActions.None)
        val catalog = FakeCatalog(playlistPages = mapOf(0 to listOf(readOnly, editable)))
        val store = store()
        val controller = controller(catalog, store, this)

        controller.ensureChoices()
        advanceUntilIdle()

        assertEquals(listOf(editable), store.value.playlistChoices)
        assertTrue(store.value.playlistChoicesLoaded)
    }

    @Test
    fun `picker pages by catalog rows even when a page has no editable playlist`() = runTest {
        val readOnly = playlist("readonly", PlaylistActions.None)
        val editable = playlist("editable", PlaylistActions.All)
        val secondEditable = playlist("later", PlaylistActions.All)
        val catalog = FakeCatalog(
            playlistPages = mapOf(
                0 to listOf(readOnly, editable),
                2 to listOf(secondEditable)
            )
        )
        val store = store()
        val controller = controller(catalog, store, this)

        controller.ensureChoices()
        advanceUntilIdle()
        assertEquals(listOf(editable), store.value.playlistChoices)
        assertEquals(listOf(0), catalog.requestedOffsets)

        controller.loadMoreChoices()
        advanceUntilIdle()

        assertEquals(listOf(0, 2), catalog.requestedOffsets)
        assertEquals(listOf(editable, secondEditable), store.value.playlistChoices)
    }

    @Test
    fun `the picker reopens on its first page`() = runTest {
        val firstPage = (1..CATALOG_PAGE_SIZE).map { playlist("p$it", PlaylistActions.All) }
        val secondPage = (CATALOG_PAGE_SIZE + 1..CATALOG_PAGE_SIZE + 5).map {
            playlist("p$it", PlaylistActions.All)
        }
        val catalog = FakeCatalog(
            playlistPages = mapOf(0 to firstPage, CATALOG_PAGE_SIZE to secondPage)
        )
        val store = store()
        val controller = controller(catalog, store, this)

        controller.ensureChoices()
        advanceUntilIdle()
        controller.loadMoreChoices()
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE + 5, store.value.playlistChoices.size)

        controller.openChoices()
        advanceUntilIdle()

        // The picker's cursor counts catalog rows, so an expanded list is refetched from the top
        // rather than truncated: it opens on one page, with the rest offered again.
        assertEquals(CATALOG_PAGE_SIZE, store.value.playlistChoices.size)
        assertEquals(listOf(0, CATALOG_PAGE_SIZE, 0), catalog.requestedOffsets)
    }

    @Test
    fun `add reports the index and invalidates the target collection`() = runTest {
        val cached = cachedTarget(writer = FakeWriter(addIndex = 7))
        val target = cached.target
        val cacheKey = target.key.encode()

        val result = cached.controller.add(target, second)

        assertEquals(PlaylistAddResult.Added(7), result)
        assertEquals(target.key, cached.writer.addedPlaylist)
        assertEquals(second, cached.writer.addedItem)
        assertTrue(cacheKey !in cached.store.value.collections)
        assertEquals(2, cached.store.value.playlistRow("target").trackCount)
        assertEquals(UiText.of(R.string.notice_added_track_to_playlist), cached.store.value.notice)
        assertEquals(NoticeKind.Success, cached.store.value.noticeKind)
        // A landed add marks the membership, so the picker never offers the same duplicate again.
        assertTrue(second.key.encode() in cached.store.value.playlistMembership.orEmpty())
    }

    @Test
    fun `an add from the editor patches the open page and keeps its draft`() = runTest {
        val cached = cachedTarget(items = listOf(first), writer = FakeWriter(addIndex = 1))
        val cacheKey = cached.collection.key.encode()

        val result = cached.controller.add(cached.collection, second)

        assertEquals(PlaylistAddResult.Added(1), result)
        assertEquals(listOf(first, second), cached.store.value.collections[cacheKey]?.items)
        assertEquals(2, cached.store.value.collections[cacheKey]?.totalItems)
        assertEquals(2, cached.store.value.playlistRow("target").trackCount)
    }

    @Test
    fun `an add to a playlist that already holds the track writes nothing`() = runTest {
        val target = playlist("target", PlaylistActions.All)
        val writer = FakeWriter(contains = true)
        val state = store()
        val controller = controller(FakeCatalog(), state, this, writer = writer)

        val result = controller.add(target, second)

        assertEquals(PlaylistAddResult.AlreadyPresent, result)
        assertEquals(target.key, writer.containsPlaylist)
        assertEquals(second, writer.containsItem)
        assertEquals(0, writer.addCalls)
        // The row earns its checkmark from the mark, not from this visit's added map.
        assertTrue(
            target.key.encode() in state.value.playlistMembership[second.key.encode()].orEmpty()
        )
    }

    @Test
    fun `a membership check that cannot answer falls through to the add`() = runTest {
        val target = playlist("target", PlaylistActions.All)
        val writer = FakeWriter(contains = null)
        val controller = controller(FakeCatalog(), store(), this, writer = writer)

        val result = controller.add(target, second)

        assertEquals(PlaylistAddResult.Added(3), result)
        assertEquals(1, writer.containsCalls)
        assertEquals(1, writer.addCalls)
    }

    @Test
    fun `undoAdd removes the added index and returns the count`() = runTest {
        val cached = cachedTarget(listOf(first, second))
        val target = cached.target
        val cacheKey = target.key.encode()

        assertTrue(cached.controller.undoAdd(target, second, 1))

        val updated = cached.store.value.collections.getValue(cacheKey)
        assertEquals(listOf(first), updated.items)
        assertEquals(1, updated.totalItems)
        assertEquals(1, cached.store.value.playlistRow("target").trackCount)
        assertEquals(target.key, cached.writer.removedPlaylist)
        assertEquals(second, cached.writer.removedItem)
        assertEquals(1, cached.writer.removedIndex)
    }

    @Test
    fun `remove drops exactly the acted-on occurrence from the cached page`() = runTest {
        val cached = cachedTarget(listOf(first, second, third))
        val target = cached.target
        val cacheKey = target.key.encode()

        cached.controller.remove(cached.collection, second, 1)
        advanceUntilIdle()

        val updated = cached.store.value.collections.getValue(cacheKey)
        assertEquals(listOf(first, third), updated.items)
        assertEquals(2, updated.totalItems)
        assertEquals(2, cached.store.value.playlistRow("target").trackCount)
        assertEquals(target.key, cached.writer.removedPlaylist)
        assertEquals(second, cached.writer.removedItem)
        assertEquals(1, cached.writer.removedIndex)
    }

    @Test
    fun `a removal patches the count the playlist page holds`() = runTest {
        val cached = cachedTarget(listOf(first, second, third))
        val cacheKey = cached.collection.key.encode()

        cached.controller.remove(cached.collection, second, 1)
        advanceUntilIdle()

        // The page's count drives the header's plural, so dropping a row without patching it left
        // the header reading one track too many until a reload.
        assertEquals(2, cached.store.value.collections.getValue(cacheKey).totalItems)
    }

    @Test
    fun `the editor's removals patch the count the playlist page holds`() = runTest {
        val cached = cachedTarget(listOf(first, second, third))
        val cacheKey = cached.collection.key.encode()

        assertTrue(
            cached.controller.saveEdits(
                cached.collection,
                PlaylistEdits("Chill", listOf(PlaylistRemoval(first, 0), PlaylistRemoval(third, 2)))
            )
        )

        assertEquals(1, cached.store.value.collections.getValue(cacheKey).totalItems)
    }

    @Test
    fun `a removal leaves the subtitle to the provider`() = runTest {
        val cached = cachedTarget(listOf(first, second), subtitle = "You")
        val cacheKey = cached.collection.key.encode()

        cached.controller.remove(cached.collection, first, 0)
        advanceUntilIdle()

        // Jellyfin, Plex, Subsonic and the device library name the owner alone.
        assertEquals("You", cached.store.value.collections.getValue(cacheKey).subtitle)
    }

    @Test
    fun `save edits writes from the end and drops exactly the staged rows`() = runTest {
        val cached = cachedTarget(listOf(first, second, third))
        val target = cached.target
        val cacheKey = target.key.encode()

        assertTrue(
            cached.controller.saveEdits(
                cached.collection,
                PlaylistEdits(
                    "New name",
                    listOf(PlaylistRemoval(first, 0), PlaylistRemoval(third, 2))
                )
            )
        )

        // Descending order keeps every index naming the occurrence it named in the draft.
        assertEquals(listOf(2, 0), cached.writer.removedIndexes)
        assertEquals(target.key, cached.writer.renamedPlaylist)
        assertEquals("New name", cached.writer.renamedName)
        val updated = cached.store.value.collections.getValue(cacheKey)
        assertEquals(listOf(second), updated.items)
        assertEquals(1, updated.totalItems)
        assertEquals("New name", updated.title)
        assertEquals(1, cached.store.value.playlistRow("target").trackCount)
    }

    @Test
    fun `save edits refuses a read-only playlist without touching the writer`() = runTest {
        val readOnly = collection("readonly", listOf(first, second), PlaylistActions.None)
        val writer = FakeWriter()
        val controller = controller(FakeCatalog(), store(), this, writer = writer)

        assertEquals(
            false,
            controller.saveEdits(
                readOnly,
                PlaylistEdits("New name", listOf(PlaylistRemoval(first, 0)))
            )
        )
        assertEquals(0, writer.renamedCalls)
        assertEquals(0, writer.removedCalls)
    }

    @Test
    fun `create forwards the trimmed name and the seed in order`() = runTest {
        val writer = FakeWriter()
        val controller = controller(FakeCatalog(), store(), this, writer = writer)

        controller.create("  Trip  ", listOf(first.key, second.key))

        assertEquals("Trip", writer.createdName)
        assertEquals(listOf(first.key, second.key), writer.createdSeed)
    }

    @Test
    fun `read-only playlists are never written`() = runTest {
        val readOnly = playlist("readonly", PlaylistActions.None)
        val writer = FakeWriter()
        val controller = controller(FakeCatalog(), store(), this, writer = writer)

        assertEquals(PlaylistAddResult.Failed, controller.add(readOnly, first))
        assertEquals(0, writer.addCalls)
    }

    @Test
    fun `rename patches the cached page and every cached row`() = runTest {
        val cached = cachedTarget()
        val target = cached.target
        val cacheKey = target.key.encode()

        assertTrue(cached.controller.rename(cached.collection, "  New name  "))

        assertEquals(target.key, cached.writer.renamedPlaylist)
        assertEquals("New name", cached.writer.renamedName)
        assertEquals("New name", cached.store.value.collections.getValue(cacheKey).title)
        assertEquals("New name", cached.store.value.playlistRow("target").name)
        assertEquals(UiText.of(R.string.notice_renamed_playlist), cached.store.value.notice)
        assertEquals(NoticeKind.Success, cached.store.value.noticeKind)
    }

    @Test
    fun `read-only playlists are never renamed or deleted`() = runTest {
        val readOnly = collection("readonly", listOf(first), PlaylistActions.None)
        val writer = FakeWriter()
        val controller = controller(FakeCatalog(), store(), this, writer = writer)

        assertEquals(false, controller.rename(readOnly, "Nope"))
        assertEquals(false, controller.delete(readOnly))
        assertEquals(0, writer.renamedCalls)
        assertEquals(0, writer.deletedCalls)
    }

    @Test
    fun `delete drops the page and the row only after the service confirms`() = runTest {
        val cached = cachedTarget()
        val target = cached.target
        val cacheKey = target.key.encode()

        assertTrue(cached.controller.delete(cached.collection))

        assertEquals(target.key, cached.writer.deletedPlaylist)
        assertTrue(cacheKey !in cached.store.value.collections)
        assertTrue(
            cached.store.value.libraryPages.getValue(LibraryFilter.Playlists).items.isEmpty()
        )
        assertEquals(UiText.of(R.string.notice_deleted_playlist), cached.store.value.notice)
        assertEquals(NoticeKind.Success, cached.store.value.noticeKind)
    }

    @Test
    fun `a second create is refused while the first is in flight`() = runTest {
        val writer = FakeWriter(gate = CompletableDeferred())
        val controller = controller(FakeCatalog(), store(), this, writer = writer)

        var created: Playlist? = null
        val first = launch { created = controller.create("Sunday") }
        runCurrent()
        assertEquals("Sunday", writer.createdName)

        // The button is still on screen and still pressable; the write itself is the guard, so a
        // second playlist cannot be created from two taps on the same press.
        assertNull(controller.create("Sunday"))
        assertEquals(1, writer.createCalls)

        (writer.gate as CompletableDeferred<Unit>).complete(Unit)
        first.join()
        assertEquals("Sunday", created?.name)
    }

    @Test
    fun `a second add to the same playlist is refused while the first is in flight`() = runTest {
        val target = playlist("target", PlaylistActions.All)
        val writer = FakeWriter(gate = CompletableDeferred())
        val controller = controller(FakeCatalog(), store(), this, writer = writer)

        var added: PlaylistAddResult? = null
        val first = launch { added = controller.add(target, second) }
        runCurrent()
        assertEquals(1, writer.addCalls)

        assertEquals(PlaylistAddResult.Failed, controller.add(target, third))
        assertEquals(1, writer.addCalls)

        (writer.gate as CompletableDeferred<Unit>).complete(Unit)
        first.join()
        assertEquals(PlaylistAddResult.Added(3), added)
    }

    private fun SidetrackUiState.playlistRow(id: String): Playlist = libraryPages.values
        .flatMap { it.items }
        .filterIsInstance<Playlist>()
        .first { it.id == id }

    /** A cached "target" playlist, the store holding it, and the writer the controller writes through. */
    private class CachedTarget(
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
    private fun TestScope.cachedTarget(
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

    private fun store(
        collections: Map<String, Collection> = emptyMap(),
        libraryPages: Map<LibraryFilter, LibraryPage> = emptyMap()
    ) = UiStateStore(
        SidetrackUiState(signedIn = true, collections = collections, libraryPages = libraryPages)
    )

    private fun controller(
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

    private fun track(id: String) = Track(
        id = id,
        title = id.replaceFirstChar { it.uppercase() },
        artist = "Artist",
        artistId = "artist",
        albumId = "album",
        artRes = 0,
        durationMs = 180_000L
    )

    private fun playlist(id: String, actions: PlaylistActions) = Playlist(
        id = id,
        name = id.replaceFirstChar { it.uppercase() },
        owner = "You",
        ownerId = null,
        artRes = 0,
        tracks = emptyList(),
        actions = actions
    )

    private fun collection(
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

    private class FakeCatalog(private val playlistPages: Map<Int, List<Playlist>> = emptyMap()) :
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

    private class FakeWriter(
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
