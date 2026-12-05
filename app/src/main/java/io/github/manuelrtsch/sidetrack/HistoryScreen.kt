package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import io.github.manuelrtsch.sidetrack.ui.ListFocusGlide
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState

/**
 * The full recently played list. Home previews one page of it; this screen shows the rest in the
 * same batches and lets the user drop an entry without losing the playable queue.
 */
@Composable
fun HistoryScreen(
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onPlay: (MediaItem) -> Unit,
    onAddToQueue: (MediaItem) -> Unit,
    onRemove: (MediaItem) -> (() -> Unit)?,
    onNowPlaying: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    val resources = LocalContext.current.resources
    val baseActions = remember { listOf(sidetrackBack(resources.getString(R.string.action_home), onBack).first()) }
    val rowActions = rememberRowActionBarState()
    val actions = rowActionBarActions(
        rowActions,
        sidetrackActions(chrome, onDismissNotice, onNowPlaying, onDismissNowPlaying, baseActions, onUndoQueueReplace, resources = resources),
        resources = resources
    )
    SidekitScaffold(
        title = resources.getString(R.string.history_title),
        modifier = Modifier.dismissRowActionsOnVerticalKey(rowActions),
        actions = actions,
        options = sidetrackOptions(resources, onNowPlaying = onNowPlaying)
    ) { padding ->
        val listState = rememberLazyListState()
        rowActions.DismissOnScroll(listState)
        // The gutter follows the focused row, or a long press when the list is driven by touch.
        val gutters = rememberRowGutterState()
        val focusSpec = ListFocusGlide(padding, listState, gutters)
        val shown = remember { mutableIntStateOf(CATALOG_PAGE_SIZE) }
        val visible = playback.recent.take(shown.intValue)
        val moreFocus = rememberLoadMoreFocus()
        LoadMoreFocus(moreFocus, listState, visible.size, loading = false, firstItemListIndex = 0)
        val rowKeys = remember(visible) { mediaRowKeys(visible) }
        SidekitList(padding, modifier = focusSpec, state = listState, focusScroll = false) {
            // History is local-only and has no empty state: with no entries the list is simply
            // blank. A track can be played again, so the keys carry their occurrence rank.
            itemsIndexed(
                visible,
                key = { index, _ -> rowKeys[index] },
                contentType = { _, item -> mediaContentType(item) }
            ) { index, item ->
                val key = rowKeys[index]
                HistoryRow(
                    key,
                    item,
                    gutters,
                    rowActions,
                    Modifier.listFade(listState, index),
                    audio = playback.audioFor(item),
                    focusRequester = moreFocus.requesterFor(index),
                    neighbourKey = rowKeys.getOrNull(index + 1) ?: rowKeys.getOrNull(index - 1),
                    onAddToQueue = onAddToQueue,
                    onRemove = onRemove,
                    onClick = { onPlay(item) }
                )
            }
            if (playback.recent.size > visible.size) {
                val moreIndex = visible.size
                item(key = "moreHistory") {
                    LoadMoreRow(
                        resources.getString(R.string.more_history),
                        loading = false,
                        onLoadMore = {
                            moreFocus.onLoadMore(visible.size)
                            shown.intValue += CATALOG_PAGE_SIZE
                        },
                        modifier = Modifier.listFade(listState, moreIndex),
                        focusState = moreFocus
                    )
                }
            } else {
                item(key = "egg") {
                    EndOfListEgg(playback.recent.size)
                }
            }
        }
    }
}
