package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.LoadSurface
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.DismissOnScroll
import io.github.manuelrtsch.sidetrack.core.LibraryUiState
import io.github.manuelrtsch.sidetrack.core.MediaRowActions
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.asString
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loadFailed
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.mediaRowKey
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.orderTitle
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.playlistCreateOption
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.rememberTrackRows
import io.github.manuelrtsch.sidetrack.core.reorderOption
import io.github.manuelrtsch.sidetrack.core.resetOrderOption
import io.github.manuelrtsch.sidetrack.core.resolve
import io.github.manuelrtsch.sidetrack.core.retryAction
import io.github.manuelrtsch.sidetrack.core.rowActionBarActions
import io.github.manuelrtsch.sidetrack.core.rowActions
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.library.moveLibraryOrder
import io.github.manuelrtsch.sidetrack.library.orderLibraryItems
import io.github.manuelrtsch.sidetrack.library.orderedItems
import io.github.manuelrtsch.sidetrack.ui.ListReorderAutoScroll
import io.github.manuelrtsch.sidetrack.ui.ReorderCursorHome
import io.github.manuelrtsch.sidetrack.ui.ReorderCursorReturn
import io.github.manuelrtsch.sidetrack.ui.ReorderFinish
import io.github.manuelrtsch.sidetrack.ui.ReorderInitialFocus
import io.github.manuelrtsch.sidetrack.ui.ReorderLiftScroll
import io.github.manuelrtsch.sidetrack.ui.ReorderModeBackHandler
import io.github.manuelrtsch.sidetrack.ui.isConfirmKey
import io.github.manuelrtsch.sidetrack.ui.listReorderKey
import io.github.manuelrtsch.sidetrack.ui.longPressHaptic
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListReorderState
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState
import io.github.manuelrtsch.sidetrack.ui.reorderModeActions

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
    onUndoQueueReplace: () -> Unit = {},
    /** Persists one category's hand-picked order when the mode closes with Done. */
    onSaveOrder: (List<String>) -> Unit = {},
    /** Clears one category's saved order from the reorder mode's Options. */
    onResetOrder: () -> Unit = {},
    onKeypadBackOverride: ((() -> Boolean)?) -> Unit = {}
) {
    val resources = LocalContext.current.resources
    val filter = library.filter
    val listState = rememberLazyListState()
    val reorder = rememberListReorderState(listState)
    var reorderMode by remember { mutableStateOf(false) }
    // The mode drafts keys, not items: a provider refresh replaces item instances, and projecting
    // the live source through the draft keeps every placed row where the user put it.
    var draftKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    // A reset is a draft edit like a move: Done commits it by clearing the mask, Cancel drops it.
    var resetDraft by remember { mutableStateOf(false) }
    // The draft's own "was anything changed" flag. The reorder state resets its own flag when a
    // touch takes a keypad lift over, so the screen keeps the one Done reads.
    var orderChanged by remember { mutableStateOf(false) }
    var cursorHome by remember { mutableStateOf<ReorderCursorHome?>(null) }
    // The row the mode opens on. It is focused like any other row, but not lifted: the mode has
    // begun, the user has not picked a row yet.
    var entryFocusKey by remember { mutableStateOf<Any?>(null) }
    var clearFocusPending by remember { mutableStateOf(false) }
    val focusManager: FocusManager = LocalFocusManager.current
    val view = LocalView.current
    val baseItems = library.libraryItems
    val items = remember(baseItems, draftKeys, reorderMode) {
        if (reorderMode) orderLibraryItems(baseItems, draftKeys) else baseItems
    }
    val rows = rememberTrackRows(
        saved,
        onEnsureSavedTrack,
        onAddToQueue,
        onSaveTo = onSaveTo
    )
    // Artist and album rows own a gutter of their own: follow/radio and save/queue are list
    // verbs here, not destinations. Track rows keep their contextual bar, so the states never mix.
    val libraryGutters = rememberRowGutterState()
    // The full loaded source, ordered by the draft, so Done can save the rows the page is not
    // currently drawing as well as the ones it is.
    val orderedSource: () -> List<Any> = {
        library.libraryPages[filter]?.let { orderLibraryItems(it.items, draftKeys) } ?: items
    }
    val moveDraft: (Int, Int) -> Unit = { from, to ->
        resetDraft = false
        orderChanged = true
        draftKeys = moveLibraryOrder(draftKeys, from, to)
    }
    // Picking a row up is the mode's second step: the first row is merely focused when the mode
    // opens, and only a press (or a tap) turns that focus into the reorder lift. A second press on
    // the lifted row puts it down where it stands, without leaving the mode.
    val pickUpByKey: (String) -> Unit = { key ->
        if (reorderMode) {
            if (reorder.isLifted(key)) {
                reorder.end()
            } else {
                val index = items.indexOfFirst { mediaRowKey(it) == key }
                if (index >= 0) {
                    rows.bar.close()
                    libraryGutters.touchDismissed()
                    val offset = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.key == key }
                        ?.offset ?: 0
                    reorder.begin(
                        index,
                        items.size,
                        offset.toFloat(),
                        keypad = true,
                        key = key,
                        firstItem = FIRST_CONTENT_ROW_INDEX
                    )
                }
            }
        }
    }
    // Enter presses the row the cursor is on. The fallback keeps a mode opened without a row focus
    // (the Options key closes into the bar on some keypads) from becoming a dead end.
    val liftFocusedRow: () -> Boolean = {
        val focused = (rows.focus.focusedKey ?: libraryGutters.focusedKey)?.toString()
        val key = focused?.takeIf { candidate -> items.any { mediaRowKey(it) == candidate } }
            ?: items.firstOrNull()?.let(::mediaRowKey)
        if (key != null) pickUpByKey(key)
        key != null
    }
    val startReorder: () -> Unit = {
        if (!reorderMode && items.size > 1) {
            rows.bar.close()
            // The cursor was in Options, not on the row its memory still names: drop both memories
            // so opening the mode always asks the first row for the focus instead of believing it
            // is already there. Track rows and collection rows publish into two different states.
            rows.focus.focusedKey = null
            libraryGutters.focusedKey = null
            rows.focus.touchDismissed()
            libraryGutters.touchDismissed()
            // Track rows keep their own gutter state, so both have to stay shut in the mode.
            rows.focus.suspended = true
            libraryGutters.suspended = true
            val keys = items.map(::mediaRowKey)
            draftKeys = keys
            resetDraft = false
            orderChanged = false
            reorderMode = true
            // The mode opens on the head of the category, like the queue's head: a row is focused
            // without being lifted, and the title says which list is being arranged.
            entryFocusKey = keys.first()
            listState.requestScrollToItem(FIRST_CONTENT_ROW_INDEX)
        }
    }
    // Leaving the mode hands the cursor to the row it was about, at the slot the row now stands
    // in. A lift that names no row leaves nothing focused: the list must not choose a neighbour.
    val leaveReorderMode: (ReorderCursorHome?) -> Unit = { home ->
        reorder.end()
        reorderMode = false
        entryFocusKey = null
        draftKeys = emptyList()
        resetDraft = false
        orderChanged = false
        rows.focus.suspended = false
        libraryGutters.suspended = false
        cursorHome = home
        if (home == null) clearFocusPending = true
    }
    val finishReorder: () -> Unit = {
        if (reorderMode) {
            // Only a real move or a reset writes. Done without either must leave an existing mask
            // alone instead of rewriting it from the rows that happen to be loaded.
            val moved = orderChanged
            val clearing = resetDraft
            val keys = orderedSource().map(::mediaRowKey)
            val key = reorder.liftedKey()
            val placed = reorder.from
            leaveReorderMode(
                if (key != null &&
                    placed != null
                ) {
                    ReorderCursorHome(key, placed)
                } else {
                    null
                }
            )
            when {
                clearing -> onResetOrder()
                moved -> onSaveOrder(keys)
            }
        }
    }
    val cancelReorder: () -> Unit = {
        if (reorderMode) {
            val key = reorder.liftedKey()
            val origin = reorder.origin
            leaveReorderMode(
                if (key != null &&
                    origin >= 0
                ) {
                    ReorderCursorHome(key, origin)
                } else {
                    null
                }
            )
        }
    }
    // Reset drafts the provider order and stays in the mode, so Done commits the clear and Cancel
    // still restores the order the category had. It drops any lift and puts the cursor back on the
    // head, because a reset is not a row being moved.
    val resetReorder: () -> Unit = {
        if (reorderMode) {
            val provider = library.libraryPages[filter]?.orderedItems(emptyList()).orEmpty()
            val keys = provider.map(::mediaRowKey)
            if (keys.size > 1) {
                reorder.end()
                draftKeys = keys
                resetDraft = true
                orderChanged = false
                entryFocusKey = keys.first()
                listState.requestScrollToItem(FIRST_CONTENT_ROW_INDEX)
            }
        }
    }
    LaunchedEffect(clearFocusPending) {
        if (!clearFocusPending) return@LaunchedEffect
        withFrameNanos { }
        clearFocusPending = false
        runCatching { focusManager.clearFocus(force = true) }
    }
    ReorderInitialFocus(
        key = entryFocusKey,
        listState = listState,
        firstItem = FIRST_CONTENT_ROW_INDEX,
        focusedKey = { rows.focus.focusedKey ?: libraryGutters.focusedKey },
        requestRow = rows.bar.rows::request,
        onHandled = { entryFocusKey = null }
    )
    val liftedKey = reorder.liftedKey()
    // The bar the mode replaced keeps the cursor for the frame it leaves in, so the row is asked
    // once the frame that moved it has been applied. Keyed by the row, not the slot.
    LaunchedEffect(reorderMode, liftedKey, reorder.from) {
        if (!reorderMode || liftedKey == null) return@LaunchedEffect
        withFrameNanos { }
        if (libraryGutters.focusedKey != liftedKey) rows.bar.rows.request(liftedKey)
    }
    // A reorder must not survive the list changing underneath it. If the lifted row is gone, the
    // draft's indices no longer name anything the user chose: close with what was placed.
    LaunchedEffect(reorderMode, items, liftedKey) {
        if (!reorderMode || liftedKey == null) return@LaunchedEffect
        if (items.none { mediaRowKey(it) == liftedKey.toString() }) finishReorder()
    }
    DisposableEffect(reorderMode, onKeypadBackOverride) {
        if (reorderMode) {
            onKeypadBackOverride {
                cancelReorder()
                true
            }
        } else {
            onKeypadBackOverride(null)
        }
        onDispose { onKeypadBackOverride(null) }
    }
    ReorderModeBackHandler(active = reorderMode, onCancel = cancelReorder)
    ReorderCursorReturn(
        home = cursorHome,
        listState = listState,
        firstItem = FIRST_CONTENT_ROW_INDEX,
        focusedKey = { libraryGutters.focusedKey },
        requestRow = rows.bar.rows::request,
        publishFocus = libraryGutters::rowFocused,
        onHandled = { cursorHome = null }
    )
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
                add(
                    SideAction(
                        "search",
                        resources.getString(R.string.action_search),
                        SidekitIcon.Search,
                        motion = ActionMotion.Forward,
                        onClick = onSearch
                    )
                )
            }
        }
    }
    val actions = if (reorderMode) {
        reorderModeActions(ReorderFinish.Ordering, cancelReorder, finishReorder)
    } else {
        rowActionBarActions(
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
    }
    // The mode owns the list, so a tap on a row must not leave for a collection page. The gutter
    // is suspended too, which leaves the row body as the only touch target the gesture uses.
    val listRowActions = if (reorderMode) remember { MediaRowActions() } else rowActions
    // The gate outlives any one row: after a hold switches category, the list may rebuild and move
    // focus before the physical key comes up. The screen root uses the same gate to swallow the
    // repeats and the release so the category row cannot walk sideways through every category.
    val holdGate = remember { CategoryHoldGate() }
    // Options holds at most two entries. Playlists already spend one on New playlist, so the
    // Now Playing shortcut yields to Reorder there; every other category keeps it.
    val createAction = playlistCreateOption(canCreatePlaylist, filter, resources, onCreatePlaylist)
    val reorderAction = if (reorderMode) {
        null
    } else {
        reorderOption(
            items.size,
            resources,
            startReorder
        )
    }
    val resetAction = if (reorderMode) resetOrderOption(filter, resources, resetReorder) else null
    val options = if (reorderMode) {
        listOfNotNull(resetAction)
    } else {
        sidetrackOptions(
            resources,
            createAction,
            reorderAction,
            onNowPlaying = if (createAction != null && reorderAction != null) null else onNowPlaying
        )
    }
    SidekitScaffold(
        title = if (reorderMode) {
            resources.getString(R.string.order_title, filter.orderTitle.resolve(resources))
        } else {
            filter.label.asString()
        },
        modifier = Modifier
            .dismissRowActionsOnVerticalKey(rows.bar)
            .consumeCategoryHoldRepeats(holdGate)
            .onPreviewKeyEvent { event ->
                when {
                    !reorderMode -> false

                    // Before a lift, Enter picks the focused row up; the D-pad still walks the
                    // rows, so every row is reachable before and after a drop.
                    !reorder.active -> if (isConfirmKey(event)) liftFocusedRow() else false

                    else -> listReorderKey(event, reorder, moveDraft) { reorder.end() }
                }
            },
        actions = actions,
        options = options
    ) { padding ->
        rows.bar.DismissOnScroll(listState)
        val filterFocus = remember {
            LibraryFilter.entries.associateWith { FocusRequester() }
        }
        val moreFocus = rememberLoadMoreFocus()
        val loading = items.isEmpty() && library.libraryLoading
        ListReorderAutoScroll(reorder, moveDraft)
        // The list walks after a keypad lift, the way the queue's does: the row above the lifted one
        // is parked at the top, so the row — the mode's focus target, and the only thing that says
        // which row the arrows move — stays composed however far a held key carries it.
        ReorderLiftScroll(listState, FIRST_CONTENT_ROW_INDEX, if (reorderMode) reorder.to else -1)
        // One cursor for the whole list: the category row at index 0, the page's rows below it. The
        // row is chrome above the run, so a hold stops on the first row and a fresh press climbs.
        val cursor = rememberListCursor(
            padding = padding,
            listState = listState,
            gutters = listOf(libraryGutters),
            topChrome = 1
        )
        val viewport = rememberLibraryViewport(
            library = library,
            listState = listState,
            cursor = cursor,
            rows = rows,
            libraryGutters = libraryGutters,
            filterFocus = filterFocus,
            moreFocus = moreFocus,
            supportedFilters = supportedFilters,
            gate = holdGate,
            // A category switch during the mode would leave the draft pointing at another list.
            // The mode ends only through Cancel, Done or Reset.
            onFilter = { next -> if (!reorderMode) onFilter(next) }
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
                    acceptsFocus = rows.bar.selection == null && !reorderMode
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
                cursor = cursor,
                rows = rows,
                gutters = libraryGutters,
                saved = saved,
                playback = playback,
                actions = listRowActions,
                items = items,
                page = CategoryPageState(
                    hasMore = library.libraryHasMore && !reorderMode,
                    morePending = library.libraryMorePending,
                    moreFailed = library.libraryMoreError != null,
                    moreLabel = filter.more.asString(),
                    onLoadMore = onLoadMore
                ),
                reorder = if (reorderMode) reorder else null,
                onReorderMove = moveDraft,
                onReorderPickUp = {
                    rows.bar.close()
                    libraryGutters.touchDismissed()
                    view.longPressHaptic()
                },
                onReorderClick = { item ->
                    pickUpByKey(mediaRowKey(item))
                },
                moreFocus = moreFocus,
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
                        acceptsFocus = rows.bar.selection == null && !reorderMode
                    )
                }
            )
        }
    }
}
