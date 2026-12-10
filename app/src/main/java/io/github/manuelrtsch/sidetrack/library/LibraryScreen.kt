package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.ChromeUiState
import io.github.manuelrtsch.sidetrack.DismissOnScroll
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.LibraryUiState
import io.github.manuelrtsch.sidetrack.LoadSurface
import io.github.manuelrtsch.sidetrack.MediaRowActions
import io.github.manuelrtsch.sidetrack.PlaybackUiState
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.SavedUiState
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.asString
import io.github.manuelrtsch.sidetrack.chrome
import io.github.manuelrtsch.sidetrack.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.empty
import io.github.manuelrtsch.sidetrack.label
import io.github.manuelrtsch.sidetrack.library
import io.github.manuelrtsch.sidetrack.loadFailed
import io.github.manuelrtsch.sidetrack.loading
import io.github.manuelrtsch.sidetrack.more
import io.github.manuelrtsch.sidetrack.playback
import io.github.manuelrtsch.sidetrack.playlistCreateOption
import io.github.manuelrtsch.sidetrack.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.rememberTrackRows
import io.github.manuelrtsch.sidetrack.retryAction
import io.github.manuelrtsch.sidetrack.rowActionBarActions
import io.github.manuelrtsch.sidetrack.rowActions
import io.github.manuelrtsch.sidetrack.saved
import io.github.manuelrtsch.sidetrack.search
import io.github.manuelrtsch.sidetrack.sidetrackActions
import io.github.manuelrtsch.sidetrack.sidetrackBack
import io.github.manuelrtsch.sidetrack.sidetrackOptions
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState
import io.github.manuelrtsch.sidetrack.with

/**
 * The Library: one category at a time, chosen from a row of five square filter buttons under
 * the title. Moving focus across the row attaches that category's list, so the keypad can
 * browse the library without opening a second screen per category.
 */

@Composable
internal fun LibraryScreen(
    library: LibraryUiState,
    saved: SavedUiState,
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onFilter: (LibraryFilter) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onEnsureSavedTrack: (Track) -> Unit,
    onLoadMore: () -> Unit,
    onNowPlaying: () -> Unit,
    onRetry: () -> Unit,
    onCreatePlaylist: () -> Unit,
    canCreatePlaylist: Boolean,
    supportedFilters: Set<LibraryFilter> = LibraryFilter.entries.toSet(),
    /** The verbs a category row offers; see [MediaRowActions]. */
    rowActions: MediaRowActions = MediaRowActions(),
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onSaveTo: ((Track) -> Unit)? = null,
    onUndoQueueReplace: () -> Unit = {}
) {
    val rows = rememberTrackRows(
        saved,
        onEnsureSavedTrack,
        onAddToQueue,
        onSaveTo = onSaveTo
    )
    // Artist and album rows own a gutter of their own: follow/radio and save/queue are list
    // verbs here, not destinations. Track rows keep their contextual bar, so the states never mix.
    val libraryGutters = rememberRowGutterState()
    val resources = LocalContext.current.resources
    val retryable = library.libraryItems.isEmpty() && library.libraryError != null
    val baseActions = remember(retryable, onRetry) {
        buildList {
            add(sidetrackBack(resources.getString(R.string.action_home), onBack).first())
            // A failed page offers two buttons and no more: Back, and the way to try again. The
            // screen's own action waits until there is something to act on, because a button that
            // leads to an empty list is a second dead end beside the one being read.
            if (retryable) {
                add(retryAction(onRetry, resources))
            } else {
                add(SideAction("search", resources.getString(R.string.action_search), SidekitIcon.Search, motion = ActionMotion.Forward, onClick = onSearch))
            }
        }
    }
    val actions = rowActionBarActions(
        rows.bar,
        sidetrackActions(chrome, onDismissNotice, onNowPlaying, onDismissNowPlaying, baseActions, onUndoQueueReplace, resources = resources),
        resources = resources
    )
    // The gate outlives any one row: after a hold switches category, the list may rebuild and move
    // focus before the physical key comes up. The screen root uses the same gate to swallow the
    // repeats and the release so the category row cannot walk sideways through every category.
    val holdGate = remember { CategoryHoldGate() }
    SidekitScaffold(
        title = library.filter.label.asString(),
        modifier = Modifier
            .dismissRowActionsOnVerticalKey(rows.bar)
            .consumeCategoryHoldRepeats(holdGate),
        actions = actions,
        options = sidetrackOptions(
            resources,
            // Creating a playlist is a per-service capability, and it only belongs on the
            // playlists category where the result would appear.
            playlistCreateOption(canCreatePlaylist, library.filter, resources, onCreatePlaylist),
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
        val switchFilter = viewport.switch
        if (items.isEmpty()) {
            // The filter row stays above the status block, and the block centres in the region
            // left over: the weight carves that region out, the surface centres in it. The record
            // stays its one 128 dp size and the surface scrolls if the region is ever too short.
            Column(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
                LibraryFilterRow(
                    filter,
                    switchFilter,
                    filterFocus,
                    supportedFilters = supportedFilters,
                    acceptsFocus = rows.bar.selection == null
                )
                Spacer(Modifier.height(SidekitTheme.spacing.pageGap))
                LoadSurface(
                    loading = loading,
                    loadingTitle = filter.loading.asString(),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    error = library.libraryError,
                    errorTitle = filter.loadFailed.asString(),
                    emptyTitle = filter.empty.asString(),
                    emptyHint = resources.getString(R.string.library_search_hint)
                )
            }
        } else {
            CategoryMediaList(
                padding = padding,
                listState = listState,
                rows = rows,
                gutters = libraryGutters,
                saved = saved,
                playback = playback,
                actions = rowActions,
                items = items,
                page = CategoryPageState(
                    hasMore = library.libraryHasMore,
                    morePending = library.libraryMorePending,
                    moreFailed = library.libraryMoreError != null,
                    moreLabel = filter.more.asString(),
                    onLoadMore = onLoadMore
                ),
                moreFocus = moreFocus,
                restoreFocusIndex = viewport.restoreFocusIndex,
                restoreFocus = viewport.restoreFocus,
                firstRowModifier = viewport.firstRowModifier,
                holdSwitch = viewport.holdSwitch,
                // The filter row is the first list item, not a header above the list: it scrolls
                // away with the content and shares the list fade with the rows below it.
                categoryRow = { modifier ->
                    LibraryFilterRow(
                        filter,
                        switchFilter,
                        filterFocus,
                        modifier,
                        supportedFilters,
                        acceptsFocus = rows.bar.selection == null
                    )
                }
            )
        }
    }
}
