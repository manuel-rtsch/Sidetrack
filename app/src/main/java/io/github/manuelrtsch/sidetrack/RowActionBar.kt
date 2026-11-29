package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.LocalChrome
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.sdk.ui.UndoWindowLifecycle
import hrln.interactive.sidekit.sdk.ui.rememberUndoWindow

/**
 * One action offered by the contextual row bar. A row action is live, so it wears the theme accent
 * like every option (see `docs/menus.md`); [ActionTone.Destructive] marks a removal — the action
 * takes something away and the bar has to offer it back — and [ActionTone.Muted] is left to
 * Cancel. Build the list with [rowActions], never by hand.
 */
data class RowAction(
    val key: String,
    val label: String,
    val icon: SidekitIcon,
    val tone: ActionTone = ActionTone.Primary,
    val contentDescription: String = label,
    /** Custom glyph drawn instead of [icon], for actions that need more than one symbol. */
    val art: (@Composable () -> Unit)? = null,
    val onClick: () -> Unit
)

/** The most actions a row bar may hold: one Membership action, then one Local action. */
const val MAX_ROW_ACTIONS = 2

/**
 * A row's contextual menu, built in one place for the same reason [sidetrackOptions] is: eight rows
 * offer overlapping actions, and assembling them here keeps wording, glyph, colour and order from
 * drifting apart.
 *
 * - Order: the list's own everyday verb comes first (Queue, Move, Notes), then the item's
 *   Membership verb (Save, Save to, Follow), so the keypad reaches the common action first and
 *   management sits one step further. A destructive action is always last: it takes something away,
 *   so the focus ring must not land on it first.
 * - Count: at most [MAX_ROW_ACTIONS], all labelled. If an action does not fit, it moves to the page
 *   or the list's Options menu; it never earns a sub-level or a third slot.
 * - Colour: accent for every action, [ActionTone.Destructive] for a removal. A membership toggle
 *   that is on is not green any more: the press removes the item, and the bar's undo window is what
 *   says it can come back.
 * - Pass `null` for an action the row cannot offer and it leaves no gap.
 */
fun rowActions(vararg entries: RowAction?): List<RowAction> {
    val kept = entries.filterNotNull()
    require(kept.size <= MAX_ROW_ACTIONS) {
        "A row bar holds at most $MAX_ROW_ACTIONS actions, got ${kept.size}: ${kept.map { it.key }}"
    }
    require(kept.none { it.tone == ActionTone.Destructive } || kept.last().tone == ActionTone.Destructive) {
        "A destructive action belongs last, got ${kept.map { it.key }}"
    }
    return kept
}

fun addToQueueRowAction(
    title: String,
    // "Queue" is the shortest verb that still names the destination; the glyph and the path already
    // say the item goes behind what is playing, so the label does not have to repeat "add".
    label: String = "Queue",
    onClick: () -> Unit
) = RowAction(
    key = "addToQueue",
    label = label,
    contentDescription = "Add $title to queue",
    // The queue glyph, not the playlist one: they sit side by side on album and radio rows, where
    // two identical squares read as the same action offered twice.
    icon = SidekitIcon.QueueMusic,
    onClick = onClick
)

/**
 * The track's one Membership action: opens the Save-to page, where Liked Songs and every playlist
 * that accepts items are the targets. One entry rather than a Like plus an Add to playlist, so the
 * bar keeps its second slot for the list's own verb.
 */
fun saveToRowAction(title: String, saved: Boolean = false, onClick: () -> Unit) = RowAction(
    key = "saveTo",
    label = "Save to",
    contentDescription = "Save $title to Liked Songs or a playlist",
    // The heart, because Liked Songs is a target: PlaylistAdd is reserved for playlist membership
    // and cannot describe a page that may only save the track.
    icon = SidekitIcon.Favorite,
    // Green when the track is already in Liked Songs: the page opens on a target that is on, and
    // the row says so before the bar closes.
    tone = if (saved) ActionTone.Secondary else ActionTone.Primary,
    onClick = onClick
)

/**
 * Unsave on the Liked Songs list: every row there is already liked, so the Membership verb can only
 * point one way. The bar offers the track back afterwards, which is why this is not a removal tone.
 */
fun unsaveFromLikedRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "unsave",
    label = "Unsave",
    contentDescription = "Remove $title from Liked Songs",
    icon = SidekitIcon.Favorite,
    // Removing the track is the removal, not the accent state: the row leaves the list, so the
    // press is red and the bar offers the track back.
    tone = ActionTone.Destructive,
    onClick = onClick
)

/** Save/Unsave on a collection row: membership of the user's library, not of this list. */
fun saveRowAction(title: String, saved: Boolean, onClick: () -> Unit) = RowAction(
    key = "save",
    label = if (saved) "Unsave" else "Save",
    contentDescription = if (saved) "Remove $title from your library" else "Save $title to your library",
    icon = if (saved) SidekitIcon.Bookmark else SidekitIcon.BookmarkBorder,
    // The press removes the item from the user's library and the row disappears from the list, so
    // it reads as the removal it is. The caller offers it back through the bar's undo window.
    tone = if (saved) ActionTone.Destructive else ActionTone.Primary,
    onClick = onClick
)

/** Follow/Unfollow on an artist row: membership of the followed-artist set. */
fun followRowAction(name: String, followed: Boolean, onClick: () -> Unit) = RowAction(
    key = "follow",
    label = if (followed) "Unfollow" else "Follow",
    contentDescription = if (followed) "Unfollow $name" else "Follow $name",
    icon = if (followed) SidekitIcon.Artist else SidekitIcon.ArtistBorder,
    tone = if (followed) ActionTone.Secondary else ActionTone.Primary,
    onClick = onClick
)

fun removeFromPlaylistRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "removeFromPlaylist",
    label = "Remove",
    contentDescription = "Remove $title from this playlist",
    icon = SidekitIcon.DeleteForever,
    tone = ActionTone.Destructive,
    onClick = onClick
)

fun removeFromQueueRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "remove",
    label = "Remove",
    contentDescription = "Remove $title from queue",
    icon = SidekitIcon.DeleteForever,
    tone = ActionTone.Destructive,
    onClick = onClick
)

fun removeFromHistoryRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "remove",
    label = "Remove",
    contentDescription = "Remove $title from history",
    icon = SidekitIcon.DeleteForever,
    tone = ActionTone.Destructive,
    onClick = onClick
)

fun moveRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "move",
    label = "Move",
    contentDescription = "Move $title",
    icon = SidekitIcon.SwapVert,
    onClick = onClick
)

fun artistRadioRowAction(artist: String, onClick: () -> Unit) = RowAction(
    key = "artistRadio",
    label = "Artist radio",
    contentDescription = "Artist radio for $artist",
    icon = SidekitIcon.Explore,
    onClick = onClick
)

fun episodeNotesRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "notes",
    label = "Notes",
    contentDescription = "Read notes for $title",
    icon = SidekitIcon.Docs,
    onClick = onClick
)

fun confirmRemoveFromPlaylistRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "confirmRemove",
    label = "Remove",
    contentDescription = "Remove $title from this playlist",
    icon = SidekitIcon.DeleteForever,
    tone = ActionTone.Destructive,
    onClick = onClick
)

/**
 * A destructive edit the bar is still offering to take back: [label] says what comes back.
 *
 * [returnKey] is the row the offer is about — it comes back if the offer is taken — and
 * [neighbourKey] the row that took its place, which is where the cursor goes once the offer is
 * refused or its window runs out.
 */
data class PendingRestore(
    val label: String,
    val description: String,
    val onClick: () -> Unit,
    val returnKey: Any? = null,
    val neighbourKey: Any? = null
)

/**
 * The row whose actions are currently shown in the contextual bar. [confirm] marks the bar as a
 * question rather than a menu, so Back cancels it instead of leaving the screen.
 */
data class RowActionSelection(
    val key: Any,
    val title: String,
    val actions: List<RowAction>,
    val focusRequester: FocusRequester? = null,
    val confirm: Boolean = false,
    /** The row that takes this one's place, for when the confirmed action removes it for good. */
    val neighbourKey: Any? = null
)

/**
 * Row requesters by the row's list key, filled by the rows themselves. The bar closes before the
 * page does, so returning the cursor needs a target even when the bar never held one: the row that
 * was removed cannot take focus, but the row that took its place can.
 */
@Stable
class RowFocusRegistry {
    private val requesters = mutableMapOf<Any, FocusRequester>()

    fun register(key: Any, requester: FocusRequester) {
        requesters[key] = requester
    }

    fun unregister(key: Any, requester: FocusRequester) {
        if (requesters[key] === requester) requesters.remove(key)
    }

    /** Focuses the row with [key]. False when that row is no longer on screen. */
    fun request(key: Any?): Boolean {
        if (key == null) return false
        val requester = requesters[key] ?: return false
        return runCatching { requester.requestFocus() }.getOrDefault(false)
    }
}

/** Registers this row's requester under its list key, for as long as the row is composed. */
@Composable
fun RegisterRowFocus(rows: RowFocusRegistry, key: Any, requester: FocusRequester) {
    DisposableEffect(rows, key, requester) {
        rows.register(key, requester)
        onDispose { rows.unregister(key, requester) }
    }
}

/** Where the cursor goes once a prompt or a menu closes: the row, then the one that replaced it. */
internal data class ReturnFocus(val requester: FocusRequester?, val key: Any?, val neighbour: Any?)

/**
 * Screen-level state for the contextual row action bar: a row publishes a selection when its single
 * gutter square is pressed, and the screen's normal bar is replaced by up to two labelled actions
 * and a close square. Closing clears the selection and restores the normal bar.
 */
@Stable
class RowActionBarState {
    var selection: RowActionSelection? by mutableStateOf(null)
        private set

    /** Every row's requester, by list key, so a closed prompt can put the cursor back on a row. */
    val rows = RowFocusRegistry()

    internal var pendingReturn: ReturnFocus? by mutableStateOf(null)
        private set

    /** Lets the screen's Options bar close before this one opens; they never share the bar. */
    internal var beforeShow: (() -> Unit)? = null

    /** The last destructive edit, while its restore is still offered. */
    var restore: PendingRestore? by mutableStateOf(null)
        private set

    fun show(selection: RowActionSelection) {
        beforeShow?.invoke()
        restore = null
        // A new selection owns the bar: a close that immediately reopened it (the removal
        // confirmation) must not restore focus to the row a frame later.
        pendingReturn = null
        this.selection = selection
    }

    fun showRestore(restore: PendingRestore) {
        selection = null
        this.restore = restore
    }

    fun clearRestore() {
        val pending = restore
        restore = null
        pendingReturn = pending?.let { ReturnFocus(null, it.returnKey, it.neighbourKey) }
    }

    fun close(restoreFocus: Boolean = true) {
        val closing = selection
        selection = null
        if (restoreFocus) {
            pendingReturn = closing?.let { ReturnFocus(it.focusRequester, it.key, it.neighbourKey) }
        }
    }

    /**
     * Puts the cursor on the row a closed bar was about: the row itself (a restore brought it back),
     * else the row that took its place. True when the bar had somewhere in mind, whether or not that
     * row could still take focus — the page's own memory is only a fallback for bars about nothing.
     */
    fun returnFocus(): Boolean {
        val pending = pendingReturn ?: return true
        pendingReturn = null
        pending.requester?.let { requester -> if (runCatching { requester.requestFocus() }.getOrDefault(false)) return true }
        return rows.request(pending.key) || rows.request(pending.neighbour) || true
    }
}

@Composable
fun rememberRowActionBarState(): RowActionBarState {
    val chrome = LocalChrome.current
    val state = remember { RowActionBarState() }
    // Options and row actions both own the bar: opening either dismisses the other, so the two can
    // never stack or leave a hidden selection behind the Options bar.
    state.beforeShow = { chrome?.closeOptions() }
    LaunchedEffect(chrome?.optionsOpen) {
        if (chrome?.optionsOpen == true) state.close(restoreFocus = false)
    }
    LaunchedEffect(state.selection) {
        if (state.selection == null) return@LaunchedEffect
        // Asking for focus before the frame that morphs the bar leaves it on the row, so wait for the
        // new buttons to exist and retry if the host has not registered its first slot yet.
        // A question lands on its close square, a menu on its first action: the same rule the
        // prompt bars follow.
        val key = if (state.selection?.confirm == true) PROMPT_CLOSE_KEY else null
        repeat(3) {
            withFrameNanos { }
            if (chrome?.focusActionBar(key) == true) return@LaunchedEffect
        }
    }
    // One restore window for every row action: five seconds of visible time, paused while the screen is
    // in the background and committed when it goes away.
    val restoreWindow = rememberUndoWindow { state.clearRestore() }
    UndoWindowLifecycle(restoreWindow) { state.clearRestore() }
    LaunchedEffect(state.restore) {
        if (state.restore == null) restoreWindow.cancel() else restoreWindow.start()
    }
    PromptBack(
        live = state.restore != null,
        onDismiss = {
            restoreWindow.cancel()
            state.clearRestore()
        },
        returnTo = state::returnFocus
    )
    // A question takes the Back key; an ordinary selection is a menu, and Back still leaves.
    PromptBack(
        live = state.selection?.confirm == true,
        onDismiss = { state.close() },
        returnTo = state::returnFocus
    )
    // The bar must leave composition before a row can take focus back: requesting it in the click's
    // own frame leaves the focus owner on the disappearing bar.
    LaunchedEffect(state.pendingReturn) {
        if (state.pendingReturn == null) return@LaunchedEffect
        withFrameNanos { }
        state.returnFocus()
    }
    return state
}

/**
 * Replaces [normal] with the contextual row bar while a row is selected: the actions come first and
 * the close square sits on the right, so the bar never repeats the row title. The selected row's
 * border is the context.
 */
fun rowActionBarActions(
    state: RowActionBarState,
    normal: List<SideAction>
): List<SideAction> {
    state.restore?.let { pending ->
        val restore = restoreAction("restoreTrack", pending.label, pending.description) {
            state.clearRestore()
            pending.onClick()
        }
        return restoreBar(restore) { state.clearRestore() }
    }
    val selection = state.selection ?: return normal
    // A row bar is always labelled: at most two actions, so there is room for both words.
    val actions = selection.actions.map { action ->
        val icon = action.icon.takeIf { action.art == null }
        SideAction(
            key = "rowAction:${action.key}",
            label = action.label,
            icon = icon,
            contentDescription = action.contentDescription,
            tone = action.tone,
            dense = true,
            artKey = action.key.takeIf { action.art != null },
            art = action.art,
            onClick = {
                state.close()
                action.onClick()
            }
        )
    }
    val close = SideAction.square(
        key = PROMPT_CLOSE_KEY,
        icon = SidekitIcon.Close,
        contentDescription = "Close actions for ${selection.title}",
        tone = ActionTone.Muted,
        onClick = state::close
    )
    return actions + close
}

/** Closes the bar when the selected row leaves the lazy list's composition. */
@Composable
fun CloseRowActionsWhenDisposed(selected: Boolean, state: RowActionBarState) {
    DisposableEffect(selected) {
        onDispose { if (selected) state.close(restoreFocus = false) }
    }
}

/**
 * Closes the contextual bar when the user drags the list under it. Keyed on a drag, not on
 * [LazyListState.isScrollInProgress]: opening the bar on a row near the bottom focuses it, the list
 * scrolls it into view, and that scroll is the bar's own doing.
 */
@Composable
fun RowActionBarState.DismissOnScroll(listState: LazyListState) {
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) {
        if (dragged) close(restoreFocus = false)
    }
}

/** Closes the contextual bar when the keypad leaves it vertically. */
fun Modifier.dismissRowActionsOnVerticalKey(state: RowActionBarState): Modifier = onPreviewKeyEvent { event ->
    if (
        state.selection != null &&
        event.type == KeyEventType.KeyDown &&
        (event.key == Key.DirectionUp || event.key == Key.DirectionDown)
    ) {
        state.close(restoreFocus = false)
    }
    false
}
