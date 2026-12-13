package io.github.manuelrtsch.sidetrack

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.ui.QueueReorderAutoScroll
import io.github.manuelrtsch.sidetrack.ui.longPressHaptic
import io.github.manuelrtsch.sidetrack.ui.queueReorderGestures
import io.github.manuelrtsch.sidetrack.ui.rememberQueueReorderState
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState
import io.github.manuelrtsch.sidetrack.ui.rememberSwipeRevealGroup
import io.github.manuelrtsch.sidetrack.ui.rowSubtext

@Composable
fun QueueScreen(
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    sleepTimerActive: Boolean = false,
    onBack: () -> Unit,
    onNowPlaying: () -> Unit,
    onSleepTimer: () -> Unit,
    onJump: (Int) -> Unit,
    onMoveUpcoming: (Int, Int) -> Unit,
    onCommitReorder: () -> Unit,
    onRemove: (Int) -> Int,
    onRestoreRemoved: (Int, MediaItem) -> Unit,
    onClearUpcoming: () -> List<MediaItem>,
    onRestoreUpcoming: (List<MediaItem>) -> Unit,
    onShuffle: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onKeypadBackOverride: ((() -> Boolean)?) -> Unit = {},
    onUndoQueueReplace: () -> Unit = {}
) {
    val resources = LocalContext.current.resources
    // Restoring the cleared queue brings back rows that did not exist a moment ago, so their keys
    // are only known once they are composed. Park the cursor on the first of them then.
    var focusRestoredTail by remember { mutableStateOf(false) }
    // Above the scaffold because its key handler needs them, and the rows share the same list state.
    val listState = rememberLazyListState()
    val rowActions = rememberRowActionBarState()
    rowActions.DismissOnScroll(listState)
    val reorder = rememberQueueReorderState(listState)
    // Touch swipes and the keypad gutter share the right edge: one group lets a keypad move dismiss
    // an open swipe instead of leaving two action buttons on screen.
    val swipes = rememberSwipeRevealGroup()
    val hasUpcoming = playback.upcoming.isNotEmpty()
    val hasCurrent = playback.current != null
    // Saved: a return from another page must still draw the upcoming rows it had.
    var shownUpcoming by rememberSaveable { mutableStateOf(CATALOG_PAGE_SIZE) }
    val visibleUpcoming = remember(playback.upcoming, shownUpcoming) {
        playback.upcoming.take(shownUpcoming)
    }
    val canReorder = visibleUpcoming.size > 1
    // Current row, then the Up next header when there is a tail. The header is the visible home of
    // shuffle state, and its own top padding is the separation from the now-playing row.
    val currentRow = if (hasCurrent) 1 else 0
    val queueHeader = if (hasUpcoming) 1 else 0
    val firstQueueItem = currentRow + queueHeader
    // Keys are the entry's identity, not its position, so a row that moves keeps its node, its
    // gesture and its focus. Duplicates would otherwise be named by their rank and swap names
    // when one crosses the other.
    val entryKeys = remember { StableRowKeys() }
    val upcomingKeys = remember(visibleUpcoming) { entryKeys.keys(visibleUpcoming) }
    // The rows' identities move with the rows, so a duplicate crossing its twin does not rename
    // either of them and a drag keeps its node. Every move goes through here for that reason.
    val moveUpcoming: (Int, Int) -> Unit = { from, to ->
        entryKeys.move(from, to)
        onMoveUpcoming(from, to)
    }
    // Keyed, not indexed: a shuffle or a move changes every index while the row under the focus ring
    // stays the same. The list's gutter state owns it, so the settle, the swipe and the square's own
    // focus behave exactly as they do on every other row list.
    val gutters = rememberRowGutterState(listState)
    // Remove, clear and reorder leave nothing focused. The list must not pick a neighbour on its
    // own: a keypad user should have to choose the next row explicitly.
    var clearFocusPending by remember { mutableStateOf(false) }
    val currentFocus = remember { FocusRequester() }
    val firstUpcomingFocus = remember { FocusRequester() }
    val moreFocus = rememberLoadMoreFocus()
    val focusManager = LocalFocusManager.current
    // The rows publish their keys into the bar's registry, so a closed offer can put the cursor back
    // on the row it was about without the screen naming a requester.
    LaunchedEffect(focusRestoredTail, upcomingKeys) {
        if (!focusRestoredTail || upcomingKeys.isEmpty()) return@LaunchedEffect
        focusRestoredTail = false
        rowActions.rows.request(upcomingKeys.first())
    }
    // Coming back from Now Playing or from a row's Save to is not a new visit: the queue keeps the
    // row the cursor was on, and what it was scrolled to. A queue opened fresh still starts on the
    // track playing now (or on the first row when nothing is).
    val placeQueueCursor: () -> Unit = {
        if (playback.current != null) {
            runCatching { currentFocus.requestFocus() }
        } else if (upcomingKeys.isNotEmpty()) {
            runCatching { firstUpcomingFocus.requestFocus() }
        }
        Unit
    }
    rememberReturnPosition(
        listState = listState,
        identity = "queue",
        rowKeys = upcomingKeys,
        cursorKey = gutters.focusedKey,
        requestRow = rowActions.rows::request,
        entryFocus = placeQueueCursor,
        unnamedFocus = placeQueueCursor,
        firstRowIndex = firstQueueItem
    )
    LaunchedEffect(clearFocusPending) {
        if (!clearFocusPending) return@LaunchedEffect
        withFrameNanos { }
        clearFocusPending = false
        runCatching { focusManager.clearFocus(force = true) }
    }
    // A keypad move away from the swiped row dismisses the touch action. If the move lands on the
    // swiped row itself the swipe stays, because it is still the row the user is on.
    LaunchedEffect(gutters.focusedKey) {
        val open = swipes.openKey
        if (open != null && open != gutters.focusedKey) swipes.closeAll()
    }
    // A row can disappear while its swipe is open (playback moves on, another surface clears the
    // queue). Drop the stale key so it cannot keep every gutter suppressed.
    LaunchedEffect(swipes.openKey, upcomingKeys) {
        val open = swipes.openKey
        if (open != null && upcomingKeys.none { it == open }) swipes.closeAll()
    }
    val mode = rememberQueueReorderMode(
        reorder = reorder,
        listState = listState,
        rowActions = rowActions,
        gutters = gutters,
        swipes = swipes,
        currentId = playback.current?.id,
        upcomingKeys = upcomingKeys,
        visibleUpcomingSize = visibleUpcoming.size,
        firstQueueItem = firstQueueItem,
        canReorder = canReorder,
        moveUpcoming = moveUpcoming,
        onCommitReorder = onCommitReorder,
        requestClearFocus = { clearFocusPending = true }
    )
    val back = remember { sidetrackBack(resources.getString(R.string.action_back), onBack).first() }
    // Removing offers Undo in the bar but drops the focus: the list must not choose a neighbour for
    // the user. The index identifies the occurrence, so duplicates are safe.
    val removeFromQueue: (Int, MediaItem) -> Unit = { index, item ->
        // Both keys are read before the list changes: after the removal the row is where the
        // neighbour now is, and nothing is left to look up.
        val key = upcomingKeys.getOrNull(index)
        val neighbour = upcomingKeys.getOrNull(index + 1) ?: upcomingKeys.getOrNull(index - 1)
        val removed = onRemove(index)
        if (removed >= 0) {
            // The identity travels with the offer, so a restore brings the row back as itself and
            // the cursor can still find it by [key].
            val id = entryKeys.take(removed)
            rowActions.showRestore(
                PendingRestore(
                    label = UiText.of(R.string.action_restore_track),
                    description = UiText.of(R.string.a11y_restore_title_to_queue, item.title),
                    returnKey = key,
                    neighbourKey = neighbour,
                    onClick = {
                        entryKeys.give(removed, id, item)
                        onRestoreRemoved(removed, item)
                    }
                )
            )
            gutters.focusedKey = null
            clearFocusPending = true
        }
    }
    val clearUpcoming: () -> Unit = {
        rowActions.close()
        val cleared = onClearUpcoming()
        rowActions.showRestore(
            PendingRestore(
                label = UiText.of(R.string.prompt_restore_queue),
                description = UiText.of(R.string.a11y_restore_queue_cleared),
                onClick = {
                    // The rows come back without keys yet, so the effect above picks the first one
                    // up once they are composed.
                    focusRestoredTail = cleared.isNotEmpty()
                    onRestoreUpcoming(cleared)
                }
            )
        )
        gutters.focusedKey = null
        clearFocusPending = true
    }
    val openRowActions: (Int, MediaItem) -> Unit = openRowActions@{ index, item ->
        // A stale slot opens nothing: the index belongs to the composition that drew the row.
        val key = upcomingKeys.getOrNull(index) ?: return@openRowActions
        gutters.focusedKey = key
        rowActions.show(
            RowActionSelection(
                key = key,
                title = item.title,
                actions = rowActions(
                    if (canReorder) moveRowAction(item.title) { mode.start(index) } else null,
                    removeFromQueueRowAction(item.title) { removeFromQueue(index, item) }
                )
            )
        )
    }
    // The bar keeps the screen's own controls, Back and the Shuffle toggle; everything that leads
    // elsewhere, including the destructive action, lives in Options, so no button sits in two places.
    val shuffleAction = if (playback.upcoming.size > 1 && !mode.active) {
        toggleAction(
            key = "shuffle",
            icon = SidekitIcon.Shuffle,
            offLabel = resources.getString(R.string.a11y_shuffle_off),
            onLabel = resources.getString(R.string.a11y_shuffle_on),
            on = playback.shuffle,
            onClick = onShuffle
        )
    } else {
        null
    }
    // The queue's own top row is the current item, so the now-playing confirmation would only
    // repeat it. Errors and confirmations still replace the bar.
    val normal = sidetrackActions(
        chrome,
        onDismissNotice,
        onNowPlaying,
        onDismissNowPlaying,
        listOfNotNull(back, shuffleAction),
        onUndoQueueReplace,
        resources = LocalContext.current.resources,
        showNowPlayingNotice = false
    )
    // The bar owns the offer, its window and the cursor's way back on every screen that takes an
    // edit back, so the queue only says what came off and how it returns.
    val actions = if (mode.active) {
        reorderBarActions(resources, mode.cancel, mode.finish)
    } else {
        rowActionBarActions(rowActions, normal, resources)
    }
    // Reordering is a list mode, not a row menu: Options holds the destinations and the clear action,
    // while the toggle it would otherwise hold sits in the bar itself.
    val clearOption = if (hasUpcoming && !mode.active) {
        SideAction(
            key = "clearUpcoming",
            label = resources.getString(R.string.action_clear),
            icon = SidekitIcon.DeleteForever,
            tone = ActionTone.Destructive,
            contentDescription = resources.getString(R.string.a11y_clear_queue),
            onClick = clearUpcoming
        )
    } else {
        null
    }
    val options = if (mode.active) {
        emptyList()
    } else {
        sidetrackOptions(
            resources,
            sleepTimerOption(sleepTimerActive, resources, onSleepTimer),
            clearOption
        )
    }
    SidekitScaffold(
        title = resources.getString(R.string.queue_title),
        // While reordering, Up/Down nudge the drop slot and Confirm drops. Left/Right are swallowed
        // so focus cannot wander off the lifted row and leave it stranded; Back cancels through the
        // BackHandler below.
        modifier = Modifier
            .dismissRowActionsOnVerticalKey(rowActions)
            .onPreviewKeyEvent { event ->
                mode.active && queueReorderKey(event, reorder, moveUpcoming, mode.finish)
            },
        actions = actions,
        options = options
    ) { padding ->
        val view = LocalView.current
        QueueReorderAutoScroll(reorder, moveUpcoming)
        // Keep the focused or moved row in view, parked one place down rather than at the very top
        // so the track it is about to pass stays visible above it (at the head of the queue that
        // neighbour is the now-playing row). The band owns the scroll so one step reads as a
        // sequence: the row that lost focus settles its gutter, then the list glides, then the
        // next row's square arrives. A held key parks in the same frame instead, so the focus
        // never outruns the list.
        val band = rememberQueueRowBand(padding, listState, gutters, firstQueueItem)
        val keepRowInBand: (Int, Any) -> Unit = { index, key -> band.keep(index, key) }
        val keepInView = if (mode.active) reorder.to else -1
        SideEffect { band.trackLift(keepInView) }
        // A mode's left action is Cancel, not Back. Claim the keypad Back key while either mode
        // is open so it closes the mode instead of popping the queue.
        DisposableEffect(mode.active, rowActions.selection, onKeypadBackOverride) {
            when {
                mode.active -> onKeypadBackOverride {
                    mode.cancel()
                    true
                }

                rowActions.selection != null -> onKeypadBackOverride {
                    rowActions.close()
                    true
                }

                else -> onKeypadBackOverride(null)
            }
            onDispose { onKeypadBackOverride(null) }
        }
        // The keypad lift commits as it steps, so cancelling is a move back to where it started.
        BackHandler(enabled = mode.active) { mode.cancel() }
        BackHandler(enabled = rowActions.selection != null) { rowActions.close() }
        // Nothing at all: the screen is the empty state, so the queue is not drawn around a block.
        if (!hasCurrent && !hasUpcoming) {
            StatusScreen(
                resources.getString(R.string.queue_empty),
                Modifier.fillMaxSize().padding(padding),
                hint = resources.getString(R.string.queue_empty_hint)
            )
            return@SidekitScaffold
        }
        LoadMoreFocus(
            moreFocus,
            listState,
            visibleUpcoming.size,
            loading = false,
            firstItemListIndex = firstQueueItem
        )
        val current = playback.current
        // A playing row with nothing up next is not a list item. A LazyColumn item measures with
        // an unbounded height, so the same block pinned itself to the top of the leftover instead
        // of centring in it. Take the one row out of the list and let the block have the rest.
        if (current != null && !hasUpcoming) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                MediaRow(
                    current,
                    Modifier.focusRequester(currentFocus),
                    subtext = rowSubtext(resources.getString(R.string.now_playing)),
                    audio = playback.audioFor(current),
                    onClick = onNowPlaying
                )
                StatusScreen(
                    resources.getString(R.string.queue_empty),
                    Modifier.weight(1f),
                    hint = resources.getString(R.string.queue_empty_playing_hint)
                )
            }
            return@SidekitScaffold
        }
        // Remembered on the collaborators alone: the values that change per frame go through bind,
        // as snapshot state the rows read, so a new current or a focus move no longer rebuilds the
        // host and invalidates every row handed it.
        val queueRowHost =
            remember(
                listState,
                reorder,
                swipes,
                rowActions,
                gutters,
                firstUpcomingFocus,
                moreFocus
            ) {
                QueueRowHost(
                    listState = listState,
                    reorder = reorder,
                    swipes = swipes,
                    rowActions = rowActions,
                    gutters = gutters,
                    firstUpcomingFocus = firstUpcomingFocus,
                    moreFocus = moreFocus
                )
            }
        queueRowHost.bind(
            firstQueueItem = firstQueueItem,
            reorderMode = mode.active,
            current = current,
            lastIndex = visibleUpcoming.lastIndex,
            keepRowInBand = keepRowInBand,
            openRowActions = openRowActions,
            onJump = onJump
        )
        // The lift is one gesture on the list, not one per row: a row leaves composition as
        // soon as the list scrolls it out, and its gesture would end the drag with it.
        val reorderGestures = Modifier.queueReorderGestures(
            state = reorder,
            firstItem = firstQueueItem,
            count = visibleUpcoming.size,
            onPickUp = {
                swipes.closeAll()
                rowActions.close()
                view.longPressHaptic()
            },
            onDrop = moveUpcoming,
            onDropEnd = { if (!mode.active) onCommitReorder() }
        )
        SidekitList(padding, modifier = reorderGestures, state = listState, focusScroll = false) {
            if (current != null) {
                item(key = "current") {
                    MediaRow(
                        current,
                        Modifier
                            .listFade(listState, 0)
                            .focusRequester(currentFocus)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    gutters.focusedKey = null
                                    band.keepKey("current")
                                }
                            },
                        subtext = rowSubtext(resources.getString(R.string.now_playing)),
                        audio = playback.audioFor(current),
                        onClick = onNowPlaying
                    )
                }
            }
            if (hasUpcoming) {
                item(key = "queueHeader") {
                    QueueSectionHeader(
                        count = playback.upcoming.size,
                        shuffled = playback.shuffle
                    )
                }
                itemsIndexed(
                    visibleUpcoming,
                    key = { index, _ -> upcomingKeys[index] },
                    contentType = { _, item -> mediaContentType(item) }
                ) { index, item ->
                    QueueUpcomingRow(
                        index = index,
                        item = item,
                        key = upcomingKeys[index],
                        host = queueRowHost
                    )
                }
                if (playback.upcoming.size > visibleUpcoming.size) {
                    item(key = "queueMore") {
                        LoadMoreRow(
                            resources.getString(R.string.queue_more),
                            loading = false,
                            onLoadMore = {
                                moreFocus.onLoadMore(visibleUpcoming.size)
                                shownUpcoming += CATALOG_PAGE_SIZE
                            },
                            modifier = Modifier
                                .listFade(listState, firstQueueItem + visibleUpcoming.size)
                                .onFocusChanged { if (it.hasFocus) band.keepKey("queueMore") },
                            focusState = moreFocus
                        )
                    }
                } else {
                    item(key = "egg") {
                        EndOfListEgg(playback.upcoming.size)
                    }
                }
            }
        }
    }
}
