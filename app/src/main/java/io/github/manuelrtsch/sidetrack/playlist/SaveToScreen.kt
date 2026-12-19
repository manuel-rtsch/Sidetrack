package io.github.manuelrtsch.sidetrack.playlist

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.sdk.ui.UndoWindowLifecycle
import hrln.interactive.sidekit.sdk.ui.rememberUndoWindow
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.EndOfListEgg
import io.github.manuelrtsch.sidetrack.app.StatusScreen
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.core.ArtworkTile
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.IconTile
import io.github.manuelrtsch.sidetrack.core.LibraryRow
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.PlaylistUiState
import io.github.manuelrtsch.sidetrack.core.PromptBack
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.TerminalRow
import io.github.manuelrtsch.sidetrack.core.TileTone
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.likedGlyph
import io.github.manuelrtsch.sidetrack.core.loadFailed
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.restoreAction
import io.github.manuelrtsch.sidetrack.core.restoreBar
import io.github.manuelrtsch.sidetrack.core.retryAction
import io.github.manuelrtsch.sidetrack.core.rowFocusTarget
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.ui.RowLinkArrowSize
import io.github.manuelrtsch.sidetrack.ui.playlistRowSubtext
import io.github.manuelrtsch.sidetrack.ui.rowSubtext
import kotlinx.coroutines.launch

/** The list index of the "Add to playlist" heading, after the header tiles. */
private const val PLAYLISTS_HEADER_INDEX = 1

/** The "New playlist" row: the first row under the heading, ahead of the playlists themselves. */
private const val NEW_PLAYLIST_INDEX = PLAYLISTS_HEADER_INDEX + 1

/** The first playlist in the list, after the header tiles, the heading and the New playlist row. */
private const val FIRST_PLAYLIST_INDEX = NEW_PLAYLIST_INDEX + 1

/**
 * Picks where a track should go: Liked Songs, or one of the playlists that accept items.
 *
 * The two-tile header shows what is being added (its cover) and the one destination that is not a
 * playlist (the Liked Songs toggle). The playlist choices follow under their own heading.
 *
 * Unliking here removes the track from Liked Songs, which is a destructive edit the user can take
 * back: the bar offers "Restore track" for the usual window, the same shape History uses. The page
 * title says "Save track to…" because that is what pressing the row's Save to offers.
 *
 * Only playlists that report [PlaylistActions.canAddItems] are listed. A target that the account
 * may not edit would otherwise be a button whose only outcome is a server refusal. The add is a
 * creation, so it is reported by the screen's notice ("Added track to playlist") and never offered
 * as Undo: Undo is reserved for destructive edits.
 *
 * Where the service can create, the heading is followed by [onCreatePlaylist]'s "New playlist"
 * row. It sits above the playlists rather than after them: a list pages, so a footer would be a
 * scroll away exactly when the account has no playlist to offer, and the new playlist is a
 * destination like any row under that heading, not a footnote to the list.
 */
@Composable
fun SaveToScreen(
    track: Track?,
    playlists: PlaylistUiState,
    saved: Boolean,
    chrome: ChromeUiState,
    /** The playlists an add is currently being written to; their rows say so. */
    adding: Set<String> = emptySet(),
    /** The playlists an add is currently being undone; their rows say so. */
    removing: Set<String> = emptySet(),
    /**
     * The playlist keys that already hold the track, so their rows carry the checkmark and the
     * tap writes nothing. Filled by the membership check on tap and by the session's cache of
     * opened playlists — never by a bulk scan of the account.
     */
    contained: Set<String> = emptySet(),
    /** Whether the service can create a playlist, which is what puts the New playlist row there. */
    canCreatePlaylist: Boolean = false,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onLike: () -> Unit,
    onCreatePlaylist: () -> Unit = {},
    onAdd: suspend (Playlist) -> PlaylistAddResult,
    onRemove: suspend (Playlist, Int) -> Boolean,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    // Unliking is a removal from the user's library, so it is offered back for the usual window.
    var pendingUnlike by remember { mutableStateOf(false) }
    val unlikeWindow = rememberUndoWindow { pendingUnlike = false }
    UndoWindowLifecycle(unlikeWindow) { pendingUnlike = false }
    LaunchedEffect(pendingUnlike) {
        if (pendingUnlike) unlikeWindow.start() else unlikeWindow.cancel()
    }
    // Membership is not in the playlist model, and asking every provider playlist up front would
    // be a request per row. Mark what this visit added instead: the index the writer returned is
    // what a second press removes, and the count updates from both writes. The checkmarks for
    // playlists that already held the track come from [contained]: a tap-time membership check and
    // the session's cache of opened playlists, never a bulk scan.
    var added by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    val choices = playlists.choices
    val resources = LocalContext.current.resources
    val loadFailed = playlists.error != null && choices.isEmpty()
    val baseActions = remember(loadFailed, onRetry) {
        sidetrackBack(resources.getString(R.string.action_back), onBack) +
            if (loadFailed) listOf(retryAction(onRetry, resources)) else emptyList()
    }
    val dismissUnlike = {
        unlikeWindow.cancel()
        pendingUnlike = false
    }
    PromptBack(live = pendingUnlike, onDismiss = dismissUnlike)
    val restore = if (pendingUnlike && track != null) {
        restoreAction(
            "restoreTrack",
            UiText.of(R.string.action_restore_track),
            UiText.of(R.string.a11y_restore_track_liked, track.title),
            LocalContext.current.resources
        ) {
            unlikeWindow.cancel()
            pendingUnlike = false
            onLike()
        }
    } else {
        null
    }
    val actions = if (restore != null) {
        restoreBar(restore, LocalContext.current.resources, dismissUnlike)
    } else {
        sidetrackActions(
            chrome,
            onDismissNotice,
            onOpenNowPlaying = {},
            onDismissNowPlaying = onDismissNowPlaying,
            onUndoQueueReplace = onUndoQueueReplace,
            resources = LocalContext.current.resources,
            // The picker has nowhere to open Now Playing, so the confirmation's leading button
            // would do nothing while hiding Back. The Queue screen drops it for the same reason.
            showNowPlayingNotice = false,
            actions = baseActions
        )
    }
    SidekitScaffold(
        title = resources.getString(R.string.save_to_title),
        actions = actions
    ) { padding ->
        if (track == null) {
            StatusScreen(
                resources.getString(R.string.save_to_track_gone),
                Modifier.fillMaxSize().padding(padding),
                hint = resources.getString(R.string.save_to_track_gone_hint)
            )
            return@SidekitScaffold
        }
        val listState = rememberLazyListState()
        val loading = playlists.loading && choices.isEmpty()
        val nothingToShow = choices.isEmpty() && playlists.loaded && !playlists.hasMore
        // Every row from here to the playlists shifts by the create row when the service offers it.
        val firstChoiceIndex = if (canCreatePlaylist) FIRST_PLAYLIST_INDEX else NEW_PLAYLIST_INDEX
        // A page can hold only read-only playlists; if the service says there is another page,
        // show the Load more row instead of declaring the account has no targets.
        val moreFocus = rememberLoadMoreFocus()
        LoadMoreFocus(
            moreFocus,
            listState,
            choices.size,
            playlists.loading,
            firstItemListIndex = firstChoiceIndex
        )
        SidekitList(padding, state = listState) {
            item(key = "tiles") {
                SaveToTiles(
                    track,
                    saved,
                    Modifier.listFade(listState, 0),
                    onClick = {
                        // A second press unlikes; the bar offers the track back immediately.
                        pendingUnlike = saved
                        onLike()
                    }
                )
            }
            item(key = "playlistsHeader") {
                SectionLabel(
                    resources.getString(R.string.save_to_playlists_header),
                    Modifier.listFade(listState, PLAYLISTS_HEADER_INDEX)
                )
            }
            // A create row is offered whatever the page says: it is the one target that does not
            // depend on the list, so a failed or empty page is exactly where it is worth most.
            if (canCreatePlaylist) {
                item(key = "newPlaylist") {
                    TerminalRow(
                        resources.getString(R.string.option_new_playlist),
                        Modifier.listFade(listState, NEW_PLAYLIST_INDEX),
                        onClick = onCreatePlaylist
                    )
                }
            }
            when {
                loading -> item(key = "loading") {
                    TerminalRow(
                        resources.getString(R.string.library_playlists_loading),
                        Modifier.listFade(listState, firstChoiceIndex),
                        loading = true
                    )
                }

                loadFailed -> item(key = "error") {
                    TerminalRow(
                        resources.getString(R.string.save_to_load_failed),
                        Modifier.listFade(listState, firstChoiceIndex),
                        linkArrow = true,
                        onClick = onRetry
                    )
                }

                nothingToShow -> item(key = "empty") {
                    TerminalRow(
                        resources.getString(R.string.save_to_no_playlists),
                        Modifier.listFade(listState, firstChoiceIndex),
                        // Point at the row above when the page can make one, at the Library when
                        // it cannot: the hint must never name a button that is not on the page.
                        secondary = resources.getString(
                            if (canCreatePlaylist) {
                                R.string.save_to_no_playlists_create_hint
                            } else {
                                R.string.save_to_no_playlists_hint
                            }
                        )
                    )
                }
            }
            itemsIndexed(
                choices,
                key = { _, playlist -> playlist.key.encode() },
                contentType = { _, _ -> "playlist" }
            ) { index, playlist ->
                val key = playlist.key.encode()
                val pending = key in adding
                val undoing = key in removing
                // The membership mark outranks the plain row but yields to this visit's own add,
                // which still offers its Undo; "Already added" is the check that ran on tap.
                val already = key in contained
                val addedAt = added[key]
                LibraryRow(
                    playlist.artRes,
                    playlist.name,
                    when {
                        pending -> rowSubtext(resources.getString(R.string.save_to_adding))
                        undoing -> rowSubtext(resources.getString(R.string.save_to_removing))
                        addedAt != null -> rowSubtext(resources.getString(R.string.save_to_added))
                        already -> rowSubtext(resources.getString(R.string.save_to_already_added))
                        else -> playlistRowSubtext(playlist)
                    },
                    Modifier.listFade(listState, index + firstChoiceIndex)
                        .rowFocusTarget(moreFocus, index),
                    artUrl = playlist.artUrl,
                    // A tap here adds; it never opens the playlist, so the row wears no "opens"
                    // chevron. The check is the only trailing mark, sized to the row's arrow slot
                    // so it sits like the loading record does rather than over it.
                    showArrow = false,
                    trailingContent = if (addedAt != null || already) {
                        {
                            SidekitIconImage(
                                SidekitIcon.Check,
                                size = RowLinkArrowSize,
                                tint = SidekitTheme.colors.successA1,
                                contentDescription = null
                            )
                        }
                    } else {
                        null
                    }
                ) {
                    // The registry refuses a second write for the same target; the row says
                    // "Adding…" or "Removing…" meanwhile so the tap does not look lost. A row
                    // already holding the track writes nothing at all: the checkmark is the answer.
                    // Unless this visit's own add placed it: the controller's success mark is the
                    // same membership the pre-tap check would have found, and the row's "Added"
                    // state is exactly the offer to take it back.
                    if (pending || undoing || (already && addedAt == null)) return@LibraryRow
                    scope.launch {
                        if (addedAt != null) {
                            if (onRemove(playlist, addedAt)) added = added - key
                        } else {
                            when (val result = onAdd(playlist)) {
                                is PlaylistAddResult.Added -> result.index?.let {
                                    added =
                                        added + (key to it)
                                }

                                else -> Unit
                            }
                        }
                    }
                }
            }
            if (playlists.hasMore) {
                val moreIndex = choices.size + firstChoiceIndex
                item(key = "more") {
                    LoadMoreRow(
                        resources.getString(R.string.more_playlists),
                        playlists.loading,
                        onLoadMore = {
                            moreFocus.onLoadMore(choices.size)
                            onLoadMore()
                        },
                        Modifier.listFade(listState, moreIndex),
                        focusState = moreFocus
                    )
                }
            } else {
                item(key = "egg") {
                    EndOfListEgg(choices.size)
                }
            }
        }
    }
}

/**
 * The two-tile header: the track's cover on the left, the Liked Songs toggle on the right. It
 * mirrors an artist page's artwork/follow pair, so the page reads as "this track, these
 * destinations" instead of a list of equal rows.
 *
 * The heart is a toggle in both directions, like Follow: the filled green tile means the track is
 * already liked, and pressing it again removes it.
 */
@Composable
private fun SaveToTiles(
    track: Track,
    saved: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val resources = LocalContext.current.resources
    SidekitItemRow(modifier) {
        ArtworkTile(
            track.artRes,
            stringResource(R.string.a11y_artwork_of, track.title),
            Modifier.weight(1f),
            track.artUrl
        )
        IconTile(
            likedGlyph(saved),
            if (saved) {
                resources.getString(
                    R.string.a11y_save_to_liked
                )
            } else {
                resources.getString(R.string.a11y_save_to_like)
            },
            onClick,
            tone = if (saved) TileTone.Active else TileTone.Neutral
        )
    }
}
