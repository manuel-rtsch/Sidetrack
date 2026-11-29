package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.playback.formatListDuration
import io.github.manuelrtsch.sidetrack.ui.GutterRow
import io.github.manuelrtsch.sidetrack.ui.MeatballIcon
import io.github.manuelrtsch.sidetrack.ui.RowActionSquare
import io.github.manuelrtsch.sidetrack.ui.RowGutterState
import io.github.manuelrtsch.sidetrack.ui.Settle
import io.github.manuelrtsch.sidetrack.ui.gutterSquareFocus

/** The row whose gutter is showing in a track list. */
@Stable
class TrackRowFocusState : RowGutterState()

/**
 * A track list's shared gutter state, contextual action bar and row actions.
 *
 * A row has one gutter trigger. Pressing it publishes the row's actions to the screen's
 * contextual bar, so the row itself never grows a second square.
 */
class TrackRows(
    val focus: TrackRowFocusState,
    val bar: RowActionBarState,
    val savedIds: Set<String>,
    val onEnsureSaved: (Track) -> Unit,
    val onAddToQueue: (Track) -> Unit,
    /** Opens the Save-to page; null hides the Membership slot on rows where it has no target. */
    val onSaveTo: ((Track) -> Unit)? = null,
    /**
     * Unsave, offered by the Liked Songs list: every row there is already liked, so its Membership
     * verb is the way out and the bar offers the track back afterwards. Null elsewhere.
     */
    val onUnsave: ((Track) -> Unit)? = null,
    /** Offered on a playlist page; the index is the entry the user acted on. */
    val onRemoveFromPlaylist: ((Track, Int) -> Unit)? = null,
    /**
     * The row that takes a removed entry's place, by entry index. The bar needs it to put the
     * cursor somewhere sensible when a removal is confirmed and the row itself is gone.
     */
    val neighbourKey: ((Int) -> Any?)? = null
) {
    fun saved(track: Track): Boolean = track.key.encode() in savedIds
}

/** Remembers the list's gutter state and settles it once focus stops moving. */
@Composable
fun rememberTrackRows(
    saved: SavedUiState,
    onEnsureSaved: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onSaveTo: ((Track) -> Unit)? = null,
    onUnsave: ((Track) -> Unit)? = null,
    onRemoveFromPlaylist: ((Track, Int) -> Unit)? = null,
    neighbourKey: ((Int) -> Any?)? = null
): TrackRows {
    val focus = remember { TrackRowFocusState() }
    val bar = rememberRowActionBarState()
    focus.Settle()
    // The holder's identity is what lets a row skip: a fresh one on every recomposition hands every
    // visible row a new `rows`, and Compose's stability rules then have nothing to compare. The
    // callbacks are stable instances (the Compose compiler memoizes a lambda's instance, see strong
    // skipping), so keying the holder on them is enough to keep it for as long as nothing changed.
    return remember(
        focus,
        bar,
        saved.savedTrackIds,
        onEnsureSaved,
        onAddToQueue,
        onSaveTo,
        onUnsave,
        onRemoveFromPlaylist,
        neighbourKey
    ) {
        TrackRows(
            focus,
            bar,
            saved.savedTrackIds,
            onEnsureSaved,
            onAddToQueue,
            onSaveTo,
            onUnsave,
            onRemoveFromPlaylist,
            neighbourKey
        )
    }
}

/**
 * A track row with one gutter trigger. The trigger opens the contextual bar with the row's two
 * verbs: Membership first (Save to, which opens the page that holds Liked Songs and the playlists),
 * then the list's own Local action (Queue, or Remove from this playlist).
 *
 * The tap is the Direct action and needs no bar entry: on an album, playlist or artist page it
 * plays that one track now and keeps the queue behind it. The page's own Play tile is the anchor
 * that starts the collection and replaces the queue, so a row tap never has to be offered back.
 */
@Composable
fun TrackRow(
    key: Any,
    track: Track,
    rows: TrackRows,
    modifier: Modifier = Modifier,
    bodyModifier: Modifier = Modifier,
    index: Int? = null,
    /** The row's entry in a collection, when that index is not the display number. */
    entryIndex: Int? = null,
    showArt: Boolean = true,
    /** False hides the duration on screens where it is not part of the decision, such as search. */
    showDuration: Boolean = true,
    secondary: String = track.artist,
    /** Non-null marks this as the track playing now; see [RowAudio]. */
    audio: RowAudio? = null,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val selected = rows.bar.selection?.key == key
    val rowFocus = remember { FocusRequester() }
    RegisterRowFocus(rows.bar.rows, key, rowFocus)
    CloseRowActionsWhenDisposed(selected, rows.bar)
    GutterRow(key, rows.focus, modifier = modifier, content = { gutterVisible ->
        MediaRow(
            track,
            gutterRowModifier(key, selected, rows.focus, rowFocus, focusRequester, bodyModifier),
            index = index,
            showArt = showArt,
            secondary = secondary,
            audio = audio,
            // The square gets the right edge while it is visible.
            trailing = if (gutterVisible || !showDuration) null else formatListDuration(track.durationMs),
            onClick = {
                rows.focus.touchDismissed(key)
                onClick()
            }
        )
    }) {
        // The trigger and its focus state only exist while the gutter is open. A long list
        // otherwise pays for a focus modifier on every row it composes.
        val squareFocus = Modifier.gutterSquareFocus(key, rows.focus)
        RowActionSquare(
            color = SidekitTheme.colors.surfaceA4,
            label = "Actions for ${track.title}",
            content = { MeatballIcon() },
            modifier = squareFocus,
            onClick = {
                rows.focus.touchDismissed(key)
                // The Save-to page's Liked target needs the track's current state, and the gutter
                // opening is the moment the user is about to care about membership.
                rows.onEnsureSaved(track)
                val owned = rows.onRemoveFromPlaylist != null && entryIndex != null
                val removeFromPlaylist = rows.onRemoveFromPlaylist
                val unsave = rows.onUnsave
                val actions = rowActions(
                    when {
                        // Liked Songs is the membership target already, so its rows can only write
                        // membership one way: out. Save to would list the same target one page on.
                        unsave != null -> unsaveFromLikedRowAction(track.title) {
                            unsave(track)
                            // The row leaves the list, so the bar has to hold the record; it puts
                            // the track back through the same ensure-saved path Save to uses.
                            rows.bar.showRestore(
                                PendingRestore(
                                    label = "Restore track",
                                    description = "Restore ${track.title} to Liked Songs",
                                    onClick = { rows.onEnsureSaved(track) },
                                    returnKey = key
                                )
                            )
                        }

                        // The playlist is the target already, so there is no Membership slot: the
                        // list's own two verbs are the queue and the page's removal.
                        owned -> addToQueueRowAction(track.title) { rows.onAddToQueue(track) }

                        else -> rows.onSaveTo?.let { save -> saveToRowAction(track.title, saved = rows.saved(track)) { save(track) } }
                    },
                    if (owned) {
                        removeFromPlaylistRowAction(track.title) {
                            // Removal is destructive and cannot be undone at its old position, so
                            // the bar asks once more before writing.
                            rows.bar.show(
                                RowActionSelection(
                                    key = key,
                                    title = "Remove ${track.title}?",
                                    focusRequester = rowFocus,
                                    confirm = true,
                                    neighbourKey = rows.neighbourKey?.invoke(entryIndex),
                                    actions = rowActions(
                                        confirmRemoveFromPlaylistRowAction(track.title) {
                                            removeFromPlaylist(track, entryIndex)
                                        }
                                    )
                                )
                            )
                        }
                    } else {
                        addToQueueRowAction(track.title) { rows.onAddToQueue(track) }
                    }
                )
                rows.bar.show(
                    RowActionSelection(
                        key = key,
                        title = track.title,
                        focusRequester = rowFocus,
                        actions = actions
                    )
                )
            }
        )
    }
}

/**
 * A non-track media row (an episode inside a playlist). Its one gutter trigger follows the same
 * `•••` pattern as every other row: Notes first - the one Direct action the vocabulary allows
 * beside the tap - then Queue. Episodes have no saved-track endpoint, so Save stays
 * track-only, and their show is reached from Now Playing.
 */
@Composable
fun GutterMediaRow(
    key: Any,
    item: MediaItem,
    focus: RowGutterState,
    bar: RowActionBarState,
    modifier: Modifier = Modifier,
    index: Int? = null,
    showArt: Boolean = true,
    secondary: String = item.creator,
    /** Non-null marks this as the episode playing now; see [RowAudio]. */
    audio: RowAudio? = null,
    focusRequester: FocusRequester? = null,
    onAddToQueue: (MediaItem) -> Unit,
    /** Opens this item's notes; null when the page has no notes route for it. */
    onNotes: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val selected = bar.selection?.key == key
    val rowFocus = remember { FocusRequester() }
    CloseRowActionsWhenDisposed(selected, bar)
    GutterRow(key, focus, modifier = modifier, content = { gutterVisible ->
        MediaRow(
            item,
            Modifier
                .onFocusChanged { state ->
                    if (state.isFocused) focus.rowFocused(key) else focus.rowUnfocused(key)
                }
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            index = index,
            showArt = showArt,
            secondary = secondary,
            audio = audio,
            trailing = if (gutterVisible) null else formatListDuration(item.durationMs),
            onClick = {
                focus.touchDismissed(key)
                onClick()
            }
        )
    }) {
        GutterMeatball(
            key,
            item.title,
            focus,
            bar,
            rowFocus,
            rowActions(
                onNotes?.let { notes -> episodeNotesRowAction(item.title, notes) },
                addToQueueRowAction(item.title) { onAddToQueue(item) }
            )
        )
    }
}
