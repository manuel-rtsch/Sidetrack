package io.github.manuelrtsch.sidetrack.search

import hrln.interactive.sidekit.design.action.NoticeKind
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.Page
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.SearchResults
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.SearchScopeStrategy
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.catalogNotice
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.delete
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loadMorePage
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.library.collapsed
import io.github.manuelrtsch.sidetrack.toggledSearchScopes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The longest term a search may hold. Nobody searches with a paragraph, and the cap keeps the
 * term out of overlong request URLs and off the results page's one line; the field is rewritten
 * to it on submit, so what is on screen is what was searched.
 */
internal const val SEARCH_QUERY_MAX_LENGTH = 32

/**
 * The search screen's state machine: the query's lifecycle, the per-category paging and the
 * empty-query reset.
 *
 * Search can page several result lists at once, so its rules (a stale response must not land in a
 * newer query, a scroll position only extends its own category) are worth reading without the
 * library paging code around them.
 */
internal class SearchController(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val supportedScopes: () -> Set<SearchScope>,
    private val online: () -> Boolean,
    private val saveSearchHistory: (List<String>) -> Unit,
    private val tasks: TaskRegistry,
    /** Remembers the chosen scopes for the next launch; tests and fixtures may ignore it. */
    private val saveSearchScopes: (Set<SearchScope>) -> Unit = {},
    /**
     * How many categories one request can cover. Batched asks for the open category and then the
     * rest together; PerScope asks for them one at a time; Whole asks once for the enabled set.
     */
    private val searchStrategy: () -> SearchScopeStrategy = { SearchScopeStrategy.Batched },
    /**
     * Reads each landed page's saved/followed state, so a result row can wear its mark. A page is
     * handed over item by item and never awaited: the badge fills in when the answer arrives.
     */
    private val lookUpMembership: (List<Any>) -> Unit = {}
) {

    /**
     * Whether the user put the landing field away during this visit. Session-only on purpose: it is
     * not a preference, so it is not persisted, and it resets when the app starts again.
     */
    private val focusDismissed = MutableStateFlow(false)
    val searchFocusDismissed: StateFlow<Boolean> = focusDismissed.asStateFlow()

    private fun catalogNotice(error: Exception): UiText = catalogNotice(error, online())

    /**
     * Runs the search for the state's current query. Nothing types into it: the landing screen
     * submits a term once, and a scope toggle only re-runs a query that was already searched, so a
     * request never follows a keystroke and there is no debounce to wait out.
     *
     * The category the screen opens on is fetched first, so its list paints without waiting for the
     * others. The rest follow: one combined call when the service can batch types, one call per
     * category when it cannot, or nothing more when the first call already covered every category.
     * A failure late in the sweep leaves the rows that did arrive and becomes a notice; a sweep that
     * produced nothing becomes the screen's error and retry.
     */
    fun search() {
        // A new attempt replaces the category pages it is about to refetch; a page still arriving
        // for the old set must not merge into the new one.
        tasks.cancelWhere { it is TaskKey.SearchMore }
        val query = store.value.query
        if (query.trim().length < 2) {
            tasks.cancelWhere { it is TaskKey.Search }
            store.update {
                it.copy(searchPages = emptyMap())
            }
            return
        }
        store.update { it.copy(searchError = null) }
        tasks.restart(TaskKey.Search(query)) {
            val scopes = store.value.searchScopes
            val ordered = SearchScope.entries.filter { it in scopes }
            if (ordered.isEmpty()) return@restart
            var failure: UiText? = null

            suspend fun fetch(scopesToFetch: Set<SearchScope>) {
                val results = try {
                    if (store.value.signedIn) {
                        catalog.search(query, scopesToFetch, 0, CATALOG_PAGE_SIZE)
                    } else {
                        SearchResults()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (failure == null) failure = catalogNotice(e)
                    return
                }
                // The rows are about to exist, so their membership can be asked for now. A stale
                // sweep is dropped by the update below; asking first is harmless, and the lookups
                // are idempotent per item.
                if (store.value.query == query) {
                    for (scope in scopesToFetch) lookUpMembership(results.itemsFor(scope))
                }
                store.update { state ->
                    if (state.query != query || state.searchScopes != scopes) return@update state
                    // Each returned category becomes a first page in this query's cache. A category
                    // that is already paged deeper keeps its rows: a search triggered by toggling a
                    // scope must not flatten the lists it left untouched.
                    var next = state
                    for (scope in scopesToFetch) {
                        next = next.withSearchFirstPage(
                            scope = scope,
                            items = results.itemsFor(scope),
                            hasMore = results.sizeFor(scope) >= CATALOG_PAGE_SIZE,
                            error = null
                        )
                    }
                    next
                }
            }

            val strategy = searchStrategy()
            if (strategy == SearchScopeStrategy.Whole) {
                // The request already answers every category, so narrowing it would only repeat it.
                fetch(ordered.toSet())
            } else {
                fetch(setOf(ordered.first()))
                val rest = ordered.drop(1)
                if (rest.isNotEmpty() && store.value.query == query) {
                    if (strategy == SearchScopeStrategy.PerScope) {
                        for (scope in rest) {
                            if (store.value.query != query) return@restart
                            fetch(setOf(scope))
                        }
                    } else {
                        fetch(rest.toSet())
                    }
                }
            }

            val failureText = failure
            store.update { state ->
                if (state.query != query || state.searchScopes != scopes) return@update state
                val empty = state.searchResults.isEmpty
                val next = state.copy(searchError = if (empty) failureText else null)
                // A failed sweep with old results stays a notice; an empty one becomes the
                // screen's fallback so the retry action is visible.
                if (empty || failureText == null) next else next.say(failureText)
            }
        }
    }

    /** Retries the current query after a failed search. */
    fun retrySearch() {
        search()
    }

    /**
     * Opens the result set on its first page. Every category of this query that has arrived is cut
     * back to [CATALOG_PAGE_SIZE] rows and reports more again, so re-entering the results never
     * lands on a longer list than the one they opened with. Categories still on the way are left
     * alone; the sweep fills them in. [reopened] is a return rather than an entry and leaves the
     * result set as long as the user left it.
     */
    fun openResults(reopened: Boolean = false) {
        // A return to the results keeps the pages the user loaded: a result set cut back to its
        // first page would delete the row the reading position points at. Only an entry collapses.
        if (reopened) return
        val query = store.value.query
        val pages = store.value.searchPages[query] ?: return
        val collapsed = pages.mapValues { (_, page) -> page.collapsed(CATALOG_PAGE_SIZE) }
        if (collapsed == pages) return
        store.update { it.copy(searchPages = it.searchPages + (query to collapsed)) }
    }

    fun loadMoreSearch(scope: SearchScope) {
        val snapshot = store.value
        val query = snapshot.query
        tasks.loadMorePage(
            store = store,
            taskKey = TaskKey.SearchMore(scope),
            hasMore = scope in snapshot.searchHasMore,
            offset = snapshot.searchPagesForQuery[scope]?.items?.size ?: 0,
            // One scope of a result set is a page like any other; the scope's own slice is what the
            // list appends, and a short slice is where the list ends.
            fetch = { offset, limit ->
                val more = catalog.search(query, setOf(scope), offset, limit)
                lookUpMembership(more.itemsFor(scope))
                Page(items = more.itemsFor(scope), hasMore = more.sizeFor(scope) >= limit)
            },
            // The rows stay and so does the footer: the page did not arrive, which is not the same
            // as the list ending. The footer owns the next attempt, as it does in the library. A
            // page that belongs to a query the user has left has nothing to report, and says so by
            // having no message.
            notice = { e -> if (store.value.query == query) catalogNotice(e) else null },
            merge = { state, next, more ->
                if (state.query != query) {
                    state
                } else {
                    state.withSearchMorePage(scope = scope, next = next, hasMore = more)
                }
            }
        )
    }

    /** The user left the landing field: do not open the keyboard over the history on return. */
    fun dismissSearchFocus() {
        focusDismissed.value = true
    }

    /** The user came back to the field: the next visit may open the keyboard again. */
    fun restoreSearchFocus() {
        focusDismissed.value = false
    }

    /**
     * Keeps the screen's draft term in the shared state without searching it.
     *
     * The landing field may be left before it is submitted (to change categories, or to step back
     * to Home). Storing the draft means returning to the screen shows the text that was there,
     * instead of resurrecting the last submitted term.
     */
    fun setDraftQuery(query: String) {
        val capped = query.take(SEARCH_QUERY_MAX_LENGTH)
        if (store.value.query == capped) return
        store.update { it.copy(query = capped) }
    }

    /**
     * Starts a search for [rawQuery] and records it as the newest history entry.
     *
     * A search is a decision, not a keystroke: the landing screen submits once, so the pages of
     * the previous query are dropped here and the term is written to history at the same moment.
     */
    fun submitSearch(rawQuery: String) {
        val query = rawQuery.trim().take(SEARCH_QUERY_MAX_LENGTH)
        if (query.length < 2) return
        val history = updatedSearchHistory(store.value.searchHistory, query)
        // A new query is a fresh browse: the pages of the previous query have no worth under it.
        tasks.cancelWhere { it is TaskKey.Search || it is TaskKey.SearchMore }
        store.update {
            it.copy(
                query = query,
                searchHistory = history,
                searchPages = emptyMap(),
                searchError = null
            )
        }
        saveSearchHistory(history)
        search()
    }

    /** Forgets every remembered term. */
    fun clearSearchHistory() {
        if (store.value.searchHistory.isEmpty()) return
        store.update { it.copy(searchHistory = emptyList()) }
        saveSearchHistory(emptyList())
    }

    /** Puts a cleared history back, order included, when its Undo is taken. */
    fun restoreSearchHistory(history: List<String>) {
        if (history.isEmpty() || store.value.searchHistory == history) return
        store.update { it.copy(searchHistory = history) }
        saveSearchHistory(history)
    }

    /** Removes one remembered term. The term itself stays in the field if it is the active one. */
    fun removeSearchHistory(query: String) {
        val current = store.value.searchHistory
        val next = removedSearchHistory(current, query)
        if (next == current) return
        // Kind, not the term: the cap makes every stored term short, and a notice's message is its
        // visible label.
        store.update {
            it.copy(
                searchHistory = next
            ).say(UiText.of(R.string.notice_removed_search_term), NoticeKind.Success)
        }
        saveSearchHistory(next)
    }

    fun clearQuery() {
        tasks.cancelWhere { it is TaskKey.Search || it is TaskKey.SearchMore }
        store.update {
            it.copy(
                query = "",
                searchPages = emptyMap(),
                searchError = null
            )
        }
    }

    fun toggleScope(scope: SearchScope) {
        // A category the service cannot answer is not a choice either: the scope list disables
        // it, and this guard stops a stored or programmatic call from turning it back on.
        if (scope !in supportedScopes()) return
        val current = store.value.searchScopes
        val next = toggledSearchScopes(current, scope)
        if (next == current) return
        // On the landing screen the field may hold only a draft, and searching it here would fetch
        // pages the submit is about to drop. A query that already has a result set (or one still
        // arriving, or a failure to retry) is what a toggle refreshes.
        val searched = store.value.searchPagesForQuery.isNotEmpty() ||
            store.value.searchError != null ||
            tasks.isRunning(TaskKey.Search(store.value.query))
        store.update { it.copy(searchScopes = next) }
        saveSearchScopes(next)
        if (searched) search()
    }
}
