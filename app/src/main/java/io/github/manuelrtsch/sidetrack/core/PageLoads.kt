package io.github.manuelrtsch.sidetrack.core

import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.Page
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.say
import kotlinx.coroutines.CancellationException

/**
 * One more page of a paginated list: the guard, the fetch, the append, and the failure that keeps
 * the rows and hands the footer its retry.
 *
 * Every paged list in Sidetrack runs this same shape — the library's open category, an artist's
 * albums, top tracks and songs, and one scope of a result set — and differs only in which cache it
 * writes and how it computes "more". What is deliberately not here is policy the caller owns:
 * whether the list may load at all (a caller passes `hasMore = false` for a page whose first page
 * is still in flight) and what a response is allowed to touch (a stale search page's merge returns
 * the state unchanged).
 *
 * [notice] returns what to announce, or null for a page whose list is no longer on screen: nothing
 * is recorded and nothing is said, because the surface that asked for it is gone.
 */
internal fun <T> TaskRegistry.loadMorePage(
    store: UiStateStore,
    taskKey: TaskKey,
    hasMore: Boolean,
    offset: Int,
    fetch: suspend (offset: Int, limit: Int) -> Page<T>,
    notice: (Exception) -> UiText?,
    merge: (SidetrackUiState, List<T>, Boolean) -> SidetrackUiState,
    pageSize: Int = CATALOG_PAGE_SIZE
) {
    if (!hasMore) return
    start(taskKey) {
        try {
            val page = fetch(offset, pageSize)
            store.update { merge(it, page.items, page.hasMore) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The rows stay and so does the footer: the page did not arrive, which is not the same
            // as the list ending. The footer owns the next attempt.
            val message = notice(e) ?: return@start
            fail(taskKey, message)
            store.update { it.say(message) }
        }
    }
}
