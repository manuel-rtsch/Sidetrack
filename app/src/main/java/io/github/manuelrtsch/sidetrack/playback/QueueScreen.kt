package io.github.manuelrtsch.sidetrack.playback

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.EndOfListEgg
import io.github.manuelrtsch.sidetrack.app.StatusScreen
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.DismissOnScroll
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.MediaRow
import io.github.manuelrtsch.sidetrack.core.PendingRestore
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.RowActionSelection
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.StableRowKeys
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.delete
import io.github.manuelrtsch.sidetrack.core.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.mediaContentType
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.moveRowAction
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.rememberReturnPosition
import io.github.manuelrtsch.sidetrack.core.rememberRowActionBarState
import io.github.manuelrtsch.sidetrack.core.removeFromQueueRowAction
import io.github.manuelrtsch.sidetrack.core.rowActionBarActions
import io.github.manuelrtsch.sidetrack.core.rowActions
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.core.sleepTimerOption
import io.github.manuelrtsch.sidetrack.core.toggleAction
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.github.manuelrtsch.sidetrack.ui.ListItemRequester
import io.github.manuelrtsch.sidetrack.ui.ListReorderAutoScroll
import io.github.manuelrtsch.sidetrack.ui.ReorderCursorHome
import io.github.manuelrtsch.sidetrack.ui.ReorderCursorReturn
import io.github.manuelrtsch.sidetrack.ui.ReorderFinish
import io.github.manuelrtsch.sidetrack.ui.ReorderLift
import io.github.manuelrtsch.sidetrack.ui.ReorderLiftScroll
import io.github.manuelrtsch.sidetrack.ui.ReorderModeBackHandler
import io.github.manuelrtsch.sidetrack.ui.declare
import io.github.manuelrtsch.sidetrack.ui.listCursorItem
import io.github.manuelrtsch.sidetrack.ui.listCursorKeys
import io.github.manuelrtsch.sidetrack.ui.listReorderGestures
import io.github.manuelrtsch.sidetrack.ui.listReorderKey
import io.github.manuelrtsch.sidetrack.ui.longPressHaptic
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListReorderState
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState
import io.github.manuelrtsch.sidetrack.ui.rememberSwipeRevealGroup
import io.github.manuelrtsch.sidetrack.ui.reorderModeActions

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
    var reorderMode by remember { mutableStateOf(false) }
    // Restoring the cleared queue brings back rows that did not exist a moment ago, so their keys
    // are only known once they are composed. Park the cursor on the first of them then.
    var focusRestoredTail by remember { mutableStateOf(false) }
    // What the keypad lift started against. If it no longer holds, the slot it names has another
    // row in it, so the mode abandons instead of moving a stranger (see [ReorderLift]).
    var lift by remember { mutableStateOf<ReorderLift?>(null) }
    // Where the cursor goes when the mode closes: the row it placed, or the row it put back.
    var cursorHome by remember { mutableStateOf<ReorderCursorHome?>(null) }
    // Above the scaffold because its key handler needs them, and the rows share the same list state.
    val listState = rememberLazyListState()
    val rowActions = rememberRowActionBarState()
    rowActions.DismissOnScroll(listState)
    val reorder = rememberListReorderState(listState)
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
    // An append only adds keys past the slots the lift works in, so Load more is transparent to a
    // reorder in progress; a removal or an insert above them moves a slot and ends the mode.
    val liftIsIntact: () -> Boolean = {
        lift?.stillHolds(playback.current?.id, upcomingKeys) == true
    }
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
            ignoreFailure { currentFocus.requestFocus() }
        } else if (upcomingKeys.isNotEmpty()) {
            ignoreFailure { firstUpcomingFocus.requestFocus() }
        }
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
        ignoreFailure { focusManager.clearFocus(force = true) }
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
    // Leaving the mode hands the cursor to the row it was about, at the slot that row now stands
    // in. A mode that had no row to name leaves nothing focused: the list must not pick a neighbour
    // for the user. Nothing about the order changes here; each way out decides that for itself.
    val leaveReorderMode: (ReorderCursorHome?) -> Unit = { home ->
        reorder.end()
        reorderMode = false
        lift = null
        gutters.focusedKey = null
        cursorHome = home
        if (home == null) clearFocusPending = true
    }
    val finishReorder: () -> Unit = {
        if (reorderMode) {
            // Only a real move makes the hand-picked order authoritative. Pressing Done without
            // moving must not silently turn shuffle off.
            val moved = reorder.hasMoved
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
            if (moved) onCommitReorder()
        }
    }
    val cancelReorder: () -> Unit = {
        if (reorderMode) {
            val moved = reorder.hasMoved
            val key = reorder.liftedKey()
            val origin = reorder.origin
            val current = reorder.from
            val sameQueue = liftIsIntact()
            val restores = moved && sameQueue && current != null && origin >= 0 && current != origin
            // Cancelling puts the row back where it was picked up, so that is where the cursor
            // goes; when the queue changed underneath the lift there is no origin left to point at.
            leaveReorderMode(
                if (key == null) {
                    null
                } else {
                    ReorderCursorHome(key, if (restores) origin else current ?: origin)
                }
            )
            if (moved) {
                if (restores) {
                    moveUpcoming(current, origin)
                } else {
                    // The queue changed underneath the lift; the old origin no longer exists.
                    onCommitReorder()
                }
            }
        }
    }
    // A reorder must not survive the queue changing underneath it. Keep whatever was already
    // picked (if anything) and leave the mode; moving back to a stale index could target another
    // track, and cancelling the lift would discard an order the user did choose.
    LaunchedEffect(playback.current?.id, visibleUpcoming.size) {
        if (!reorderMode) return@LaunchedEffect
        if (liftIsIntact()) return@LaunchedEffect
        finishReorder()
    }
    // Reordering is a mode on one row, so the cursor belongs on that row. The reorder bar replaces
    // the row bar in the same frame and takes the cursor as it composes, and a step recomposes the
    // row's slot; the row is asked for the focus until it has it. Keyed by the row, not the slot, so
    // the request follows the track the user picked instead of the place it started in.
    val liftedKey = reorder.liftedKey()
    LaunchedEffect(reorderMode, liftedKey, reorder.from) {
        if (!reorderMode || liftedKey == null) return@LaunchedEffect
        // The bar the mode replaced keeps the cursor for the frame it leaves in, so the row is
        // asked once the frame that moved it has been applied.
        withFrameNanos { }
        if (gutters.focusedKey != liftedKey) rowActions.rows.request(liftedKey)
    }
    // A row the list has not composed has no requester to ask, and a long move can leave the row
    // that was placed pages away from the viewport, so the shared return helper scrolls it in and
    // asks for the cursor until the row has it.
    ReorderCursorReturn(
        home = cursorHome,
        listState = listState,
        firstItem = firstQueueItem,
        focusedKey = { gutters.focusedKey },
        requestRow = rowActions.rows::request,
        publishFocus = gutters::rowFocused,
        onHandled = { cursorHome = null }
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
    val startReorderAt: (Int) -> Unit = { requested ->
        if (canReorder && !reorderMode) {
            swipes.closeAll()
            rowActions.close()
            val target = requested.coerceIn(0, visibleUpcoming.lastIndex)
            val targetKey = upcomingKeys[target]
            val offset = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == targetKey }
                ?.offset ?: 0
            lift = ReorderLift.of(playback.current?.id, upcomingKeys)
            reorder.begin(
                target,
                visibleUpcoming.size,
                offset.toFloat(),
                keypad = true,
                key = targetKey
            )
            reorderMode = true
        }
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
                    if (canReorder) moveRowAction(item.title) { startReorderAt(index) } else null,
                    removeFromQueueRowAction(item.title) { removeFromQueue(index, item) }
                )
            )
        )
    }
    // The bar keeps the screen's own controls, Back and the Shuffle toggle; everything that leads
    // elsewhere, including the destructive action, lives in Options, so no button sits in two places.
    val shuffleAction = if (playback.upcoming.size > 1 && !reorderMode) {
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
    val actions = if (reorderMode) {
        reorderModeActions(ReorderFinish.Moving, cancelReorder, finishReorder)
    } else {
        rowActionBarActions(rowActions, normal, resources)
    }
    // Reordering is a list mode, not a row menu: Options holds the destinations and the clear action,
    // while the toggle it would otherwise hold sits in the bar itself.
    val clearOption = if (hasUpcoming && !reorderMode) {
        SideAction.delete(
            "clearUpcoming",
            resources.getString(R.string.action_clear),
            description = resources.getString(R.string.a11y_clear_queue),
            onClick = clearUpcoming
        )
    } else {
        null
    }
    val options = if (reorderMode) {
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
                reorderMode && listReorderKey(event, reorder, moveUpcoming, finishReorder)
            },
        actions = actions,
        options = options
    ) { padding ->
        val view = LocalView.current
        ListReorderAutoScroll(reorder, moveUpcoming)
        // One cursor for the queue: the now-playing row, then the upcoming ones. A lift moves
        // the rows through the reorder instead, so the cursor only reports focus while it is open.
        val cursor = rememberListCursor(padding, listState, listOf(gutters))
        // The section header between the now-playing row and the upcoming ones is not a place: a
        // step goes from the now-playing row straight to the first track.
        cursor.declare(
            buildList {
                add(currentRow)
                addAll(firstQueueItem until firstQueueItem + visibleUpcoming.size)
                if (playback.upcoming.size >
                    visibleUpcoming.size
                ) {
                    add(firstQueueItem + visibleUpcoming.size)
                }
            },
            parking = !reorderMode
        )
        ReorderLiftScroll(listState, firstQueueItem, if (reorderMode) reorder.to else -1)
        // A mode's left action is Cancel, not Back. Claim the keypad Back key while either mode
        // is open so it closes the mode instead of popping the queue.
        DisposableEffect(reorderMode, rowActions.selection, onKeypadBackOverride) {
            when {
                reorderMode -> onKeypadBackOverride {
                    cancelReorder()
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
        ReorderModeBackHandler(active = reorderMode, onCancel = cancelReorder)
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
            cursor,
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
                QueueCurrentRow(
                    item = current,
                    modifier = Modifier.focusRequester(currentFocus),
                    audio = playback.audioFor(current),
                    onClickLabel = resources.getString(R.string.now_playing),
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
                moreFocus,
                cursor
            ) {
                QueueRowHost(
                    listState = listState,
                    reorder = reorder,
                    swipes = swipes,
                    rowActions = rowActions,
                    gutters = gutters,
                    firstUpcomingFocus = firstUpcomingFocus,
                    moreFocus = moreFocus,
                    cursor = cursor
                )
            }
        queueRowHost.bind(
            firstQueueItem = firstQueueItem,
            reorderMode = reorderMode,
            current = current,
            lastIndex = visibleUpcoming.lastIndex,
            openRowActions = openRowActions,
            onJump = onJump
        )
        // The lift is one gesture on the list, not one per row: a row leaves composition as
        // soon as the list scrolls it out, and its gesture would end the drag with it.
        val reorderGestures = Modifier.listReorderGestures(
            state = reorder,
            firstItem = firstQueueItem,
            count = visibleUpcoming.size,
            onPickUp = {
                swipes.closeAll()
                rowActions.close()
                view.longPressHaptic()
            },
            onDrop = moveUpcoming,
            onDropEnd = { if (!reorderMode) onCommitReorder() }
        )
        SidekitList(
            padding,
            modifier = Modifier.listCursorKeys(cursor).then(reorderGestures),
            state = listState,
            focusScroll = false
        ) {
            if (current != null) {
                item(key = "current") {
                    ListItemRequester(cursor, 0, currentFocus)
                    QueueCurrentRow(
                        item = current,
                        modifier = Modifier
                            .listFade(listState, 0)
                            .focusRequester(currentFocus)
                            .listCursorItem(cursor, 0)
                            .onFocusChanged {
                                if (it.isFocused) gutters.focusedKey = null
                            },
                        audio = playback.audioFor(current),
                        onClickLabel = resources.getString(R.string.now_playing),
                        onClick = onNowPlaying
                    )
                }
            }
            if (hasUpcoming) {
                item(key = "queueHeader") {
                    // A non-focusable label that makes the tail and shuffle state visible at a
                    // glance, in the same heading as Home, Library, search and the collection
                    // sections: uppercase, small, muted.
                    val count = playback.upcoming.size
                    val header = buildString {
                        append(
                            resources.getQuantityString(
                                R.plurals.queue_up_next_tracks,
                                count,
                                count
                            )
                        )
                        if (playback.shuffle && count > 1) {
                            append(resources.getString(R.string.queue_shuffled))
                        }
                    }
                    SectionLabel(header, Modifier.fillMaxWidth())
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
                    val moreIndex = firstQueueItem + visibleUpcoming.size
                    item(key = "queueMore") {
                        ListItemRequester(cursor, moreIndex, moreFocus.moreFocus)
                        LoadMoreRow(
                            resources.getString(R.string.queue_more),
                            loading = false,
                            onLoadMore = {
                                moreFocus.onLoadMore(visibleUpcoming.size)
                                shownUpcoming += CATALOG_PAGE_SIZE
                            },
                            modifier = Modifier
                                .listFade(listState, moreIndex)
                                .listCursorItem(cursor, moreIndex),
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

/**
 * The head of the queue: the item that is playing (or parked) now.
 *
 * It names the track like every other row, so the artist is the subtext and the progress line is
 * the one playback mark. The total duration is left out: the line already says how far the item has
 * come, Now Playing owns the exact times, and the title needs the width more than the queue needs
 * the length. Tap opens Now Playing rather than jumping, so the row speaks that action instead of
 * leaving the neighbour rows' "play now" as the only expectation.
 */
@Composable
private fun QueueCurrentRow(
    item: MediaItem,
    modifier: Modifier,
    audio: RowAudio?,
    onClickLabel: String,
    onClick: () -> Unit
) {
    MediaRow(
        item = item,
        modifier = modifier,
        trailing = null,
        audio = audio,
        onClickLabel = onClickLabel,
        onClick = onClick
    )
}
