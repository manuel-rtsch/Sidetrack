package io.github.manuelrtsch.sidetrack

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.SidetrackViewModel
import io.github.manuelrtsch.sidetrack.core.mediaRowKey
import io.github.manuelrtsch.sidetrack.data.SpotifyCatalog
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.library.InMemoryLibraryOrderStore
import io.github.manuelrtsch.sidetrack.library.LibraryOrderStore
import io.github.manuelrtsch.sidetrack.test.RecordingServiceRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The order overlay must not change the paging contract: the source keeps every loaded row, entry
 * only shortens the visible prefix, and Load more asks for the page after the source.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryOrderControllerTest {
    private val dispatcher = StandardTestDispatcher()
    private val viewModels = mutableListOf<SidetrackViewModel>()
    private val filter = LibraryFilter.LikedSongs

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        viewModels.clear()
        Dispatchers.resetMain()
    }

    @Test fun `a page two row moved to the top stays visible and Load more does not skip rows`() =
        runTest(dispatcher) {
            val catalog = PagingCatalog()
            val vm = viewModel(catalog)
            vm.openLibrary()
            advanceUntilIdle()
            vm.loadMoreLibrary()
            advanceUntilIdle()

            val page = vm.state.value.libraryPages.getValue(filter)
            assertEquals(CATALOG_PAGE_SIZE * 2, page.items.size)
            val keys = page.items.map(::mediaRowKey)
            val moved = listOf(keys[40]) + keys.filterIndexed { index, _ -> index != 40 }
            vm.saveLibraryOrder(moved)

            vm.openLibrary()
            advanceUntilIdle()

            assertEquals(
                "entry shows one page",
                CATALOG_PAGE_SIZE,
                vm.state.value.libraryItems.size
            )
            assertEquals(
                "the moved row is on it",
                moved.first(),
                mediaRowKey(vm.state.value.libraryItems.first())
            )
            assertEquals(
                "the source keeps both pages",
                CATALOG_PAGE_SIZE * 2,
                vm.state.value.libraryPages.getValue(filter).items.size
            )

            vm.loadMoreLibrary()
            advanceUntilIdle()

            // The next request starts after every row already loaded, not after the visible prefix.
            assertEquals(CATALOG_PAGE_SIZE * 2, catalog.libraryOffsets.last())
            assertEquals(CATALOG_PAGE_SIZE * 2 + 5, vm.state.value.libraryItems.size)
        }

    @Test fun `a saved order survives a new view model over the same store`() = runTest(
        dispatcher
    ) {
        val store = InMemoryLibraryOrderStore()
        val first = viewModel(PagingCatalog(), store)
        first.openLibrary()
        advanceUntilIdle()
        val keys = first.state.value.libraryItems.map(::mediaRowKey)
        val moved = listOf(keys[5]) + keys.filterIndexed { index, _ -> index != 5 }
        first.saveLibraryOrder(moved)

        val second = viewModel(PagingCatalog(), store)
        second.openLibrary()
        advanceUntilIdle()

        assertEquals(moved, second.state.value.libraryOrders[filter])
        assertEquals(moved.first(), mediaRowKey(second.state.value.libraryItems.first()))
    }

    @Test fun `refresh keeps the mask and reapplies it to the new source`() = runTest(dispatcher) {
        val vm = viewModel(PagingCatalog())
        vm.openLibrary()
        advanceUntilIdle()
        val keys = vm.state.value.libraryItems.map(::mediaRowKey)
        val moved = listOf(keys[5]) + keys.filterIndexed { index, _ -> index != 5 }
        vm.saveLibraryOrder(moved)

        vm.retryLibrary()
        advanceUntilIdle()

        assertEquals(moved, vm.state.value.libraryOrders[filter])
        assertEquals(moved.first(), mediaRowKey(vm.state.value.libraryItems.first()))
        assertEquals(CATALOG_PAGE_SIZE, vm.state.value.libraryPages.getValue(filter).items.size)
    }

    @Test fun `reset returns the category to provider order and clears the store`() =
        runTest(dispatcher) {
            val store = InMemoryLibraryOrderStore()
            val vm = viewModel(PagingCatalog(), store)
            vm.openLibrary()
            advanceUntilIdle()
            val keys = vm.state.value.libraryItems.map(::mediaRowKey)
            vm.saveLibraryOrder(listOf(keys[5]) + keys.filterIndexed { index, _ -> index != 5 })

            vm.resetLibraryOrder()
            advanceUntilIdle()

            assertTrue(vm.state.value.libraryOrders.isEmpty())
            assertEquals(keys, vm.state.value.libraryItems.map(::mediaRowKey))
        }

    private fun viewModel(
        catalog: SpotifyCatalog,
        store: LibraryOrderStore = InMemoryLibraryOrderStore()
    ): SidetrackViewModel = SidetrackViewModel(
        SpotifyMediaCatalog(catalog),
        session = RecordingServiceRuntime(signedInFlow = MutableStateFlow(true)),
        libraryOrderStore = store,
        simulatePlayback = false
    ).also { viewModels += it }
}
