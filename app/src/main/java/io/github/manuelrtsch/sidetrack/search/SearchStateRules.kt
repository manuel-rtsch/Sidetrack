package io.github.manuelrtsch.sidetrack.search

import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.SearchResults
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.mediaRowKey
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.library.LibraryPage

// The pure half of search paging: how server pages fold into the per-query, per-category cache.
//
// Like the library, these are extension functions on SidetrackUiState rather than methods on the
// ViewModel. They read no service, no coroutines and no Android types, so the rules that keep the
// five result lists coherent (a toggle must not collapse a list the user has paged into, a load
// more must only ever extend its own category) are testable on their own.

/** Turns a query's per-category pages into the flat result set the search screen renders. */
internal fun searchResultsFor(pages: Map<SearchScope, LibraryPage>): SearchResults = SearchResults(
    tracks = pages[SearchScope.Tracks]?.visibleItems?.filterIsInstance<Track>().orEmpty(),
    artists = pages[SearchScope.Artists]?.visibleItems?.filterIsInstance<Artist>().orEmpty(),
    albums = pages[SearchScope.Albums]?.visibleItems?.filterIsInstance<Album>().orEmpty(),
    playlists = pages[SearchScope.Playlists]?.visibleItems?.filterIsInstance<Playlist>().orEmpty(),
    shows = pages[SearchScope.Shows]?.visibleItems?.filterIsInstance<Show>().orEmpty()
)

private fun SidetrackUiState.withSearchPage(
    scope: SearchScope,
    page: LibraryPage
): SidetrackUiState = copy(
    searchPages = searchPages + (query to (searchPagesForQuery + (scope to page)))
)

/**
 * The scopes a stored choice leaves valid for the active service, in the row's own order.
 *
 * A choice made on another service may name a category this one cannot answer, and a choice with
 * nothing valid left is no choice at all: both fall back to everything the service supports.
 */
internal fun restoredSearchScopes(
    stored: Set<SearchScope>?,
    supported: Set<SearchScope>
): Set<SearchScope> {
    val kept = SearchScope.entries.filterTo(LinkedHashSet()) {
        it in supported &&
            stored?.contains(it) == true
    }
    return if (kept.isEmpty()) supported else kept
}

/**
 * Writes a first page for [scope] into the active query's cache.
 *
 * A first page never collapses a list the user has already paged deeper into: if the cache for
 * this scope is [LibraryPage.isExpanded], the deeper page wins. This mirrors the library's guard
 * against a background revalidate renumbering rows under the cursor.
 */
internal fun SidetrackUiState.withSearchFirstPage(
    scope: SearchScope,
    items: List<Any>,
    hasMore: Boolean,
    // Wall-clock, unlike the library's monotonic stamp: a result set is never revalidated behind
    // the list, so this only records when the page arrived for anyone reading the cache later.
    fetchedAt: Long = System.currentTimeMillis(),
    error: UiText? = null
): SidetrackUiState {
    val existing = searchPagesForQuery[scope]
    if (existing != null && existing.isExpanded) return this
    return withSearchPage(
        scope,
        LibraryPage(items = items, hasMore = hasMore, fetchedAt = fetchedAt, error = error)
    )
}

/**
 * Appends one more page of [scope] to its cached page, deduplicating against what is already
 * known. A page that is not cached (its query changed, or it was never fetched) is left alone.
 */
internal fun SidetrackUiState.withSearchMorePage(
    scope: SearchScope,
    next: List<Any>,
    hasMore: Boolean,
    fetchedAt: Long = System.currentTimeMillis()
): SidetrackUiState {
    val existing = searchPagesForQuery[scope] ?: return this
    val items = (existing.items + next).distinctBy { mediaRowKey(it) }
    val merged = existing.copy(
        items = items,
        hasMore = hasMore,
        fetchedAt = fetchedAt,
        visibleCount = items.size
    )
    return withSearchPage(scope, merged)
}
