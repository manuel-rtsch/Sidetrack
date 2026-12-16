package io.github.manuelrtsch.sidetrack.playlist

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.MediaRow
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.TerminalRow
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.listEndPadding
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.ui.RowLinkArrowSize
import io.github.manuelrtsch.sidetrack.ui.mediaRowSubtext
import io.github.manuelrtsch.sidetrack.ui.rowSubtext
import kotlinx.coroutines.launch

/**
 * Adds recently played tracks to a playlist the editor opened. The rows write as they are pressed;
 * there is no draft here and no Undo, because an add is a creation, not a destructive edit. The
 * checkmark is the membership answer, whether the track was already there or this visit added it.
 *
 * The picker is deliberately separate from the global search: that state has one query for the
 * whole app, and opening it from here would replace what the user left on the Search page.
 */
@Composable
fun PlaylistAddSongsScreen(
    collection: Collection,
    recentTracks: List<Track>,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onAdd: suspend (Track) -> PlaylistAddResult,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    val resources = LocalContext.current.resources
    val scope = rememberCoroutineScope()
    val tracks = remember(recentTracks) { recentTracks.distinctBy { it.key.encode() } }
    val contained = remember(collection.items) {
        collection.items.mapNotNull { (it as? Track)?.key?.encode() }.toSet()
    }
    var added by remember(collection.id) { mutableStateOf(emptySet<String>()) }
    var adding by remember(collection.id) { mutableStateOf(emptySet<String>()) }
    val actions = sidetrackActions(
        chrome,
        onDismissNotice,
        onOpenNowPlaying = {},
        onDismissNowPlaying = onDismissNowPlaying,
        onUndoQueueReplace = onUndoQueueReplace,
        resources = resources,
        // The picker has nowhere to open Now Playing, so the confirmation's leading button would
        // do nothing while hiding Back.
        showNowPlayingNotice = false,
        actions = listOf(SideAction.back("back", resources.getString(R.string.action_back), onBack))
    )
    SidekitScaffold(
        title = resources.getString(R.string.playlist_add_songs),
        actions = actions
    ) { padding ->
        val listState = rememberLazyListState()
        SidekitList(padding, state = listState) {
            item(key = "recentHeader") {
                SectionLabel(
                    resources.getString(R.string.playlist_add_songs_recent),
                    Modifier.listFade(listState, 0)
                )
            }
            if (tracks.isEmpty()) {
                item(key = "empty") {
                    TerminalRow(
                        resources.getString(R.string.playlist_add_songs_empty),
                        Modifier
                            .listFade(listState, 1)
                            // The list's end when there are no tracks to add: the row carries the
                            // shared trailing air like every terminal footer.
                            .listEndPadding(),
                        secondary = resources.getString(R.string.playlist_add_songs_empty_hint)
                    )
                }
            }
            itemsIndexed(
                tracks,
                key = { _, track -> "recent:${track.key.encode()}" },
                contentType = { _, _ -> "track" }
            ) { index, track ->
                val key = track.key.encode()
                val pending = key in adding
                val addedHere = key in added
                val already = addedHere || key in contained
                MediaRow(
                    track,
                    Modifier.listFade(listState, index + 1),
                    subtext = when {
                        pending -> rowSubtext(resources.getString(R.string.save_to_adding))

                        addedHere -> rowSubtext(resources.getString(R.string.save_to_added))

                        key in contained -> rowSubtext(
                            resources.getString(R.string.save_to_already_added)
                        )

                        else -> mediaRowSubtext(track)
                    },
                    trailingContent = if (already) {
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
                    },
                    checked = already,
                    onClick = {
                        if (pending || already) return@MediaRow
                        adding = adding + key
                        scope.launch {
                            try {
                                when (onAdd(track)) {
                                    is PlaylistAddResult.Added -> added = added + key
                                    PlaylistAddResult.AlreadyPresent -> added = added + key
                                    PlaylistAddResult.Failed -> Unit
                                }
                            } finally {
                                adding = adding - key
                            }
                        }
                    }
                )
            }
            if (tracks.isEmpty()) {
                // Nothing follows the empty row: give the list its one shared breath of air under
                // the last element, the way every terminal footer does.
                item(key = "endPadding") {
                    Spacer(Modifier.height(SidekitTheme.spacing.compactRowHeight / 2))
                }
            }
        }
    }
}
