package io.github.manuelrtsch.sidetrack

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.SidetrackViewModel
import io.github.manuelrtsch.sidetrack.app.rememberReopened
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.data.SpotifyCatalog
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.test.RecordingServiceRuntime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Entering a list puts it back on its first page; returning to it does not.
 *
 * A list that was paged deeper and then left used to reopen at whatever length the last visit
 * reached: the Library kept the rows of a category scrolled far down, a playlist kept every page
 * the user had asked for, and a search result set kept every scope's extra pages. Entry is the one
 * moment a list may shrink, and it costs nothing: the first page is already cached, so the collapse
 * makes no request, and the next "Load more" asks for the page after the first batch.
 *
 * A return is not an entry. Each screen keeps the row it was left on, and that row lives in the
 * pages the entry would have deleted, so a reopened list keeps its length and its place; the
 * screen's own saveable state is what tells the two apart (see `rememberReopened`).
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ListPagingResetTest {
    private val dispatcher = StandardTestDispatcher()
    private val viewModels = mutableListOf<SidetrackViewModel>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        viewModels.clear()
        Dispatchers.resetMain()
    }

    @Test fun `library reopens on its first page without refetching it`() = runTest(dispatcher) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)

        vm.openLibrary()
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.libraryItems.size)

        vm.loadMoreLibrary()
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.libraryItems.size)

        // Read the request count around the re-entry rather than from the start: only the
        // re-entry's own requests are what this test is about.
        val fetched = catalog.libraryOffsets.size
        vm.openLibrary()
        advanceUntilIdle()

        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.libraryItems.size)
        assertTrue(vm.state.value.libraryHasMore)
        assertEquals(fetched, catalog.libraryOffsets.size)

        vm.loadMoreLibrary()
        advanceUntilIdle()

        assertEquals(fetched + 1, catalog.libraryOffsets.size)
        // The source kept both pages, so the next request starts after everything already loaded.
        assertEquals(CATALOG_PAGE_SIZE * 2, catalog.libraryOffsets.last())
        assertEquals(CATALOG_PAGE_SIZE * 2 + 5, vm.state.value.libraryItems.size)
    }

    @Test fun `a collection reopens on its first page without refetching it`() = runTest(
        dispatcher
    ) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)
        val type = CollectionType.Playlist
        val id = "long"

        vm.openCollection(type, id)
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE, vm.collection(type, id)!!.items.size)

        vm.loadMoreCollection(type, id)
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.collection(type, id)!!.items.size)

        vm.openCollection(type, id)
        advanceUntilIdle()

        assertEquals(CATALOG_PAGE_SIZE, vm.collection(type, id)!!.items.size)
        assertTrue(vm.collection(type, id)!!.hasMore)
        assertEquals(listOf(0, CATALOG_PAGE_SIZE), catalog.collectionOffsets)
    }

    @Test fun `an artist reopens with both lists on their first page`() = runTest(dispatcher) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)
        val id = PagingCatalog.ARTIST_ID

        vm.openArtist(id)
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.artistAlbums[id]!!.size)
        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.artistTracks[id]!!.size)

        // The two lists share one in-flight guard, so a footer is pressed, settles, then the other.
        vm.loadMoreArtistAlbums(vm.artist(id)!!)
        advanceUntilIdle()
        vm.loadMoreArtistTracks(vm.artist(id)!!)
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.artistAlbums[id]!!.size)
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.artistTracks[id]!!.size)

        vm.openArtist(id)
        advanceUntilIdle()

        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.artistAlbums[id]!!.size)
        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.artistTracks[id]!!.size)
        assertEquals(true, vm.state.value.artistAlbumHasMore[id])
        assertEquals(true, vm.state.value.artistTrackHasMore[id])
        // One fetch for the artist page, one per "Load more": re-entry adds none.
        assertEquals(listOf(0, CATALOG_PAGE_SIZE), catalog.albumOffsets)
        assertEquals(listOf(0, CATALOG_PAGE_SIZE), catalog.topTrackOffsets)
    }

    @Test fun `search results reopen on their first page`() = runTest(dispatcher) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)

        vm.submitSearch(PagingCatalog.QUERY)
        advanceUntilIdle()
        val scope = SearchScope.Tracks
        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.searchPagesForQuery[scope]!!.items.size)

        vm.loadMoreSearch(scope)
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.searchPagesForQuery[scope]!!.items.size)

        vm.openSearchResults()
        advanceUntilIdle()

        // The source keeps both pages; entry only shortens what the list draws from it.
        val page = vm.state.value.searchPagesForQuery[scope]!!
        assertEquals(CATALOG_PAGE_SIZE, page.visibleItems.size)
        assertEquals(CATALOG_PAGE_SIZE * 2, page.items.size)
        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.searchResults.tracks.size)
        assertTrue(scope in vm.state.value.searchHasMore)
        // The first request is the open category; the second is every other category at once.
        assertEquals(listOf(0, 0, CATALOG_PAGE_SIZE), catalog.searchOffsets)
    }

    @Test fun `the library warm-up shares one request with an opened category`() = runTest(
        dispatcher
    ) {
        val likedGate = CompletableDeferred<Unit>()
        val playlistsGate = CompletableDeferred<Unit>()
        val catalog = GatedLibraryCatalog(
            mapOf(
                LibraryFilter.LikedSongs to likedGate,
                LibraryFilter.Playlists to playlistsGate
            )
        )
        val vm = viewModel(catalog)

        // The category opens before the warm-up gets to it, and is still in flight. Asking again
        // must join that request, not launch a second first page for the same category.
        vm.openLibrary()
        runCurrent()
        vm.warmLibrarySections()
        runCurrent()
        vm.openLibrary()
        runCurrent()
        assertEquals(1, catalog.calls.count { it == (LibraryFilter.LikedSongs to 0) })

        likedGate.complete(Unit)
        runCurrent()

        // Each category is published as it arrives, not in one write at the end of the sweep.
        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.libraryItems.size)
        assertNull(vm.state.value.libraryPages[LibraryFilter.Playlists])

        playlistsGate.complete(Unit)
        advanceUntilIdle()

        for (filter in vm.supportedFilters) {
            assertEquals("first page for $filter", 1, catalog.calls.count { it == (filter to 0) })
        }
    }

    /**
     * The warm-up is a cache warmer, not a page. A category it fails is stored on its own page,
     * and the Library draws that as a failed page with its own retry row; putting the same message
     * in the prompt bar said it twice at once -- once under the status vinyl, once over the action
     * bar -- and left the second copy on screen after the network came back.
     */
    @Test fun `a failed warm-up stays on its category and does not reach the prompt bar`() =
        runTest(dispatcher) {
            val catalog = WarmUpFailureCatalog(failing = LibraryFilter.LikedSongs)
            val vm = viewModel(catalog, online = false)

            vm.openLibrary()
            advanceUntilIdle()
            vm.warmLibrarySections()
            advanceUntilIdle()

            // The failure is on the category it happened on, where LibraryScreen renders LoadSurface.
            assertTrue(
                "the first page was attempted",
                (LibraryFilter.LikedSongs to 0) in catalog.calls
            )
            assertNotNull(
                "the failed page keeps its error",
                vm.state.value.libraryPages[LibraryFilter.LikedSongs]?.error
            )
            // A warm-up never raises the prompt bar: the failed page already reports its own failure,
            // and a second copy of it sat in the bar for as long as the network stayed down.
            assertNull(vm.state.value.notice)
        }

    @Test fun `a prefetched collection opens from cache`() = runTest(dispatcher) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)
        val album =
            Album("prefetched", "Album", "Ada", PagingCatalog.ARTIST_ID, 2024, 0, emptyList())

        vm.prefetch(album)
        advanceUntilIdle()
        assertEquals(listOf(0), catalog.collectionOffsets)

        vm.openCollection(album.key)
        advanceUntilIdle()

        // The row's focus had already paid for the page; opening it adds no request.
        assertEquals(listOf(0), catalog.collectionOffsets)
        assertEquals(CATALOG_PAGE_SIZE, vm.collection(album.key)!!.items.size)
    }

    @Test fun `a library return keeps the pages the list had`() = runTest(dispatcher) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)

        vm.openLibrary()
        advanceUntilIdle()
        vm.loadMoreLibrary()
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.libraryItems.size)
        val fetched = catalog.libraryOffsets.size

        vm.openLibrary(reopened = true)
        advanceUntilIdle()

        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.libraryItems.size)
        assertEquals(fetched, catalog.libraryOffsets.size)
    }

    @Test fun `a collection return keeps the pages the list had`() = runTest(dispatcher) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)
        val type = CollectionType.Playlist
        val id = "long"

        vm.openCollection(type, id)
        advanceUntilIdle()
        vm.loadMoreCollection(type, id)
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.collection(type, id)!!.items.size)
        val fetched = catalog.collectionOffsets.size

        vm.openCollection(type, id, reopened = true)
        advanceUntilIdle()

        assertEquals(CATALOG_PAGE_SIZE * 2, vm.collection(type, id)!!.items.size)
        assertEquals(fetched, catalog.collectionOffsets.size)
    }

    @Test fun `an artist return keeps both lists`() = runTest(dispatcher) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)
        val id = PagingCatalog.ARTIST_ID

        vm.openArtist(id)
        advanceUntilIdle()
        vm.loadMoreArtistAlbums(vm.artist(id)!!)
        advanceUntilIdle()
        vm.loadMoreArtistTracks(vm.artist(id)!!)
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.artistAlbums[id]!!.size)

        vm.openArtist(id, reopened = true)
        advanceUntilIdle()

        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.artistAlbums[id]!!.size)
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.artistTracks[id]!!.size)
    }

    @Test fun `an all-songs return keeps the pages the list had`() = runTest(dispatcher) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)
        val id = PagingCatalog.ARTIST_ID

        vm.openArtist(id)
        advanceUntilIdle()
        val artist = vm.artist(id)!!

        vm.openArtistSongs(artist)
        advanceUntilIdle()
        vm.loadMoreArtistSongs(artist)
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.artistSongs[artist.id]!!.size)

        vm.openArtistSongs(artist, reopened = true)
        advanceUntilIdle()

        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.artistSongs[artist.id]!!.size)
    }

    @Test fun `a results return keeps the pages the list had`() = runTest(dispatcher) {
        val catalog = PagingCatalog()
        val vm = viewModel(catalog)

        vm.submitSearch(PagingCatalog.QUERY)
        advanceUntilIdle()
        val scope = SearchScope.Tracks
        vm.loadMoreSearch(scope)
        advanceUntilIdle()
        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.searchPagesForQuery[scope]!!.items.size)
        val fetched = catalog.searchOffsets.size

        vm.openSearchResults(reopened = true)
        advanceUntilIdle()

        assertEquals(CATALOG_PAGE_SIZE * 2, vm.state.value.searchPagesForQuery[scope]!!.items.size)
        assertEquals(fetched, catalog.searchOffsets.size)
    }

    private fun viewModel(catalog: SpotifyCatalog, online: Boolean = true): SidetrackViewModel =
        SidetrackViewModel(
            SpotifyMediaCatalog(catalog),
            // The runtime only carries the signed-in flag the library and search entries check; the
            // catalog above is what answers, so the fixture decides every page.
            session = OfflineToggleRuntime(signedInFlow = MutableStateFlow(true), online = online),
            simulatePlayback = false
        ).also { viewModels += it }
}

/**
 * [RecordingServiceRuntime] whose reachability a test can set, so a failed page names the truth:
 * offline copy for a device that lost its network, unreachable copy for one that kept it.
 */
private class OfflineToggleRuntime(signedInFlow: MutableStateFlow<Boolean>, online: Boolean) :
    RecordingServiceRuntime(signedInFlow = signedInFlow) {
    override val isOnline: Boolean = online
}

/** [PagingCatalog] whose first page of one category is the only thing that fails. */
private class WarmUpFailureCatalog(private val failing: LibraryFilter) : PagingCatalog() {
    val calls = mutableListOf<Pair<LibraryFilter, Int>>()

    override suspend fun library(
        filter: LibraryFilter,
        offset: Int,
        limit: Int
    ): Page<LibraryEntry> {
        calls += filter to offset
        if (filter == failing &&
            offset == 0
        ) {
            throw ServiceException(ServiceFailure.Network, "offline")
        }
        return super.library(filter, offset, limit)
    }
}

/** [PagingCatalog] with a per-category first-page gate and the filters it was actually asked for. */
private class GatedLibraryCatalog(
    private val gates: Map<LibraryFilter, CompletableDeferred<Unit>>
) : PagingCatalog() {
    val calls = mutableListOf<Pair<LibraryFilter, Int>>()

    override suspend fun library(
        filter: LibraryFilter,
        offset: Int,
        limit: Int
    ): Page<LibraryEntry> {
        calls += filter to offset
        gates[filter]?.takeIf { offset == 0 }?.await()
        return super.library(filter, offset, limit)
    }
}
