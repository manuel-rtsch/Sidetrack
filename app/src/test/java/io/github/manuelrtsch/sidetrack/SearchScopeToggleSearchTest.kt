package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.search.SearchController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * "Search in" is a decision about the next search on the landing screen: a toggle there must not
 * fetch a draft the user has not submitted, while the same toggle on a result set refreshes it.
 */
class SearchScopeToggleSearchTest {

    private val allScopes = SearchScope.entries.toSet()

    private fun controller(
        store: UiStateStore,
        catalog: PagingCatalog,
        saveScopes: (Set<SearchScope>) -> Unit = {
        }
    ) = SearchController(
        store = store,
        catalog = SpotifyMediaCatalog(catalog),
        supportedScopes = { allScopes },
        online = { true },
        saveSearchHistory = {},
        tasks = TaskRegistry(store, CoroutineScope(Dispatchers.Unconfined)),
        saveSearchScopes = saveScopes
    )

    @Test
    fun `a toggle before submit only changes the next search`() {
        val catalog = PagingCatalog()
        val store = UiStateStore(
            SidetrackUiState(signedIn = true, query = "night", searchScopes = allScopes)
        )
        var saved: Set<SearchScope>? = null

        controller(store, catalog) { saved = it }.toggleScope(SearchScope.Shows)

        assertEquals(allScopes - SearchScope.Shows, store.value.searchScopes)
        assertEquals(allScopes - SearchScope.Shows, saved)
        assertEquals(emptyList<Int>(), catalog.searchOffsets)
    }

    @Test
    fun `a toggle on an existing result set searches again`() {
        val catalog = PagingCatalog()
        val store = UiStateStore(
            SidetrackUiState(signedIn = true, query = "night", searchScopes = allScopes)
        )
        val controller = controller(store, catalog)
        controller.submitSearch("night")
        val fetched = catalog.searchOffsets.size

        controller.toggleScope(SearchScope.Shows)

        assertEquals(allScopes - SearchScope.Shows, store.value.searchScopes)
        // The toggle re-runs the open category and the combined remainder again.
        assertEquals(fetched + 2, catalog.searchOffsets.size)
    }
}
