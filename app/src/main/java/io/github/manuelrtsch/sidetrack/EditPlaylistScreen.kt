package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.sdk.ui.UndoWindowLifecycle
import hrln.interactive.sidekit.sdk.ui.rememberUndoWindow
import kotlinx.coroutines.launch

/**
 * The one management surface for a playlist the account can change: its name, its rows and its
 * deletion, behind the Edit tile on the playlist page.
 *
 * The page it came from is a playback surface, so it keeps its three tiles (play, artwork, Edit)
 * and a two-entry Options bar (Queue, Now playing). Everything that is about the playlist as an
 * object lives here instead, which is also why the plate of three Options squares that used to sit
 * on that page — Queue, Rename, Delete — no longer exists.
 *
 * - **Name.** A form field, committed by the bar's Rename rather than by Done: Done leaves the
 *   field so the keypad can walk the rows, and the write only happens on a deliberate press. The
 *   old name is offered back afterwards, because retyping it on a keypad is expensive.
 * - **Rows.** A row's tap asks to take that entry out, in the same red confirm bar every other
 *   removal uses; the press is destructive and cannot be undone at its old position. Rows only
 *   appear where the playlist reports [PlaylistActions.canRemoveItems], so a rename-only playlist
 *   shows no rows it cannot act on.
 * - **Delete.** Options holds the one destructive entry; the offer bar holds the playlist open for
 *   the usual window, and refusing the offer commits the deletion instead of waiting for the page
 *   to go away. Deleting closes the page and the playlist it belongs to.
 */
@Composable
fun EditPlaylistScreen(
    collection: Collection,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    /** Renames the playlist. Null hides the field, for a playlist that cannot be renamed. */
    onRename: (suspend (String) -> Boolean)? = null,
    /** True while the rename's write is in flight, so the bar can say so and stop accepting presses. */
    renaming: Boolean = false,
    /** Deletes the playlist after the offer's window. Null hides Delete. */
    onDelete: (suspend () -> Boolean)? = null,
    /** Deletes after the page is left, so a backgrounded editor still finishes the write. */
    onDeleteInBackground: (() -> Unit)? = null,
    onDeleted: () -> Unit = {},
    /** Removes one occurrence from the playlist. Null leaves the rows out entirely. */
    onRemoveItem: ((MediaItem, Int) -> Unit)? = null,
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
    var name by rememberSaveable(collection.id) { mutableStateOf(collection.title) }
    var pendingDelete by remember(collection.id) { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    // The name this page had before its last rename, while the restore is still offered.
    var previousTitle by remember(collection.id) { mutableStateOf<String?>(null) }
    var removing by remember(collection.id) { mutableStateOf<PendingRemoval?>(null) }
    val renameWindow = rememberUndoWindow { previousTitle = null }
    UndoWindowLifecycle(renameWindow) { previousTitle = null }
    LaunchedEffect(previousTitle) {
        if (previousTitle == null) renameWindow.cancel() else renameWindow.start()
    }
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
    // A name that is empty or unchanged is not an edit, so the entry is not there to press.
    val renameReady = onRename != null && trimmed.isNotEmpty() && trimmed != collection.title
    val canRename = renameReady && !renaming
    val rename = {
        onRename?.takeIf { canRename }?.let { target ->
            scope.launch {
                val before = collection.title
                if (target(trimmed)) previousTitle = before
            }
        }
        // Done and Rename both leave the field, so the keypad walks the rows instead of the name.
        focusManager.clearFocus()
    }
    val undoDelete = if (pendingDelete) {
        restoreAction("restorePlaylist", "Restore playlist", "Keep ${collection.title} and cancel the deletion") {
            deleteWindow.cancel()
            pendingDelete = false
        }
    } else {
        null
    }
    // Refusing the offer accepts the deletion, which has been waiting for exactly this: it commits
    // now instead of when the page goes away, and the editor leaves with it. Staying would only
    // show the page of a playlist that is about to stop existing; a failure reports on the Library.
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
    // A rename destroys the name it replaced, and retyping that name on a keypad is expensive, so
    // the page offers it back. The label is constant so a long name cannot truncate the one slot.
    val restoreName = previousTitle?.let { old ->
        restoreAction("restoreName", "Restore old name", "Rename this playlist back to $old") {
            renameWindow.cancel()
            previousTitle = null
            onRename?.let { target -> scope.launch { target(old) } }
        }
    }
    val dismissRename = {
        renameWindow.cancel()
        previousTitle = null
    }
    PromptBack(live = restoreName != null, onDismiss = dismissRename)
    val cancelRemove = { removing = null }
    PromptBack(live = removing != null, onDismiss = cancelRemove)
    val normalActions = sidetrackActions(
        chrome,
        onDismissNotice,
        onOpenNowPlaying = {},
        onDismissNowPlaying = onDismissNowPlaying,
        onUndoQueueReplace = onUndoQueueReplace,
        // The editor has nowhere to open Now Playing, so the confirmation's leading button would
        // do nothing while hiding Back. The Queue screen drops it for the same reason.
        showNowPlayingNotice = false,
        actions = buildList {
            add(SideAction.back("back", "Back", onBack))
            if (renameReady) {
                add(SideAction.forward("rename", if (renaming) "Renaming…" else "Rename", rename))
            }
        }
    )
    val actions = when {
        undoDelete != null -> restoreBar(undoDelete, dismissDelete)

        restoreName != null -> restoreBar(restoreName, dismissRename)

        removing != null -> confirmBar(
            confirmAction(
                key = "removeEntry",
                label = "Remove",
                description = "Remove ${removing?.item?.title} from this playlist",
                icon = SidekitIcon.DeleteForever,
                onClick = {
                    val target = removing ?: return@confirmAction
                    removing = null
                    onRemoveItem?.invoke(target.item, target.index)
                    // The row is about to leave the list: put the cursor on the one that takes its
                    // place once the state has painted without it.
                    scope.launch {
                        withFrameNanos { }
                        focusRows.request(target.neighbourKey)
                    }
                }
            ),
            onCancel = cancelRemove
        )

        else -> normalActions
    }
    // The offer owns the bar while it runs; a second delete would replace the action the user is
    // being offered. Removing a row is a question, so Options waits for its answer too.
    val options = if (pendingDelete || removing != null || onDelete == null) {
        emptyList()
    } else {
        sidetrackOptions(
            deletePlaylistOption(collection.title) {
                pendingDelete = true
                deleteWindow.start()
            }
        )
    }
    val rows = if (onRemoveItem != null) collection.items else emptyList()
    val rowKeys = remember(collection.items) { mediaRowKeys(collection.items) }
    SidekitScaffold(
        title = "Edit playlist",
        actions = actions,
        options = options
    ) { padding ->
        val listState = rememberLazyListState()
        val moreFocus = rememberLoadMoreFocus()
        // The form is row 0, the section label row 1, and the playlist's first track row 2.
        LoadMoreFocus(moreFocus, listState, collection.items.size, loadingMore, firstItemListIndex = 2)
        SidekitList(padding, state = listState) {
            item(key = "name") {
                if (onRename == null) {
                    SidekitText(
                        collection.title,
                        Modifier
                            .listFade(listState, 0)
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        style = SidekitTheme.typography.title,
                        maxLines = 2
                    )
                } else {
                    FormField(
                        name,
                        { typed -> name = typed },
                        label = "Playlist name",
                        placeholder = "e.g. Sunday morning",
                        modifier = Modifier.listFade(listState, 0),
                        fieldDescription = "Playlist name",
                        // The editor's reason to exist is the rows, so a letter must not pull focus
                        // back into the name once Up / Down has started the walk.
                        focusOnKeypad = false,
                        autoFocus = true,
                        imeAction = ImeAction.Done,
                        // Done finishes the name, it does not write it: renaming is the bar's
                        // button, pressed deliberately once the name reads right.
                        onDone = { focusManager.clearFocus() },
                        maxLength = PLAYLIST_NAME_MAX
                    )
                }
            }
            if (onRemoveItem != null) {
                item(key = "tracks") {
                    SectionLabel(
                        if (collection.totalItems == rows.size) {
                            "Tracks · ${rows.size}"
                        } else {
                            "Tracks · ${rows.size} of ${collection.totalItems}"
                        },
                        Modifier.listFade(listState, 1)
                    )
                }
                if (rows.isEmpty()) {
                    item(key = "empty") {
                        SidekitText(
                            "This playlist is empty.",
                            Modifier
                                .listFade(listState, 2)
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            style = SidekitTheme.typography.bodySmall,
                            color = SidekitTheme.colors.surfaceA6
                        )
                    }
                }
                itemsIndexed(
                    rows,
                    key = { index, _ -> rowKeys[index] },
                    contentType = { _, item -> mediaContentType(item) }
                ) { index, item ->
                    val key = rowKeys[index]
                    val rowFocus = remember(key) { FocusRequester() }
                    RegisterRowFocus(focusRows, key, rowFocus)
                    val pageFocus = moreFocus.requesterFor(index)
                    MediaRow(
                        item,
                        Modifier
                            .listFade(listState, index + 2)
                            .then(
                                if (pageFocus != null) {
                                    Modifier.focusRequester(pageFocus)
                                } else {
                                    Modifier.focusRequester(rowFocus)
                                }
                            ),
                        // The editor is about what is in the playlist, not how long it runs. The
                        // glyph takes the duration's slot so the row says what a tap does.
                        trailing = null,
                        trailingContent = {
                            SidekitIconImage(
                                SidekitIcon.DeleteForever,
                                tint = SidekitTheme.colors.surfaceA6
                            )
                        },
                        onClick = {
                            removing = PendingRemoval(
                                item = item,
                                index = index,
                                // The row that takes the removed entry's place: the next one, else
                                // the one above when the last row goes.
                                neighbourKey = rowKeys.getOrNull(index + 1) ?: rowKeys.getOrNull(index - 1)
                            )
                        }
                    )
                }
                if (collection.hasMore) {
                    item(key = "more") {
                        LoadMoreRow(
                            "Load more tracks",
                            loadingMore,
                            onLoadMore = {
                                moreFocus.onLoadMore(collection.items.size)
                                onLoadMore()
                            },
                            Modifier.listFade(listState, rows.size + 2),
                            focusState = moreFocus,
                            failed = moreFailed
                        )
                    }
                }
            }
        }
    }
}

/** The removal the bar is asking about, and where the cursor goes once the row is gone. */
private data class PendingRemoval(
    val item: MediaItem,
    val index: Int,
    val neighbourKey: Any?
)
