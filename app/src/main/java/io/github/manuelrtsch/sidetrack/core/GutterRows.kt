package io.github.manuelrtsch.sidetrack.core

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
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.playback.RowAudio
import io.github.manuelrtsch.sidetrack.playback.formatListDuration
import io.github.manuelrtsch.sidetrack.ui.GutterRow
import io.github.manuelrtsch.sidetrack.ui.MeatballIcon
import io.github.manuelrtsch.sidetrack.ui.RowActionSquare
import io.github.manuelrtsch.sidetrack.ui.RowGutterState
import io.github.manuelrtsch.sidetrack.ui.RowSubtextText
import io.github.manuelrtsch.sidetrack.ui.albumRowSubtext
import io.github.manuelrtsch.sidetrack.ui.artistRowSubtext
import io.github.manuelrtsch.sidetrack.ui.mediaRowSubtext
import io.github.manuelrtsch.sidetrack.ui.playlistRowSubtext
import io.github.manuelrtsch.sidetrack.ui.showRowSubtext

/**
 * An artist row in a library or search list. Its gutter publishes the row's own verb first -
 * artist radio, the slot Queue fills on a collection row - then Follow/Unfollow, the Membership
 * one. Every media row therefore reads the same way: `[this item's verb] | [membership]`.
 *
 * A service that can neither build a station nor follow leaves the row without a gutter at all:
 * an empty bar is worse than no square.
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
    /** Non-null marks the artist as followed; see [SavedBadge]. */
    savedBadge: SavedBadge? = null,
    /** False on a service that cannot follow, which drops the Membership slot. */
    canFollow: Boolean = true,
    /** False on a service that cannot build a station, which drops the row's first slot. */
    canRadio: Boolean = false,
    followed: Boolean = false,
    onFollow: () -> Unit = {},
    onRadio: () -> Unit = {},
    onClick: () -> Unit
) {
    val selected = bar.selection?.key == key
    val rowFocus = remember { FocusRequester() }
    RegisterRowFocus(bar.rows, key, rowFocus)
    CloseRowActionsWhenDisposed(selected, bar)
    if (!canFollow && !canRadio) {
        val plainModifier = modifier.then(bodyModifier)
            .onFocusChanged { state ->
                if (state.isFocused) focus.rowFocused(key) else focus.rowUnfocused(key)
            }
            .let { base ->
                if (focusRequester != null) base.focusRequester(focusRequester) else base
            }
        LibraryRow(
            artist.artRes,
            artist.name,
            artistRowSubtext(artist),
            plainModifier,
            artUrl = artist.artUrl,
            audio = audio,
            savedBadge = savedBadge,
            onClick = onClick
        )
        return
    }
    val actions = rowActions(
        if (canRadio) artistRadioRowAction(artist.name, onRadio) else null,
        if (canFollow) {
            bar.membershipAction(
                key = key,
                title = artist.name,
                noun = stringResource(R.string.noun_artist),
                member = followed,
                onToggle = onFollow,
                follow = true
            )
        } else {
            null
        }
    )
    GutterRow(
        key,
        focus,
        modifier = modifier,
        content = { gutterVisible ->
            LibraryRow(
                artist.artRes,
                artist.name,
                artistRowSubtext(artist),
                gutterRowModifier(key, selected, focus, rowFocus, focusRequester, bodyModifier),
                artUrl = artist.artUrl,
                showArrow = !gutterVisible,
                audio = audio,
                savedBadge = savedBadge,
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
 * A row's membership toggle: Save/Unsave for a collection, Follow/Unfollow for an artist.
 *
 * Both directions are membership of the user's library, so both are built here and both offer the
 * removal back: the toggle writes, the row leaves the list it was read in, and the bar holds the
 * offer that puts it back through the usual undo window. The restore runs the same toggle again,
 * which is an add once the row is gone. [member] is the state the label and tone read; [noun] names
 * the kind of thing in the offer, never the item.
 */
private fun RowActionBarState.membershipAction(
    key: Any,
    title: String,
    noun: String,
    member: Boolean,
    onToggle: () -> Unit,
    /** True builds Follow/Unfollow, false builds Save/Unsave: the glyph and labels differ. */
    follow: Boolean = false
): RowAction {
    val press = {
        onToggle()
        if (member) {
            showRestore(
                PendingRestore(
                    label = UiText.of(R.string.action_restore_noun, noun),
                    description = UiText.of(R.string.a11y_restore_title_to_library, title),
                    onClick = onToggle,
                    returnKey = key
                )
            )
        }
    }
    return if (follow) {
        followRowAction(
            title,
            member,
            press
        )
    } else {
        saveRowAction(title, member, press)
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
    /** Non-null marks the collection as saved; see [SavedBadge]. */
    savedBadge: SavedBadge? = null,
    /** False drops the Membership slot while the session cannot write the account's library. */
    canSave: Boolean = true,
    onSave: () -> Unit = {},
    onAddToQueue: () -> Unit,
    onClick: () -> Unit
) {
    LibraryCollectionGutterRow(
        key,
        album.artRes,
        album.artUrl,
        album.title,
        albumRowSubtext(album),
        focus,
        bar,
        rowActions(
            addToQueueRowAction(album.title, onClick = onAddToQueue),
            if (canSave) {
                bar.membershipAction(
                    key,
                    album.title,
                    stringResource(R.string.noun_album),
                    saved,
                    onSave
                )
            } else {
                null
            }
        ),
        modifier,
        bodyModifier,
        focusRequester,
        audio,
        savedBadge,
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
    /** Non-null marks the collection as saved; see [SavedBadge]. */
    savedBadge: SavedBadge? = null,
    /** False drops the Membership slot while the session cannot write the account's library. */
    canSave: Boolean = true,
    onSave: () -> Unit = {},
    onAddToQueue: () -> Unit,
    onClick: () -> Unit
) {
    LibraryCollectionGutterRow(
        key,
        playlist.artRes,
        playlist.artUrl,
        playlist.name,
        playlistRowSubtext(playlist),
        focus,
        bar,
        rowActions(
            addToQueueRowAction(playlist.name, onClick = onAddToQueue),
            if (canSave) {
                bar.membershipAction(
                    key,
                    playlist.name,
                    stringResource(R.string.noun_playlist),
                    saved,
                    onSave
                )
            } else {
                null
            }
        ),
        modifier,
        bodyModifier,
        focusRequester,
        audio,
        savedBadge,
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
    /** Non-null marks the collection as saved; see [SavedBadge]. */
    savedBadge: SavedBadge? = null,
    /** False drops the Membership slot while the session cannot write the account's library. */
    canSave: Boolean = true,
    onSave: () -> Unit = {},
    onAddLatestToQueue: () -> Unit,
    onClick: () -> Unit
) {
    LibraryCollectionGutterRow(
        key,
        show.artRes,
        show.artUrl,
        show.name,
        showRowSubtext(show),
        focus,
        bar,
        rowActions(
            // A show queues its latest episode, and says `Queue` like every other row: the
            // description names the episode, the notice says an episode landed.
            addToQueueRowAction(
                stringResource(R.string.noun_latest_episode, show.name),
                onClick = onAddLatestToQueue
            ),
            if (canSave) {
                bar.membershipAction(
                    key,
                    show.name,
                    stringResource(R.string.noun_show),
                    saved,
                    onSave
                )
            } else {
                null
            }
        ),
        modifier,
        bodyModifier,
        focusRequester,
        audio,
        savedBadge,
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
    subtext: RowSubtextText,
    focus: RowGutterState,
    bar: RowActionBarState,
    actions: List<RowAction>,
    modifier: Modifier = Modifier,
    bodyModifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    audio: RowAudio? = null,
    savedBadge: SavedBadge? = null,
    onClick: () -> Unit
) {
    val selected = bar.selection?.key == key
    val rowFocus = remember { FocusRequester() }
    RegisterRowFocus(bar.rows, key, rowFocus)
    CloseRowActionsWhenDisposed(selected, bar)
    GutterRow(
        key,
        focus,
        modifier = modifier,
        content = { gutterVisible ->
            LibraryRow(
                artRes,
                title,
                subtext,
                gutterRowModifier(key, selected, focus, rowFocus, focusRequester, bodyModifier),
                artUrl = artUrl,
                showArrow = !gutterVisible,
                audio = audio,
                savedBadge = savedBadge,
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
 * A Recently played/History row. The History screen is where history is managed, so its row's bar
 * offers the two actions the context implies — replay it later, or forget it. Home is a landing
 * page: its rows trade Forget for the Membership verb every other track row wears, Save to, which
 * opens the library's Save-to page. A row the Save-to cannot take (an episode, or an account that
 * cannot write playlists) offers no Membership action rather than a dead one.
 */
@Composable
fun HistoryRow(
    key: Any,
    item: MediaItem,
    focus: RowGutterState,
    bar: RowActionBarState,
    modifier: Modifier = Modifier,
    subtext: RowSubtextText = mediaRowSubtext(item),
    /** History keeps what is playing now; the row says so with the chip and the progress line. */
    audio: RowAudio? = null,
    focusRequester: FocusRequester? = null,
    /** The row that takes this one's place once it is forgotten, for the cursor. */
    neighbourKey: Any? = null,
    onAddToQueue: (MediaItem) -> Unit,
    /** The Forget action of the History screen; Home omits it and offers [onSaveTo] instead. */
    onRemove: ((MediaItem) -> (() -> Unit)?)? = null,
    /**
     * The Save-to action that replaces Forget on Home; null leaves the row without a Membership
     * action (no playlist-edit capability, or the item is not a track).
     */
    onSaveTo: ((Track) -> Unit)? = null,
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
            subtext = subtext,
            audio = audio,
            trailing = if (gutterVisible) null else formatListDuration(item.durationMs),
            onClick = {
                focus.touchDismissed(key)
                onClick()
            }
        )
    }) {
        val track = item as? Track
        val membership = when {
            onSaveTo != null && track != null -> saveToRowAction(item.title) { onSaveTo(track) }

            onRemove != null -> removeFromHistoryRowAction(item.title) {
                val undo = onRemove(item)
                if (undo != null) {
                    bar.showRestore(
                        PendingRestore(
                            label = UiText.of(R.string.action_restore_track),
                            description = UiText.of(
                                R.string.a11y_restore_title_to_history,
                                item.title
                            ),
                            onClick = undo,
                            returnKey = key,
                            neighbourKey = neighbourKey
                        )
                    )
                }
            }

            else -> null
        }
        GutterMeatball(
            key,
            item.title,
            focus,
            bar,
            rowFocus,
            rowActions(
                addToQueueRowAction(item.title) { onAddToQueue(item) },
                membership
            )
        )
    }
}
