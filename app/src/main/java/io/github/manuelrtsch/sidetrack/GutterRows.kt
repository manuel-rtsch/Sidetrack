package io.github.manuelrtsch.sidetrack

import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.playback.formatListDuration
import io.github.manuelrtsch.sidetrack.ui.GutterRow
import io.github.manuelrtsch.sidetrack.ui.MeatballIcon
import io.github.manuelrtsch.sidetrack.ui.RowActionSquare
import io.github.manuelrtsch.sidetrack.ui.RowGutterState

/**
 * An artist row in a library list. Its gutter publishes Follow/Unfollow - the row's only
 * action and a Membership one - and nothing Local. Artist radio keeps its home on the artist
 * page and that page's Options, so the row does not need a third slot.
 */
@Composable
fun ArtistGutterRow(
    key: Any,
    artist: Artist,
    focus: RowGutterState,
    bar: RowActionBarState,
    modifier: Modifier = Modifier,
    bodyModifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    /** Non-null marks an artist whose tracks are playing; see [RowAudio]. */
    audio: RowAudio? = null,
    /** False on a service that cannot follow, which leaves the row without a gutter. */
    canFollow: Boolean = true,
    followed: Boolean = false,
    onFollow: () -> Unit = {},
    onClick: () -> Unit
) {
    val selected = bar.selection?.key == key
    val rowFocus = remember { FocusRequester() }
    CloseRowActionsWhenDisposed(selected, bar)
    if (!canFollow) {
        val plainModifier = modifier.then(bodyModifier).let { base ->
            if (focusRequester != null) base.focusRequester(focusRequester) else base
        }
        LibraryRow(
            artist.artRes,
            artist.name,
            stringResource(R.string.category_artist),
            plainModifier,
            artUrl = artist.artUrl,
            audio = audio,
            onClick = onClick
        )
        return
    }
    val actions = rowActions(followRowAction(artist.name, followed, onFollow))
    GutterRow(
        key,
        focus,
        modifier = modifier,
        content = { gutterVisible ->
            LibraryRow(
                artist.artRes,
                artist.name,
                stringResource(R.string.category_artist),
                gutterRowModifier(key, selected, focus, rowFocus, focusRequester, bodyModifier),
                artUrl = artist.artUrl,
                showArrow = !gutterVisible,
                audio = audio,
                onClick = {
                    focus.touchDismissed(key)
                    onClick()
                }
            )
        }
    ) {
        GutterMeatball(key, artist.name, focus, bar, rowFocus, actions)
    }
}

/**
 * Save/Unsave for a collection row. Saving writes membership; unsaving removes the row from the
 * list, so that press is red and the bar offers the item back through the usual undo window. The
 * restore runs the same toggle again, which is a save once the row is gone.
 */
private fun RowActionBarState.membershipAction(
    key: Any,
    title: String,
    noun: String,
    saved: Boolean,
    onSave: () -> Unit
): RowAction = saveRowAction(title, saved) {
    onSave()
    if (saved) {
        showRestore(
            PendingRestore(
                label = UiText.of(R.string.action_restore_noun, noun),
                description = UiText.of(R.string.action_restore_title_to_library, title),
                onClick = onSave,
                returnKey = key
            )
        )
    }
}

/**
 * An album row in a library list. This list's everyday verb first (Queue), then membership
 * (Save/Unsave). The album page keeps its Save tile: a row and a page are different shelves.
 */
@Composable
fun AlbumGutterRow(
    key: Any,
    album: Album,
    focus: RowGutterState,
    bar: RowActionBarState,
    modifier: Modifier = Modifier,
    bodyModifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    /** Non-null marks an album whose tracks are playing; see [RowAudio]. */
    audio: RowAudio? = null,
    saved: Boolean = false,
    onSave: () -> Unit = {},
    onAddToQueue: () -> Unit,
    onClick: () -> Unit
) {
    val secondary = if (album.year > 0) "${album.artist} · ${album.year}" else album.artist
    LibraryCollectionGutterRow(
        key,
        album.artRes,
        album.artUrl,
        album.title,
        secondary,
        focus,
        bar,
        rowActions(
            addToQueueRowAction(album.title, onClick = onAddToQueue),
            bar.membershipAction(key, album.title, "album", saved, onSave)
        ),
        modifier,
        bodyModifier,
        focusRequester,
        audio,
        onClick
    )
}

/**
 * A playlist row in the library. Queue first, then membership (Save/Unsave); editing the playlist
 * itself stays on its editor, one screen behind the page, where the name, the rows and Delete live.
 */
@Composable
fun PlaylistGutterRow(
    key: Any,
    playlist: Playlist,
    focus: RowGutterState,
    bar: RowActionBarState,
    modifier: Modifier = Modifier,
    bodyModifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    /** Non-null marks the playlist the queue was started from; see [RowAudio]. */
    audio: RowAudio? = null,
    saved: Boolean = false,
    onSave: () -> Unit = {},
    onAddToQueue: () -> Unit,
    onClick: () -> Unit
) {
    LibraryCollectionGutterRow(
        key,
        playlist.artRes,
        playlist.artUrl,
        playlist.name,
        playlistSubtitle(playlist),
        focus,
        bar,
        rowActions(
            addToQueueRowAction(playlist.name, onClick = onAddToQueue),
            bar.membershipAction(key, playlist.name, "playlist", saved, onSave)
        ),
        modifier,
        bodyModifier,
        focusRequester,
        audio,
        onClick
    )
}

/**
 * A podcast show row. The list's everyday verb first — Queue, which for a show means its latest
 * episode — then membership (Save/Unsave). Show notes stay on the page where the notes row already
 * reads them.
 */
@Composable
fun ShowGutterRow(
    key: Any,
    show: Show,
    focus: RowGutterState,
    bar: RowActionBarState,
    modifier: Modifier = Modifier,
    bodyModifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    /** Non-null marks a show whose episodes are playing; see [RowAudio]. */
    audio: RowAudio? = null,
    saved: Boolean = false,
    onSave: () -> Unit = {},
    onAddLatestToQueue: () -> Unit,
    onClick: () -> Unit
) {
    LibraryCollectionGutterRow(
        key,
        show.artRes,
        show.artUrl,
        show.name,
        show.publisher,
        focus,
        bar,
        rowActions(
            // A show queues its latest episode, and says `Queue` like every other row: the
            // description names the episode, the notice says an episode landed.
            addToQueueRowAction("latest episode of ${show.name}", onClick = onAddLatestToQueue),
            bar.membershipAction(key, show.name, "show", saved, onSave)
        ),
        modifier,
        bodyModifier,
        focusRequester,
        audio,
        onClick
    )
}

/** Shared meatball gutter for the three collection-shaped library rows: album, playlist and show. */
@Composable
private fun LibraryCollectionGutterRow(
    key: Any,
    @DrawableRes artRes: Int,
    artUrl: String?,
    title: String,
    secondary: String,
    focus: RowGutterState,
    bar: RowActionBarState,
    actions: List<RowAction>,
    modifier: Modifier = Modifier,
    bodyModifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    audio: RowAudio? = null,
    onClick: () -> Unit
) {
    val selected = bar.selection?.key == key
    val rowFocus = remember { FocusRequester() }
    CloseRowActionsWhenDisposed(selected, bar)
    GutterRow(
        key,
        focus,
        modifier = modifier,
        content = { gutterVisible ->
            LibraryRow(
                artRes,
                title,
                secondary,
                gutterRowModifier(key, selected, focus, rowFocus, focusRequester, bodyModifier),
                artUrl = artUrl,
                showArrow = !gutterVisible,
                audio = audio,
                onClick = {
                    focus.touchDismissed(key)
                    onClick()
                }
            )
        }
    ) {
        GutterMeatball(key, title, focus, bar, rowFocus, actions)
    }
}

/**
 * A Recently played/History row. Saving does not belong to history: that is what the saved lists
 * are for. Its contextual bar offers the two actions the context implies — replay it later, or
 * forget it.
 */
@Composable
fun HistoryRow(
    key: Any,
    item: MediaItem,
    focus: RowGutterState,
    bar: RowActionBarState,
    modifier: Modifier = Modifier,
    secondary: String = item.creator,
    /** History keeps what is playing now; the row says so with the chip and the progress line. */
    audio: RowAudio? = null,
    focusRequester: FocusRequester? = null,
    /** The row that takes this one's place once it is forgotten, for the cursor. */
    neighbourKey: Any? = null,
    onAddToQueue: (MediaItem) -> Unit,
    onRemove: (MediaItem) -> (() -> Unit)?,
    onClick: () -> Unit
) {
    val selected = bar.selection?.key == key
    val rowFocus = remember { FocusRequester() }
    RegisterRowFocus(bar.rows, key, rowFocus)
    CloseRowActionsWhenDisposed(selected, bar)
    GutterRow(key, focus, modifier = modifier, content = { gutterVisible ->
        MediaRow(
            item,
            gutterRowModifier(key, selected, focus, rowFocus, focusRequester),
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
                addToQueueRowAction(item.title) { onAddToQueue(item) },
                removeFromHistoryRowAction(item.title) {
                    val undo = onRemove(item)
                    if (undo != null) {
                        bar.showRestore(
                            PendingRestore(
                                label = UiText.of(R.string.action_restore_track),
                                description = UiText.of(R.string.action_restore_title_to_history, item.title),
                                onClick = undo,
                                returnKey = key,
                                neighbourKey = neighbourKey
                            )
                        )
                    }
                }
            )
        )
    }
}
