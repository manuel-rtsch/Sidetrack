package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Paging for the library's categories: the previews on the Library screen, the open category, and
 * the cache that serves both from one request. The rules are the file's old ones — the first page
 * replaces, later pages append, a response for a category the user left is dropped, and one
 * failing category must not erase the others.
 */
internal class LibraryCategories(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val supportedFilters: () -> Set<LibraryFilter>,
    private val online: () -> Boolean,
    private val now: () -> Long,
    private val tasks: TaskRegistry,
    private val scope: CoroutineScope
) {

    private var sectionsJob: Job? = null

    private fun catalogNotice(error: Exception): UiText = catalogNotice(error, online())

    /**
     * Shows [filter]. Its rows come from the cache when the category has been opened before, so
     * walking playlists → albums → playlists is a few keypresses and no request.
     */
    fun setFilter(filter: LibraryFilter) {
        // A category the service cannot fill is not a choice: the row disables it, and this guard
        // keeps a programmatic or restored selection from landing on an empty page.
        val supported =
            filter.takeIf { it in supportedFilters() } ?: supportedFilters().firstOrNull()
                ?: LibraryFilter.LikedSongs
        store.update { if (it.filter == supported) it else it.copy(filter = supported) }
        open(supported)
    }

    /**
     * Opens one category: back to its first page, then the cache-first fetch [ensure] describes.
     *
     * Entry is the one moment a list may shrink. A category paged deeper and then left is opened
     * again on the page it started with, rather than on however far the last visit scrolled, and
     * because the first page is cached this costs no request.
     */
    fun open(filter: LibraryFilter = store.value.filter, reopened: Boolean = false) {
        // A return is not an entry: the list keeps the pages the user loaded, because the reading
        // position the screen kept points at a row among them. Only an entry collapses.
        if (!reopened) {
            store.update {
                val page = it.libraryPages[filter] ?: return@update it
                if (!page.isExpanded) {
                    it
                } else {
                    it.copy(
                        libraryPages =
                            it.libraryPages + (filter to page.collapsed(CATALOG_PAGE_SIZE))
                    )
                }
            }
        }
        ensure(filter)
    }

    /**
     * Cache-first entry point for one category: fetches only an unknown, failed or ageing one, and
     * only ever revalidates behind a list that is already on screen. This is what opening the
     * Library calls, so coming back from a playlist paints instead of refetching.
     */
    fun ensure(filter: LibraryFilter = store.value.filter) {
        if (!store.value.signedIn) return
        if (tasks.isRunning(TaskKey.Library(filter))) return
        val page = store.value.libraryPages[filter]
        val fresh =
            page != null && page.error == null &&
                now() - page.fetchedAt < LIBRARY_CACHE_FRESH_FOR_MS
        // Background work leaves an expanded list alone: replacing it would renumber the rows the
        // user is standing on. Only an explicit refresh may replace one.
        if (fresh || page?.isExpanded == true) return
        fetch(filter)
    }

    /** Fetches [filter]'s first page regardless of its age, replacing whatever the cache held. */
    private fun refresh(filter: LibraryFilter = store.value.filter) {
        if (!store.value.signedIn) return
        if (tasks.isRunning(TaskKey.Library(filter))) return
        fetch(filter)
    }

    /** Forgets [filter] so the next [ensure] fetches it again. */
    private fun invalidate(filter: LibraryFilter) {
        store.update { it.copy(libraryPages = it.libraryPages - filter) }
    }

    /** Forgets [filter] and fetches it again, for a change the app itself just made. */
    fun reload(filter: LibraryFilter) {
        invalidate(filter)
        ensure(filter)
    }

    private fun fetch(filter: LibraryFilter) {
        val existing = store.value.libraryPages[filter]
        // An error left over from an earlier attempt is retired while the retry runs. A list that
        // already has rows keeps them, its place and its height: the screen only draws the record
        // for an empty page.
        store.update {
            it.copy(
                libraryPages = if (existing?.error != null) {
                    it.libraryPages + (filter to existing.copy(error = null))
                } else {
                    it.libraryPages
                }
            )
        }
        tasks.start(TaskKey.Library(filter)) { fetchPage(filter) }
    }

    /**
     * Fetches and stores one category's first page.
     *
     * Asked for one row beyond the page so an exactly-full first page still reports “no more”
     * when the catalog has no total, while only the page itself is kept. The result is written as
     * both a page and a section preview: the warm-up and an opened category share one request.
     */
    private suspend fun fetchPage(filter: LibraryFilter) {
        try {
            val page = catalog.library(filter.section(), 0, CATALOG_PAGE_SIZE + 1)
            val items = page.items.take(CATALOG_PAGE_SIZE)
            // Prefer the category total over the delivered rows: a catalog may drop an entry whose
            // metadata failed to load, and an item-based check would then hide the next page.
            val count = page.total ?: page.items.size
            val hasMore = page.hasMore || count > CATALOG_PAGE_SIZE
            store.update {
                it.withLibrarySaved(filter, items).copy(
                    // Stored under its own category even when the user has moved on: that is the
                    // point of the cache, and it makes a fast round trip free.
                    libraryPages = it.libraryPages + (filter to LibraryPage(items, hasMore, now())),
                    librarySections = it.librarySections + (filter to items),
                    librarySectionHasMore = if (hasMore) {
                        it.librarySectionHasMore + filter
                    } else {
                        it.librarySectionHasMore - filter
                    }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SidetrackDebug.log("viewModel.loadLibrary filter=$filter failed", e)
            val message = catalogNotice(e)
            store.update {
                val cached = it.libraryPages[filter]?.items?.isNotEmpty() == true
                // A list the user can still read beats an error page: the failure becomes a
                // notice and the rows stay where they are.
                val next = it.copy(
                    libraryPages = if (cached) {
                        it.libraryPages
                    } else {
                        it.libraryPages +
                            (filter to LibraryPage(fetchedAt = now(), error = message))
                    }
                )
                if (cached) next.say(message) else next
            }
        }
    }

    /**
     * Brings one category's preview into the cache, or waits for the fetch that is already doing
     * it. Waiting on the shared [TaskKey.Library] is what keeps an opened Library from launching a
     * second first-page request while the warm-up is still on that category.
     */
    private suspend fun warm(filter: LibraryFilter) {
        val cached = store.value.libraryPages[filter]
        // Any settled page is already a preview; replacing it would collapse a list the user has
        // paged into, and `ensure` owns refresh once the category is open.
        if (cached != null && cached.error == null) {
            store.update {
                it.copy(
                    librarySections =
                        it.librarySections + (filter to cached.items.take(CATALOG_PAGE_SIZE)),
                    librarySectionHasMore = if (cached.hasMore) {
                        it.librarySectionHasMore + filter
                    } else {
                        it.librarySectionHasMore - filter
                    }
                )
            }
            return
        }
        val started = tasks.start(TaskKey.Library(filter)) { fetchPage(filter) }
        // Null means an opened category already owns the key; either way its page is what the
        // preview needs, so wait for that same job instead of starting another request.
        (started ?: tasks.job(TaskKey.Library(filter)))?.join()
    }

    /**
     * Warms every library category once the Library is open, publishing each one as it arrives.
     * The open category goes first so entering the Library lands on the page the user is waiting
     * for, not at the end of a five-category queue.
     *
     * It is a cache warmer, not a page: a preview failure is stored on its category (where the
     * next open retries it) and reported once through the notice the Library would use.
     */
    fun loadSections() {
        if (!store.value.signedIn) return
        sectionsJob?.cancel()
        sectionsJob = scope.launch {
            val current = store.value.filter
            val order = (listOf(current) + supportedFilters()).distinct()
            for (filter in order) {
                ensureActive()
                warm(filter)
            }
            // A failed preview has no screen of its own; report one through the same notice the
            // Library uses, now that every category has had its turn.
            store.value.libraryPages.values.firstNotNullOfOrNull { it.error }?.let { message ->
                store.update { it.say(message) }
            }
        }
    }

    /** Pages the open category further, merging into its cached page set. */
    fun loadMoreLibrary() {
        val filter = store.value.filter
        val page = store.value.libraryPages[filter] ?: return
        tasks.loadMorePage(
            store = store,
            taskKey = TaskKey.LibraryMore(filter),
            // A page cannot extend a list whose first page has not arrived.
            hasMore = page.hasMore && !tasks.isRunning(TaskKey.Library(filter)),
            offset = page.items.size,
            fetch = { offset, limit -> catalog.library(filter.section(), offset, limit) },
            notice = ::catalogNotice,
            merge = { state, next, more ->
                val current = state.libraryPages[filter]
                if (current == null) {
                    state
                } else {
                    val merged = (current.items + next).distinctBy(::mediaRowKey)
                    state.withLibrarySaved(filter, merged).copy(
                        libraryPages =
                            state.libraryPages +
                                (filter to current.copy(items = merged, hasMore = more))
                    )
                }
            }
        )
    }

    /** Revalidates the open category, for the error page's retry action. */
    fun retry() = refresh()

    /** Drops the warm-up loop. Called when the account's pages are dropped on sign-out. */
    fun reset() {
        sectionsJob?.cancel()
    }
}
