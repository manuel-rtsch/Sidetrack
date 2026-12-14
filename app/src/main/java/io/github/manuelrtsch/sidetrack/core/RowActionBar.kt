package io.github.manuelrtsch.sidetrack.core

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
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with

/**
 * One action offered by the contextual row bar. Every action that does not write a collection wears
 * the theme accent (see `docs/dev/menus.md`); a Membership action wears the direction of its press
 * instead — green ([ActionTone.Secondary]) when the press adds the item to a collection, red
 * ([ActionTone.Destructive]) when it takes it out — and [ActionTone.Muted] is left to Cancel. Build
 * the list with [rowActions], never by hand.
 */
data class RowAction(
    val key: String,
    val label: UiText,
    val icon: SidekitIcon,
    val tone: ActionTone = ActionTone.Primary,
    val contentDescription: UiText = label,
    /** Custom glyph drawn instead of [icon], for actions that need more than one symbol. */
    val art: (@Composable () -> Unit)? = null,
    /**
     * Writes the user's relationship to the item — liked, saved, followed — rather than doing
     * something to this list. A row publishes at most one, so [rowActions] refuses two: a track
     * has Save to, a list, album, playlist or show has Save, an artist Follow.
     */
    val membership: Boolean = false,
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
 * - Count: at most [MAX_ROW_ACTIONS], all labelled, and at most one of them a Membership verb. If
 *   an action does not fit, it moves to the page or the list's Options menu; it never earns a
 *   sub-level or a third slot.
 * - Colour: accent for every action that writes no collection, and the direction of the press for a
 *   Membership one: green to add, red to remove. It is the press the tone names, not the state, so
 *   `Save` (green) and `Unsave` (red) are the same action seen in its two directions, and so are
 *   `Follow` and `Unfollow`. A removal the bar can take back is still red: the undo window is what
 *   says it can come back, not the button's colour.
 * - Pass `null` for an action the row cannot offer and it leaves no gap.
 */
fun rowActions(vararg entries: RowAction?): List<RowAction> {
    val kept = entries.filterNotNull()
    require(kept.size <= MAX_ROW_ACTIONS) {
        "A row bar holds at most $MAX_ROW_ACTIONS actions, got ${kept.size}: ${kept.map { it.key }}"
    }
    require(kept.count { it.membership } <= 1) {
        "A row publishes one Membership action, got ${kept.filter { it.membership }.map { it.key }}"
    }
    require(
        kept.none { it.tone == ActionTone.Destructive } ||
            kept.last().tone == ActionTone.Destructive
    ) {
        "A destructive action belongs last, got ${kept.map { it.key }}"
    }
    return kept
}

fun addToQueueRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "addToQueue",
    // "Queue" is the shortest verb that still names the destination; the glyph and the path already
    // say the item goes behind what is playing, so the label does not have to repeat "add".
    label = UiText.of(R.string.action_queue),
    contentDescription = UiText.of(R.string.a11y_add_to_queue, title),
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
    label = UiText.of(R.string.action_save_to),
    // This one opens a page rather than writing on the press, so it has no direction to colour by:
    // it stays accent in both states. The state is said in words instead, which is the app's rule
    // for every toggle (tone and words, never tone alone).
    contentDescription = UiText.of(
        if (saved) R.string.a11y_save_to_description_saved else R.string.a11y_save_to_description,
        title
    ),
    // The heart, because Liked Songs is a target: PlaylistAdd is reserved for playlist membership
    // and cannot describe a page that may only save the track.
    icon = likeGlyph,
    membership = true,
    onClick = onClick
)

/** Save/Unsave on a collection row: membership of the user's library, not of this list. */
fun saveRowAction(title: String, saved: Boolean, onClick: () -> Unit) = RowAction(
    key = "save",
    label = UiText.of(if (saved) R.string.action_unsave else R.string.action_save),
    contentDescription = UiText.of(
        if (saved) R.string.a11y_remove_from_library else R.string.a11y_save_to_library,
        title
    ),
    icon = savedCollectionGlyph(saved),
    // The press removes the item from the user's library, so it reads as the removal it is; the one
    // that adds reads as the commit it is. The caller offers the removal back through the undo
    // window, so the red never has to be the only thing saying it can come back.
    tone = if (saved) ActionTone.Destructive else ActionTone.Secondary,
    membership = true,
    onClick = onClick
)

/** Follow/Unfollow on an artist row: membership of the followed-artist set. */
fun followRowAction(name: String, followed: Boolean, onClick: () -> Unit) = RowAction(
    key = "follow",
    label = UiText.of(if (followed) R.string.action_unfollow else R.string.action_follow),
    contentDescription = UiText.of(
        if (followed) R.string.a11y_unfollow_name else R.string.a11y_follow_name,
        name
    ),
    icon = if (followed) SidekitIcon.Artist else SidekitIcon.ArtistBorder,
    // Same two directions as Save/Unsave: following adds the artist to the user's library and
    // unfollowing takes them out of it (and, on the library's Followed artists list, off the
    // screen). The page tile keeps its green on-state; a row bar names the press.
    tone = if (followed) ActionTone.Destructive else ActionTone.Secondary,
    membership = true,
    onClick = onClick
)

fun removeFromQueueRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "remove",
    label = UiText.of(R.string.action_remove),
    contentDescription = UiText.of(R.string.a11y_remove_from_queue, title),
    icon = SidekitIcon.DeleteForever,
    tone = ActionTone.Destructive,
    onClick = onClick
)

fun removeFromHistoryRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "remove",
    label = UiText.of(R.string.action_remove),
    contentDescription = UiText.of(R.string.a11y_remove_from_history, title),
    icon = SidekitIcon.DeleteForever,
    tone = ActionTone.Destructive,
    onClick = onClick
)

fun moveRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "move",
    label = UiText.of(R.string.action_move),
    contentDescription = UiText.of(R.string.a11y_move_title, title),
    icon = SidekitIcon.SwapVert,
    onClick = onClick
)

/**
 * The artist row's own verb, in the slot Queue fills on a track, album, playlist or show row: a
 * station built from the artist, which is what that row can be *done* to without leaving it. It is
 * not membership, so it wears the accent. [followRowAction] is then the second slot, and every media
 * row in the app reads the same way: `[this item's verb] | [membership]`.
 */
fun artistRadioRowAction(artist: String, onClick: () -> Unit) = RowAction(
    key = "artistRadio",
    label = UiText.of(R.string.action_artist_radio),
    contentDescription = UiText.of(R.string.a11y_artist_radio_for, artist),
    icon = SidekitIcon.Explore,
    onClick = onClick
)

fun episodeNotesRowAction(title: String, onClick: () -> Unit) = RowAction(
    key = "notes",
    label = UiText.of(R.string.action_notes),
    contentDescription = UiText.of(R.string.a11y_read_notes, title),
    icon = SidekitIcon.Docs,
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
    val label: UiText,
    val description: UiText,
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
        pending.requester?.let { requester ->
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) return true
        }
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
    normal: List<SideAction>,
    resources: android.content.res.Resources
): List<SideAction> {
    state.restore?.let { pending ->
        val restore = restoreAction("restoreTrack", pending.label, pending.description, resources) {
            state.clearRestore()
            pending.onClick()
        }
        return restoreBar(restore, resources) { state.clearRestore() }
    }
    val selection = state.selection ?: return normal
    // A row bar is always labelled: at most two actions, so there is room for both words.
    val actions = selection.actions.map { action ->
        val icon = action.icon.takeIf { action.art == null }
        SideAction(
            key = "rowAction:${action.key}",
            label = action.label.resolve(resources),
            icon = icon,
            contentDescription = action.contentDescription.resolve(resources),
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
        contentDescription = UiText.of(
            R.string.a11y_close_actions_for,
            selection.title
        ).resolve(resources),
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

/**
 * Closes the contextual bar when the keypad leaves it vertically.
 *
 * The key keeps travelling after the check, so the focus move the bar itself caused still runs:
 * the selection - and with it the narrow border around its row - drops on the same key, and the
 * default bar returns as the cursor walks on. Closing before the move is the order that reads:
 * the border must not outlive the actions it marked.
 */
fun Modifier.dismissRowActionsOnVerticalKey(state: RowActionBarState): Modifier =
    onPreviewKeyEvent { event ->
        if (
            state.selection != null &&
            event.type == KeyEventType.KeyDown &&
            (event.key == Key.DirectionUp || event.key == Key.DirectionDown)
        ) {
            state.close(restoreFocus = false)
        }
        false
    }
