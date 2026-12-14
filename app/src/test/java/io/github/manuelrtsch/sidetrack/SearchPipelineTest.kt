package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.search.SearchController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A search paints the category the screen opens on first, then asks for the rest. A service that
 * can answer several categories in one call gets them together; one that cannot gets them one by
 * one, in the row's order.
 */
class SearchPipelineTest {

    private val allScopes = SearchScope.entries.toSet()

    private fun controller(
        store: UiStateStore,
        catalog: PagingCatalog,
        strategy: SearchScopeStrategy,
        lookUpMembership: (List<Any>) -> Unit = {
        }
    ) = SearchController(
        store = store,
        catalog = SpotifyMediaCatalog(catalog),
        supportedScopes = { allScopes },
        online = { true },
        saveSearchHistory = {},
        tasks = TaskRegistry(store, CoroutineScope(Dispatchers.Unconfined)),
        searchStrategy = { strategy },
        lookUpMembership = lookUpMembership
    )

    private fun state() = SidetrackUiState(
        signedIn = true,
        query = "night",
        searchScopes = allScopes
    )

    @Test
    fun `a batching service asks for the open category and then the rest together`() {
        val catalog = PagingCatalog()
        val store = UiStateStore(state())

        controller(store, catalog, strategy = SearchScopeStrategy.Batched).submitSearch("night")

        assertEquals(2, catalog.searchCalls.size)
        assertEquals(setOf(SearchScope.Tracks), catalog.searchCalls[0])
        assertEquals(
            setOf(
                SearchScope.Playlists,
                SearchScope.Albums,
                SearchScope.Artists,
                SearchScope.Shows
            ),
            catalog.searchCalls[1]
        )
        assertEquals(allScopes, store.value.searchPagesForQuery.keys)
    }

    @Test
    fun `a per-category service asks for one category at a time in row order`() {
        val catalog = PagingCatalog()
        val store = UiStateStore(state())

        controller(store, catalog, strategy = SearchScopeStrategy.PerScope).submitSearch("night")

        assertEquals(
            listOf(
                setOf(SearchScope.Tracks),
                setOf(SearchScope.Playlists),
                setOf(SearchScope.Albums),
                setOf(SearchScope.Artists),
                setOf(SearchScope.Shows)
            ),
            catalog.searchCalls
        )
        assertEquals(allScopes, store.value.searchPagesForQuery.keys)
    }

    @Test
    fun `a whole-answer service asks once for every enabled category`() {
        val catalog = PagingCatalog()
        val store = UiStateStore(state())

        controller(store, catalog, strategy = SearchScopeStrategy.Whole).submitSearch("night")

        assertEquals(listOf(allScopes), catalog.searchCalls)
        assertEquals(allScopes, store.value.searchPagesForQuery.keys)
    }

    @Test
    fun `each landed page hands its rows to the membership lookup`() {
        val catalog = PagingCatalog()
        val store = UiStateStore(state())
        val looked = mutableListOf<List<Any>>()
        val controller = controller(store, catalog, SearchScopeStrategy.Batched) { looked += it }

        controller.submitSearch("night")

        // One hand-over per fetched category, in the sweep's order, carrying that category's rows.
        assertEquals(5, looked.size)
        assertEquals(CATALOG_PAGE_SIZE, looked.first().size)
        assertTrue(looked.flatten().all { it is Track })

        looked.clear()
        controller.loadMoreSearch(SearchScope.Tracks)

        // The next page is handed over too, so rows behind the fold get their mark before they
        // are ever composed.
        assertEquals(CATALOG_PAGE_SIZE, looked.single().size)
        assertEquals(
            "row$CATALOG_PAGE_SIZE",
            (looked.single().first() as Track).title.removePrefix("Row ")
        )
    }
}
