package io.github.manuelrtsch.sidetrack.playlist

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.sdk.ui.UndoWindowLifecycle
import hrln.interactive.sidekit.sdk.ui.rememberUndoWindow
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.EndOfListEgg
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.MediaRow
import io.github.manuelrtsch.sidetrack.core.PromptBack
import io.github.manuelrtsch.sidetrack.core.RegisterRowFocus
import io.github.manuelrtsch.sidetrack.core.RowFocusRegistry
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.TerminalRow
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.confirmAction
import io.github.manuelrtsch.sidetrack.core.confirmBar
import io.github.manuelrtsch.sidetrack.core.delete
import io.github.manuelrtsch.sidetrack.core.deletePlaylistOption
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.gutterRowModifier
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.mediaContentType
import io.github.manuelrtsch.sidetrack.core.mediaRowKeys
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.rememberReturnPosition
import io.github.manuelrtsch.sidetrack.core.restoreAction
import io.github.manuelrtsch.sidetrack.core.restoreBar
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.playback.formatListDuration
import io.github.manuelrtsch.sidetrack.playlistActions
import io.github.manuelrtsch.sidetrack.ui.GutterRow
import io.github.manuelrtsch.sidetrack.ui.ListItemRequester
import io.github.manuelrtsch.sidetrack.ui.RowActionSquare
import io.github.manuelrtsch.sidetrack.ui.declare
import io.github.manuelrtsch.sidetrack.ui.gutterSquareFocus
import io.github.manuelrtsch.sidetrack.ui.listCursorItem
import io.github.manuelrtsch.sidetrack.ui.listCursorKeys
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListItemModifier
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState
import kotlinx.coroutines.launch

/**
 * The one management surface for a playlist the account can change: its name, its rows and its
 * deletion, behind the Edit tile on the playlist page.
 *
 * The page it came from is a playback surface, so it keeps its three tiles (play, artwork, Edit)
 * and a two-entry Options bar (Queue, Play shuffled). Everything that is about the playlist as an
 * object lives here instead, which is also why the plate of three Options squares that used to sit
 * on that page — Queue, Rename, Delete — no longer exists.
 *
 * - **Draft.** Nothing on this page writes as it is pressed. The name and the entries staged for
 *   removal stay local until the bar's Save is pressed; Back leaves without writing anything.
 * - **Entry.** The page opens at the top with no field focused, so arriving to remove or add does
 *   not open a text edit the user did not ask for. The name field still leaves its typing strip
 *   closed until the field is typed in.
 * - **Name.** Done leaves the field; Save is the only press that writes.
 * - **Add songs.** A row under the track heading opens the recent-track picker. It is present only
 *   where the playlist reports [PlaylistActions.canAddItems].
 * - **Rows.** A focused row reveals one red delete gutter, exactly like every other list row's
 *   gutter; a left swipe reveals it on touch. Pressing the square asks in the red confirm bar.
 *   Confirming only takes the row out of the draft; Back leaves the playlist untouched. Rows only
 *   appear where the playlist reports [PlaylistActions.canRemoveItems].
 * - **Save.** The bar's forward action, present only while the draft differs from the playlist. It
 *   writes the name and every staged removal as one batch.
 * - **Delete.** Options holds the one destructive entry; the offer bar holds the playlist open for
 *   the usual window, and refusing the offer commits the deletion instead of waiting for the page
 *   to go away. Deleting closes the page and the playlist it belongs to.
 */
@Composable
fun EditPlaylistScreen(
    collection: Collection,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    /** Writes the draft. Null makes the page a read-only view. */
    onSave: (suspend (PlaylistEdits) -> Boolean)? = null,
    /** True while the batch write is in flight, so Save says so and stops accepting presses. */
    saving: Boolean = false,
    /** The gated answer from the graph; the page does not know the service's capabilities. */
    canRename: Boolean = collection.playlistActions?.canRename == true,
    /** The gated answer from the graph; false leaves the rows out entirely. */
    canRemoveItems: Boolean = collection.playlistActions?.canRemoveItems == true,
    /** The gated answer from the graph; false hides the Add songs row. */
    canAddItems: Boolean = collection.playlistActions?.canAddItems == true,
    /** Opens the recent-track picker. Null hides Add songs. */
    onAddSongs: (() -> Unit)? = null,
    /** Deletes the playlist after the offer's window. Null hides Delete. */
    onDelete: (suspend () -> Boolean)? = null,
    /** Deletes after the page is left, so a backgrounded editor still finishes the write. */
    onDeleteInBackground: (() -> Unit)? = null,
    onDeleted: () -> Unit = {},
    onLoadMore: () -> Unit = {},
    loadingMore: Boolean = false,
    moreFailed: Boolean = false,
    onDismissNotice: () -> Unit = {},
    onDismissNowPlaying: () -> Unit = {},
    onUndoQueueReplace: () -> Unit = {}
) {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val focusRows = remember { RowFocusRegistry() }
    val gutter = rememberRowGutterState()
    val canEditName = onSave != null && canRename
    val canRemove = onSave != null && canRemoveItems
    val canAdd = onSave != null && canAddItems && onAddSongs != null
    val showTracks = canRemove || canAdd
    // The add row sits between the track heading and the first track, so every index below it
    // moves by one only when the row is there.
    val firstTrackIndex = 2 + if (canAdd) 1 else 0
    var name by rememberSaveable(collection.id) { mutableStateOf(collection.title) }
    // Saved across the trip to the picker: staged removals are a draft, not a page-local secret.
    var removed by rememberSaveable(collection.id, stateSaver = RemovedIndexesSaver) {
        mutableStateOf(emptySet<Int>())
    }
    var pendingDelete by remember(collection.id) { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    // The row the bar is asking about. Confirming it only stages the removal in the draft.
    var removing by remember(collection.id) { mutableStateOf<PendingRemoval?>(null) }
    // The delete stays local while Undo is offered. Expiry removes the playlist; leaving the page
    // commits it through the ViewModel so the write survives the screen's disposal.
    val deleteWindow = rememberUndoWindow {
        val target = onDelete
        if (pendingDelete && !deleting && target != null) {
            deleting = true
            pendingDelete = false
            scope.launch {
                if (target()) onDeleted() else deleting = false
            }
        }
    }
    UndoWindowLifecycle(deleteWindow) {
        if (pendingDelete && !deleting) {
            pendingDelete = false
            deleting = true
            onDeleteInBackground?.invoke()
        }
    }
    val trimmed = name.trim()
    // A name that is empty or unchanged is not an edit, so the draft carries the current title.
    val renaming = canEditName && trimmed.isNotEmpty() && trimmed != collection.title
    val removals = remember(collection.items, removed) {
        removed.sorted().mapNotNull { index ->
            collection.items.getOrNull(index)?.let { PlaylistRemoval(it, index) }
        }
    }
    val dirty = renaming || removals.isNotEmpty()
    val canSave = dirty && !saving
    val save = {
        if (canSave) {
            focusManager.clearFocus()
            scope.launch {
                val edits = PlaylistEdits(
                    name = if (renaming) trimmed else collection.title,
                    removals = removals
                )
                if (onSave?.invoke(edits) == true) {
                    removed = emptySet()
                    name = edits.name
                }
            }
        }
    }
    val undoDelete = if (pendingDelete) {
        restoreAction(
            "restorePlaylist",
            UiText.of(R.string.action_restore_playlist),
            UiText.of(R.string.a11y_restore_playlist_description, collection.title),
            LocalContext.current.resources
        ) {
            deleteWindow.cancel()
            pendingDelete = false
        }
    } else {
        null
    }
    // Refusing the offer accepts the deletion, which has been waiting for exactly this: it commits
    // now instead of when the page goes away, and the editor leaves with it.
    val dismissDelete = {
        deleteWindow.cancel()
        if (pendingDelete && !deleting) {
            pendingDelete = false
            deleting = true
            onDeleteInBackground?.invoke()
            onDeleted()
        }
    }
    PromptBack(live = pendingDelete, onDismiss = dismissDelete)
    val cancelRemove = { removing = null }
    PromptBack(live = removing != null, onDismiss = cancelRemove)
    val resources = LocalContext.current.resources
    val normalActions = sidetrackActions(
        chrome,
        onDismissNotice,
        onOpenNowPlaying = {},
        onDismissNowPlaying = onDismissNowPlaying,
        onUndoQueueReplace = onUndoQueueReplace,
        resources = LocalContext.current.resources,
        // The editor has nowhere to open Now Playing, so the confirmation's leading button would
        // do nothing while hiding Back. The Queue screen drops it for the same reason.
        showNowPlayingNotice = false,
        actions = buildList {
            add(SideAction.back("back", resources.getString(R.string.action_back), onBack))
            if (dirty) {
                add(
                    SideAction.forward(
                        "save",
                        if (saving) {
                            resources.getString(
                                R.string.playlist_saving
                            )
                        } else {
                            resources.getString(R.string.action_save)
                        },
                        save,
                        // A commit wears the design system's check, not a travel arrow: saving
                        // looks the same in every sub-app.
                        SidekitIcon.Check
                    )
                )
            }
        }
    )
    val actions = when {
        undoDelete != null -> restoreBar(undoDelete, LocalContext.current.resources, dismissDelete)

        removing != null -> confirmBar(
            confirmAction(
                key = "removeEntry",
                label = UiText.of(R.string.action_remove),
                description = UiText.of(
                    R.string.a11y_remove_from_playlist,
                    removing?.item?.title.orEmpty()
                ),
                icon = SidekitIcon.DeleteForever,
                resources = LocalContext.current.resources,
                onClick = {
                    val target = removing ?: return@confirmAction
                    removing = null
                    removed = removed + target.index
                    // The row is about to leave the list: put the cursor on the one that takes its
                    // place once the state has painted without it.
                    scope.launch {
                        withFrameNanos { }
                        focusRows.request(target.neighbourKey)
                    }
                }
            ),
            resources = LocalContext.current.resources,
            onCancel = cancelRemove
        )

        else -> normalActions
    }
    // The offer owns the bar while it runs; a second delete would replace the action the user is
    // being offered. Removing a row is a question, so Options waits for its answer too.
    val options = if (pendingDelete || removing != null || saving || onDelete == null) {
        emptyList()
    } else {
        sidetrackOptions(
            LocalContext.current.resources,
            deletePlaylistOption(collection.title, LocalContext.current.resources) {
                pendingDelete = true
                deleteWindow.start()
            }
        )
    }
    val rowKeys = remember(collection.items) { mediaRowKeys(collection.items) }
    // A removal is a draft: the rows stay keyed by their index in the playlist, so a staged row
    // keeps its identity even after the rows above it leave the visible list.
    val visible = remember(collection.items, removed) {
        collection.items.withIndex().filterNot { it.index in removed }
    }
    val remainingTotal = (collection.totalItems - removed.size).coerceAtLeast(visible.size)
    SidekitScaffold(
        title = resources.getString(R.string.playlist_edit_title),
        actions = actions,
        options = options
    ) { padding ->
        val listState = rememberLazyListState()
        val moreFocus = rememberLoadMoreFocus()
        // The editor outlives a trip to an album, Now Playing or the picker; the draft rows keep
        // the row that had the cursor.
        rememberReturnPosition(
            listState = listState,
            identity = collection.key.encode(),
            rowKeys = remember(visible) { visible.map { rowKeys[it.index] } },
            cursorKey = gutter.focusedKey,
            requestRow = focusRows::request,
            firstRowIndex = firstTrackIndex
        )
        // The Add songs row, the tracks, the footer: the name field and the section label above
        // them are not places — the field opts out of the keypad walk and nothing focusable stands
        // on the label, so a step skips both the way the eye does.
        val cursor = rememberListCursor(padding, listState, listOf(gutter))
        cursor.declare(
            buildList {
                if (canAdd) add(2)
                addAll(
                    firstTrackIndex until firstTrackIndex + visible.size +
                        (if (collection.hasMore) 1 else 0)
                )
            }
        )
        LoadMoreFocus(
            moreFocus,
            cursor,
            collection.items.size,
            loadingMore,
            firstItemListIndex = firstTrackIndex
        )
        SidekitList(
            padding,
            modifier = Modifier.listCursorKeys(cursor),
            state = listState,
            focusScroll = false
        ) {
            item(key = "name") {
                if (!canEditName) {
                    SidekitText(
                        collection.title,
                        Modifier
                            .listFade(listState, 0)
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        style = SidekitTheme.typography.title,
                        maxLines = 2
                    )
                } else {
                    PlaylistNameField(
                        name,
                        { typed -> name = typed },
                        Modifier.listFade(listState, 0),
                        // The page starts at the top: no auto-focus, no bring-into-view scroll.
                        // The field still stays quiet until the user types in it.
                        autoFocus = false,
                        startTypingOnFocus = false
                    ) { focusManager.clearFocus() }
                }
            }
            if (showTracks) {
                item(key = "tracks") {
                    SectionLabel(
                        if (remainingTotal == visible.size) {
                            resources.getString(R.string.playlist_tracks, visible.size)
                        } else {
                            resources.getString(
                                R.string.playlist_tracks_of,
                                visible.size,
                                remainingTotal
                            )
                        },
                        Modifier.listFade(listState, 1)
                    )
                }
                if (canAdd) {
                    item(key = "addSongs") {
                        TerminalRow(
                            resources.getString(R.string.playlist_add_songs),
                            Modifier
                                .listFade(listState, 2)
                                .then(rememberListItemModifier(cursor, 2)),
                            onClick = onAddSongs
                        )
                    }
                }
                if (canRemove) {
                    if (visible.isEmpty()) {
                        item(key = "empty") {
                            SidekitText(
                                resources.getString(R.string.playlist_empty),
                                Modifier
                                    .listFade(listState, firstTrackIndex)
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                style = SidekitTheme.typography.bodySmall,
                                color = SidekitTheme.colors.surfaceA6
                            )
                        }
                    }
                    itemsIndexed(
                        visible,
                        key = { _, entry -> rowKeys[entry.index] },
                        contentType = { _, entry -> mediaContentType(entry.value) }
                    ) { visibleIndex, entry ->
                        val index = entry.index
                        val item = entry.value
                        val key = rowKeys[index]
                        val rowFocus = remember(key) { FocusRequester() }
                        RegisterRowFocus(focusRows, key, rowFocus)
                        GutterRow(
                            key,
                            gutter,
                            modifier = Modifier
                                .listFade(listState, visibleIndex + firstTrackIndex)
                                .then(
                                    rememberListItemModifier(
                                        cursor,
                                        visibleIndex + firstTrackIndex
                                    )
                                ),
                            content = { gutterVisible ->
                                MediaRow(
                                    item,
                                    gutterRowModifier(
                                        key,
                                        selected = false,
                                        focus = gutter,
                                        rowFocus = rowFocus
                                    ),
                                    index = null,
                                    // The gutter takes the duration's slot while it is showing.
                                    trailing = if (gutterVisible) {
                                        null
                                    } else {
                                        formatListDuration(
                                            item.durationMs
                                        )
                                    },
                                    // The row has no second verb here: the gutter square is the only
                                    // thing a press could do.
                                    onClick = { gutter.touchDismissed(key) }
                                )
                            }
                        ) {
                            RowActionSquare(
                                color = SidekitTheme.colors.dangerA1,
                                label = resources.getString(R.string.a11y_remove_noun, item.title),
                                icon = SidekitIcon.DeleteForever,
                                modifier = Modifier.gutterSquareFocus(key, gutter),
                                onClick = {
                                    gutter.touchDismissed(key)
                                    removing = PendingRemoval(
                                        item = item,
                                        index = index,
                                        // The next visible row, else the one above when the last row
                                        // in the draft goes.
                                        neighbourKey = nextVisibleKey(
                                            collection.items.size,
                                            index,
                                            removed,
                                            rowKeys
                                        )
                                    )
                                }
                            )
                        }
                    }
                    if (collection.hasMore) {
                        val moreIndex = visible.size + firstTrackIndex
                        item(key = "more") {
                            ListItemRequester(cursor, moreIndex, moreFocus.moreFocus)
                            LoadMoreRow(
                                resources.getString(R.string.more_tracks),
                                loadingMore,
                                onLoadMore = {
                                    moreFocus.onLoadMore(collection.items.size)
                                    onLoadMore()
                                },
                                Modifier
                                    .listFade(listState, moreIndex)
                                    .listCursorItem(cursor, moreIndex),
                                focusState = moreFocus,
                                failed = moreFailed
                            )
                        }
                    } else {
                        item(key = "egg") {
                            EndOfListEgg(collection.items.size)
                        }
                    }
                }
            }
        }
    }
}

/** The neighbour of a row the draft is about to drop: below first, else above. */
private fun nextVisibleKey(
    itemCount: Int,
    index: Int,
    removed: Set<Int>,
    keys: List<String>
): Any? {
    for (candidate in index + 1 until itemCount) {
        if (candidate !in removed) return keys.getOrNull(candidate)
    }
    for (candidate in index - 1 downTo 0) {
        if (candidate !in removed) return keys.getOrNull(candidate)
    }
    return null
}

/** The removal the bar is asking about, and where the cursor goes once the row is gone. */
private data class PendingRemoval(val item: MediaItem, val index: Int, val neighbourKey: Any?)

/** Keeps the staged removal indices across the trip to the add-songs picker. */
private val RemovedIndexesSaver = Saver<Set<Int>, IntArray>(
    save = { it.toIntArray() },
    restore = { it.toSet() }
)
