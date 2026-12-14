package io.github.manuelrtsch.sidetrack.library

import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.search

/**
 * How long a fetched library category counts as current. Coming back to it inside this window
 * paints from the cache and touches no network at all; coming back later still paints from the
 * cache first and revalidates behind the list.
 */
const val LIBRARY_CACHE_FRESH_FOR_MS = 60_000L

/**
 * One library category as the app remembers it: the rows paged in so far, whether the service has
 * more, and when they were fetched.
 *
 * The library used to hold only the open category, so walking playlists → albums → playlists
 * refetched playlists from the top and dropped every page loaded past the first. A set per
 * category lets a switch paint immediately, which matters most on the keypad, where moving across
 * the five buttons is a single keypress.
 */
data class LibraryPage(
    /**
     * Every row loaded so far, in provider order. The order overlay is applied only when the page
     * is projected for display; this list is the source a "Load more" offset is taken from.
     */
    val items: List<Any> = emptyList(),
    val hasMore: Boolean = false,
    /** Stamp of the fetch that produced [items]; 0 means "never fetched". */
    val fetchedAt: Long = 0L,
    /**
     * Set when the last first-page fetch failed. A category that still has cached rows keeps them
     * and reports the failure as a notice instead, so this stays null whenever there is content.
     */
    val error: UiText? = null,
    /**
     * How much of [items] the list currently shows. Entry collapses this to the first page without
     * dropping the source rows, so a row moved up from page 2 stays visible without losing the
     * provider row it displaced; "Load more" grows this and the source together.
     */
    val visibleCount: Int = items.size
) {
    val isEmpty: Boolean get() = items.isEmpty()

    /** The part of the source the list draws before any order overlay. */
    val visibleItems: List<Any> get() = items.take(visibleCount.coerceIn(0, items.size))

    /**
     * True once the list reaches past its first page. A background revalidate must not touch such
     * a list: it would renumber the rows under the cursor of someone deep in their albums.
     */
    val isExpanded: Boolean get() = visibleCount > CATALOG_PAGE_SIZE
}

/**
 * The page as its list opens: the first [pageSize] rows and the footer back in place.
 *
 * A cached list that was paged deeper is dropped to its first page when its screen is *entered*,
 * so opening the Library, a playlist or a search result set never lands on a longer list than the
 * one it opened with. Nothing has to be fetched for that: the first page is already here, and the
 * footer offers the rest back on request. A return from a page above is not an entry and keeps the
 * rows: the reading position the list kept points at one of them.
 */
internal fun LibraryPage.collapsed(pageSize: Int): LibraryPage = if (visibleCount <=
    pageSize
) {
    this
} else {
    copy(visibleCount = pageSize, hasMore = true)
}
