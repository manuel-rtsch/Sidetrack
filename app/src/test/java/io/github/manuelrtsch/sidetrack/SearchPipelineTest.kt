package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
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
        strategy: SearchScopeStrategy
    ) = SearchController(
        store = store,
        catalog = SpotifyMediaCatalog(catalog),
        supportedScopes = { allScopes },
        online = { true },
        saveSearchHistory = {},
        tasks = TaskRegistry(store, CoroutineScope(Dispatchers.Unconfined)),
        searchStrategy = { strategy }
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
}
