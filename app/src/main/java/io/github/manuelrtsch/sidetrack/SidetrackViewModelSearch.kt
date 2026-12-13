package io.github.manuelrtsch.sidetrack

/*
 * The search half of the ViewModel's action surface: the draft query, the scopes, the history
 * and results paging. Each is a pure forward to the SearchController that owns the area.
 */

fun SidetrackViewModel.dismissSearchFocus() = search.dismissSearchFocus()

fun SidetrackViewModel.restoreSearchFocus() = search.restoreSearchFocus()

fun SidetrackViewModel.setSearchDraft(query: String) = search.setDraftQuery(query)

fun SidetrackViewModel.submitSearch(query: String) = search.submitSearch(query)

fun SidetrackViewModel.removeSearchHistory(query: String) = search.removeSearchHistory(query)

fun SidetrackViewModel.clearSearchHistory() = search.clearSearchHistory()

fun SidetrackViewModel.restoreSearchHistory(history: List<String>) =
    search.restoreSearchHistory(history)

fun SidetrackViewModel.clearQuery() = search.clearQuery()

fun SidetrackViewModel.toggleScope(scope: SearchScope) = search.toggleScope(scope)

fun SidetrackViewModel.retrySearch() = search.retrySearch()

fun SidetrackViewModel.loadMoreSearch(scope: SearchScope) = search.loadMoreSearch(scope)

/** Opening the results: every category of the query goes back to its first page. */
fun SidetrackViewModel.openSearchResults(reopened: Boolean = false) = search.openResults(reopened)
