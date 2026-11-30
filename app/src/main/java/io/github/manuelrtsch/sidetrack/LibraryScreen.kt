package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState

/**
 * The Library: one category at a time, chosen from a row of five square filter buttons under
 * the title. Moving focus across the row attaches that category's list, so the keypad can
 * browse the library without opening a second screen per category.
 */

@Composable
fun LibraryScreen(
    library: LibraryUiState,
    saved: SavedUiState,
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onFilter: (LibraryFilter) -> Unit,
    onTrack: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onPlaylist: (Playlist) -> Unit,
    onAlbum: (Album) -> Unit,
    onArtist: (Artist) -> Unit,
    onShow: (Show) -> Unit,
    /** Toggles the track's Liked Songs membership; the Liked list uses it as Unsave. */
    onToggleSavedTrack: (Track) -> Unit,
    onEnsureSavedTrack: (Track) -> Unit,
    onLoadMore: () -> Unit,
    onNowPlaying: () -> Unit,
    onRetry: () -> Unit,
    onCreatePlaylist: () -> Unit,
    canCreatePlaylist: Boolean,
    supportedFilters: Set<LibraryFilter> = LibraryFilter.entries.toSet(),
    onSaveCollection: (LibraryEntry) -> Unit = {},
    onFollow: (Artist) -> Unit = {},
    canFollow: Boolean = true,
    onQueueAlbum: (Album) -> Unit = {},
    onQueuePlaylist: (Playlist) -> Unit = {},
    onAddLatestShowToQueue: (Show) -> Unit = {},
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onSaveTo: ((Track) -> Unit)? = null,
    onUndoQueueReplace: () -> Unit = {},
    /** Warms a focused row's detail page; see [prefetchOnFocus]. */
    onPrefetch: (LibraryEntry) -> Unit = {}
) {
    val rows = rememberTrackRows(
        saved,
        onEnsureSavedTrack,
        onAddToQueue,
        onSaveTo = onSaveTo,
        // The Liked list is the one track list whose rows are all members already, so its
        // Membership verb is the way out rather than Save to.
        onUnsave = if (library.filter == LibraryFilter.LikedSongs) onToggleSavedTrack else null
    )
    // Artist and album rows own a gutter of their own: follow/radio and save/queue are list
    // verbs here, not destinations. Track rows keep their contextual bar, so the states never mix.
    val libraryGutters = rememberRowGutterState()
    val retryable = library.libraryItems.isEmpty() && library.libraryError != null
    val baseActions = remember(retryable, onRetry) {
        buildList {
            add(sidetrackBack("Home", onBack).first())
            // Try again is the second button on a failed page; Search keeps its usual place after
            // it, so the bar reads Back, retry, then the screen's normal action.
            if (retryable) add(retryAction(onRetry))
            add(SideAction("search", "Search", SidekitIcon.Search, motion = ActionMotion.Forward, onClick = onSearch))
        }
    }
    val actions = rowActionBarActions(
        rows.bar,
        sidetrackActions(chrome, onDismissNotice, onNowPlaying, onDismissNowPlaying, baseActions, onUndoQueueReplace)
    )
    // The gate outlives any one row: after a hold switches category, the list may rebuild and move
    // focus before the physical key comes up. The screen root uses the same gate to swallow the
    // repeats and the release so the category row cannot walk sideways through every category.
    val holdGate = remember { CategoryHoldGate() }
    SidekitScaffold(
        title = library.filter.label,
        modifier = Modifier
            .dismissRowActionsOnVerticalKey(rows.bar)
            .consumeCategoryHoldRepeats(holdGate),
        actions = actions,
        options = sidetrackOptions(
            // Creating a playlist is a per-service capability, and it only belongs on the
            // playlists category where the result would appear.
            playlistCreateOption(canCreatePlaylist, library.filter, onCreatePlaylist),
            onNowPlaying = onNowPlaying
        )
    ) { padding ->
        val listState = rememberLazyListState()
        rows.bar.DismissOnScroll(listState)
        val filter = library.filter
        val items = library.libraryItems
        val filterFocus = remember {
            LibraryFilter.entries.associateWith { FocusRequester() }
        }
        val moreFocus = rememberLoadMoreFocus()
        val loading = items.isEmpty() && library.libraryLoading
        val viewport = rememberLibraryViewport(
            library = library,
            listState = listState,
            rows = rows,
            libraryGutters = libraryGutters,
            filterFocus = filterFocus,
            moreFocus = moreFocus,
            supportedFilters = supportedFilters,
            gate = holdGate,
            onFilter = onFilter
        )
        val switchFilter = viewport.switchFilter
        val holdSwitch = viewport.holdSwitch
        val restoreFocus = viewport.restoreFocus
        val restoreFocusIndex = viewport.restoreFocusIndex
        val firstRowModifier = viewport.firstRowModifier
        if (items.isEmpty()) {
            // The filter row stays above the status block, and the block centres in what is left
            // of the page. It shrinks its record to fit; a full-size one would push the text off
            // the bottom under the five square filters.
            Column(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
                LibraryFilterRow(
                    filter,
                    switchFilter,
                    filterFocus,
                    supportedFilters = supportedFilters,
                    acceptsFocus = rows.bar.selection == null
                )
                Spacer(Modifier.height(SidekitTheme.spacing.pageGap))
                Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    LoadSurface(
                        loading = loading,
                        loadingTitle = "Loading ${filter.label.lowercase()}…",
                        error = library.libraryError,
                        errorTitle = "Couldn't load ${filter.label.lowercase()}",
                        emptyTitle = filter.empty,
                        emptyHint = "Search to find something to save"
                    )
                }
            }
        } else {
            // The filter row is the first list item, not a header above the list: it scrolls away
            // with the content and shares the list fade with the rows below it.
            LoadMoreFocus(
                moreFocus,
                listState,
                items.size,
                library.libraryMorePending,
                firstItemListIndex = FIRST_CONTENT_ROW_INDEX
            )
            val rowKeys = remember(items) { mediaRowKeys(items) }
            SidekitList(padding, state = listState) {
                item(key = "filters") {
                    LibraryFilterRow(
                        filter,
                        switchFilter,
                        filterFocus,
                        Modifier.listFade(listState, CATEGORY_ROW_LIST_INDEX)
                            .padding(bottom = SidekitTheme.spacing.pageGap),
                        supportedFilters,
                        acceptsFocus = rows.bar.selection == null
                    )
                }
                // The footer sits one slot past the last row, which is the category row plus the
                // page. Both offsets are computed here rather than carried in a counter: the lazy
                // DSL runs an item's content later, so a mutated index would fade by the wrong one.
                val moreIndex = FIRST_CONTENT_ROW_INDEX + items.size
                itemsIndexed(
                    items,
                    key = { index, _ -> rowKeys[index] },
                    contentType = { _, item -> mediaContentType(item) }
                ) { index, item ->
                    var modifier: Modifier = Modifier.listFade(listState, FIRST_CONTENT_ROW_INDEX + index)
                    if (index == 0) modifier = modifier.then(firstRowModifier)
                    val entry = item as? LibraryEntry
                    modifier = modifier.prefetchOnFocus(
                        key = rowKeys[index],
                        enabled = entry is Album || entry is Playlist || entry is Show
                    ) {
                        if (entry != null) onPrefetch(entry)
                    }
                    MediaListRow(
                        key = rowKeys[index],
                        item = item,
                        modifier = modifier,
                        bodyModifier = holdSwitch,
                        rows = rows,
                        gutters = libraryGutters,
                        playback = playback,
                        focusRequester = if (index == restoreFocusIndex) {
                            restoreFocus
                        } else {
                            moreFocus.requesterFor(index)
                        },
                        saved = saved,
                        onSaveCollection = onSaveCollection,
                        canFollow = canFollow,
                        onFollow = onFollow,
                        onQueueAlbum = onQueueAlbum,
                        onQueuePlaylist = onQueuePlaylist,
                        onAddLatestShowToQueue = onAddLatestShowToQueue,
                        onTrack = onTrack,
                        onPlaylist = onPlaylist,
                        onAlbum = onAlbum,
                        onArtist = onArtist,
                        onShow = onShow
                    )
                }
                if (library.libraryHasMore) {
                    item(key = "more") {
                        LoadMoreRow(
                            "Load more ${filter.label.lowercase()}",
                            library.libraryMorePending,
                            onLoadMore = {
                                moreFocus.onLoadMore(items.size)
                                onLoadMore()
                            },
                            Modifier.listFade(listState, moreIndex),
                            focusState = moreFocus,
                            failed = library.libraryMoreError != null
                        )
                    }
                }
            }
        }
    }
}
