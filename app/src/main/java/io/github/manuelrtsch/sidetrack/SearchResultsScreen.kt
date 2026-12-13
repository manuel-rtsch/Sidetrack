package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.ui.InfoLine
import io.github.manuelrtsch.sidetrack.ui.InfoLineText
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState

/**
 * The results page for the submitted query. The term is the title and cannot be edited here: Back
 * returns to the field holding it. Options changes the categories, and toggling one searches again.
 */
@Composable
internal fun SearchResultsScreen(
    search: SearchUiState,
    saved: SavedUiState,
    chrome: ChromeUiState,
    supportedScopes: Set<SearchScope> = SearchScope.entries.toSet(),
    onBack: () -> Unit,
    onAddToQueue: (Track) -> Unit,
    onEnsureSavedTrack: (Track) -> Unit,
    onLoadMore: (SearchScope) -> Unit,
    onRetry: () -> Unit,
    onScopes: () -> Unit,
    onEditSearch: () -> Unit,
    onNowPlaying: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onSaveTo: ((Track) -> Unit)? = null,
    onUndoQueueReplace: () -> Unit = {},
    /** What the result rows say about playback; see [SearchScreen]. */
    playback: PlaybackUiState = PlaybackUiState(),
    /** The verbs a result row offers; see [MediaRowActions]. */
    rowActions: MediaRowActions = MediaRowActions()
) {
    val resources = LocalContext.current.resources
    val results = search.searchResults
    val rows = rememberTrackRows(
        saved,
        onEnsureSavedTrack,
        onAddToQueue,
        onSaveTo = onSaveTo
    )
    // The category the page opens on is one it can actually show: starting on a scope the user has
    // switched off made the first frame an empty list the viewport corrected a frame later.
    val includedScopes = remember(supportedScopes, search.searchScopes) {
        includedSearchScopes(supportedScopes, search.searchScopes).toSet()
    }
    // The category row alone cannot say why a type is missing: a filtered search names what it
    // reads, and this line is the one tap back to the chooser.
    val filterSummary = remember(supportedScopes, search.searchScopes, resources) {
        if (supportedScopes.any { it !in search.searchScopes }) {
            searchScopeSummary(supportedScopes, search.searchScopes, resources) {
                it.label.resolve(resources)
            }
        } else {
            null
        }
    }
    var scope by rememberSaveable {
        mutableStateOf(
            SearchScope.entries.firstOrNull {
                it in includedScopes
            } ?: SearchScope.Tracks
        )
    }
    val query = search.query.trim()
    val hasQuery = query.length >= 2
    val loading = hasQuery && search.searchPending && results.isEmpty
    val failed = hasQuery && !search.searchPending && search.searchError != null && results.isEmpty
    // The results are read-only, so the page's own verb is the term: the bar carries the way back to
    // the field. A failed page keeps the two-button rule instead — Back and Try again — because a
    // third dead end beside the failure is exactly what that rule forbids.
    val baseActions = remember(failed, onRetry, onEditSearch) {
        listOf(sidetrackBack(resources.getString(R.string.action_back), onBack).first()) +
            if (failed) {
                listOf(
                    retryAction(onRetry, resources)
                )
            } else {
                listOf(editSearchAction(resources, onEditSearch))
            }
    }
    val actions = rowActionBarActions(
        rows.bar,
        sidetrackActions(
            chrome,
            onDismissNotice,
            onNowPlaying,
            onDismissNowPlaying,
            baseActions,
            onUndoQueueReplace,
            resources = resources
        ),
        resources = resources
    )
    val filterFocus = remember { SearchScope.entries.associateWith { FocusRequester() } }
    val moreFocus = rememberLoadMoreFocus()
    // One gutter state for every result row, so their action squares behave like the library's.
    val searchGutters = rememberRowGutterState()
    // The gate outlives any one row: a held arrow may rebuild the list before the key comes up.
    // The screen root uses it to swallow the repeats and the release.
    val holdGate = remember { CategoryHoldGate() }
    val showFilters = hasQuery && !loading && !failed
    // The first category is fetched before the others. A tab opened while its first page is still
    // on the way has no page yet, which is not the same as a category with no matches.
    val scopePending = scope !in search.loadedScopes && search.searchPending
    // A failure replaces the list, so drop an in-flight page: a retry must not read its result set
    // as a page that just arrived.
    LaunchedEffect(failed) { if (failed) moreFocus.reset() }
    SidekitScaffold(
        title = query.ifBlank { resources.getString(R.string.action_search) },
        modifier = Modifier
            .dismissRowActionsOnVerticalKey(rows.bar)
            .consumeCategoryHoldRepeats(holdGate),
        actions = actions,
        options = sidetrackOptions(
            resources,
            searchInOption(onScopes, resources),
            onNowPlaying = onNowPlaying
        )
    ) { padding ->
        val listState = rememberLazyListState()
        rows.bar.DismissOnScroll(listState)
        val viewport = rememberSearchViewport(
            query = search.query,
            scope = scope,
            setScope = { scope = it },
            supportedScopes = supportedScopes,
            includedScopes = includedScopes,
            showFilters = showFilters,
            scopePending = scopePending,
            failed = failed,
            results = results,
            listState = listState,
            rows = rows,
            searchGutters = searchGutters,
            moreFocus = moreFocus,
            scopeFocus = filterFocus,
            gate = holdGate
        )
        // A new query opens from the top; a scope change is handled by the viewport, which also
        // keeps the cursor on the category row.
        LaunchedEffect(search.query) {
            moreFocus.reset()
            listState.scrollToItem(0)
        }
        if (!hasQuery) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                EmptyMessage(
                    resources.getString(R.string.search_hint_minimum),
                    hint = resources.getString(R.string.search_go_back)
                )
            }
            return@SidekitScaffold
        }
        if (failed || loading) {
            LoadSurface(
                loading = loading,
                loadingTitle = resources.getString(R.string.search_searching, query),
                modifier = Modifier.fillMaxSize().padding(padding),
                error = if (failed) search.searchError else null,
                errorTitle = resources.getString(R.string.search_failed)
            )
            return@SidekitScaffold
        }
        CategoryMediaList(
            padding = padding,
            listState = listState,
            rows = rows,
            gutters = searchGutters,
            saved = saved,
            playback = playback,
            actions = rowActions,
            items = results.itemsFor(scope),
            page = CategoryPageState(
                hasMore = scope in search.searchHasMore,
                morePending = scope in search.searchMorePending,
                moreFailed = search.searchMoreError(scope) != null,
                moreLabel = scope.more.asString(),
                onLoadMore = { onLoadMore(scope) }
            ),
            moreFocus = moreFocus,
            restoreFocusIndex = viewport.restoreFocusIndex,
            restoreFocus = viewport.restoreFocus,
            firstRowModifier = viewport.firstRowModifier,
            holdSwitch = viewport.holdSwitch,
            // Like the library, the category row is the first list item, so it scrolls away with
            // the content.
            categoryRow = { modifier ->
                Column(modifier) {
                    if (filterSummary != null) {
                        InfoLine(
                            text = InfoLineText(
                                resources.getString(R.string.search_in),
                                filterSummary
                            ),
                            // A row action bar owns the focus while it is open, like the category
                            // buttons below this line.
                            onClick = if (rows.bar.selection == null) onScopes else null,
                            onClickLabel = resources.getString(
                                R.string.a11y_change_search_categories
                            )
                        )
                    }
                    ContentFilterRow(
                        filters = SearchScope.entries,
                        selected = scope,
                        icon = { it.icon },
                        label = { it.label.resolve(resources) },
                        onSelect = viewport.switch,
                        focusRequesters = filterFocus,
                        // A row action bar owns the focus while it is open: leaving the category
                        // buttons focusable let touch-mode exit select one and dispose that very row.
                        acceptsFocus = rows.bar.selection == null,
                        // An unanswerable category stays for the row's shape but takes no click and no
                        // focus: it would only ever show an empty list.
                        enabled = { it in supportedScopes && it in search.searchScopes },
                        disabledLabel = {
                            resources.getString(
                                if (it in
                                    supportedScopes
                                ) {
                                    R.string.toggle_off
                                } else {
                                    R.string.filter_not_available
                                }
                            )
                        }
                    )
                }
            },
            // Search is about finding a result; the duration is not part of that decision and
            // costs the title a large part of the row.
            empty = { modifier ->
                if (scopePending) {
                    EmptyMessage(
                        resources.getString(R.string.search_searching, query),
                        modifier
                    )
                } else {
                    EmptyMessage(
                        scope.noResults(query).asString(),
                        modifier,
                        hint = resources.getString(R.string.search_try_another)
                    )
                }
            },
            showDuration = false
        )
    }
}

internal fun SearchResults.itemsFor(scope: SearchScope): List<Any> = when (scope) {
    SearchScope.Tracks -> tracks
    SearchScope.Artists -> artists
    SearchScope.Albums -> albums
    SearchScope.Playlists -> playlists
    SearchScope.Shows -> shows
}

internal fun SearchResults.sizeFor(scope: SearchScope): Int = itemsFor(scope).size

/** The same five glyphs as the Library row: the two rows are one decision. */
private val SearchScope.icon: SidekitIcon
    get() = when (this) {
        SearchScope.Tracks -> SidekitIcon.MusicNote2
        SearchScope.Playlists -> SidekitIcon.QueueMusic
        SearchScope.Albums -> SidekitIcon.Album
        SearchScope.Artists -> SidekitIcon.Artist
        SearchScope.Shows -> SidekitIcon.Mic
    }

/** Opens the category chooser from the results page without giving up the term being read. */
private fun searchInOption(onClick: () -> Unit, resources: android.content.res.Resources) =
    SideAction(
        key = "searchIn",
        label = resources.getString(R.string.search_in),
        icon = SidekitIcon.Search,
        onClick = onClick
    )
