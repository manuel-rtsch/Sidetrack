package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.EndOfListEgg
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.DismissOnScroll
import io.github.manuelrtsch.sidetrack.core.HistoryRow
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.PendingRestore
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.mediaContentType
import io.github.manuelrtsch.sidetrack.core.mediaRowKeys
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.rememberReturnPosition
import io.github.manuelrtsch.sidetrack.core.rememberRowActionBarState
import io.github.manuelrtsch.sidetrack.core.rowActionBarActions
import io.github.manuelrtsch.sidetrack.core.rowActions
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.ui.ListItemRequester
import io.github.manuelrtsch.sidetrack.ui.declare
import io.github.manuelrtsch.sidetrack.ui.listCursorItem
import io.github.manuelrtsch.sidetrack.ui.listCursorKeys
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListItemModifier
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
    onClearHistory: () -> Boolean = { false },
    onUndoClearHistory: () -> Unit = {},
    onUndoQueueReplace: () -> Unit = {}
) {
    val resources = LocalContext.current.resources
    val baseActions =
        remember {
            listOf(sidetrackBack(resources.getString(R.string.action_home), onBack).first())
        }
    val rowActions = rememberRowActionBarState()
    val actions = rowActionBarActions(
        rowActions,
        sidetrackActions(
            chrome,
            onDismissNotice,
            onNowPlaying,
            onDismissNowPlaying,
            baseActions,
            onUndoQueueReplace,
            resources = resources
        ),
        resources = resources
    )
    // The gutter follows the focused row, or a long press when the list is driven by touch.
    val gutters = rememberRowGutterState()
    // Clearing is an edit to the whole list, so it lives in Options beside the queue's own clear
    // rather than in Settings, where it sat two levels away from the history it removes. An empty
    // list offers nothing to clear, so the entry disappears instead of sitting dead.
    val clearOption = if (playback.recent.isNotEmpty()) {
        SideAction(
            key = "clearHistory",
            label = resources.getString(R.string.action_clear),
            icon = SidekitIcon.DeleteForever,
            tone = ActionTone.Destructive,
            contentDescription = resources.getString(R.string.a11y_clear_history),
            onClick = {
                rowActions.close()
                if (onClearHistory()) {
                    // The same offer every list edit uses: the inverse in the bar, timed, and the
                    // clear only kept once the window closes.
                    rowActions.showRestore(
                        PendingRestore(
                            label = UiText.of(R.string.action_restore_history),
                            description = UiText.of(R.string.a11y_restore_history_description),
                            onClick = onUndoClearHistory
                        )
                    )
                    // Nothing is left to hold the gutter, and the bar keeps the cursor anyway.
                    gutters.focusedKey = null
                }
            }
        )
    } else {
        null
    }
    SidekitScaffold(
        title = resources.getString(R.string.history_title),
        modifier = Modifier.dismissRowActionsOnVerticalKey(rowActions),
        actions = actions,
        options = sidetrackOptions(resources, clearOption, onNowPlaying = onNowPlaying)
    ) { padding ->
        val listState = rememberLazyListState()
        rowActions.DismissOnScroll(listState)
        // Saved: a return from a row's page must still draw the rows the position points at.
        var shown by rememberSaveable { mutableStateOf(CATALOG_PAGE_SIZE) }
        val visible = playback.recent.take(shown)
        val moreFocus = rememberLoadMoreFocus()
        val paged = playback.recent.size > visible.size
        val cursor = rememberListCursor(padding, listState, listOf(gutters))
        cursor.declare(if (paged) visible.size else visible.size - 1)
        LoadMoreFocus(moreFocus, cursor, visible.size, loading = false, firstItemListIndex = 0)
        val rowKeys = remember(visible) { mediaRowKeys(visible) }
        // Coming back from Save to (or from Now Playing) keeps the row the cursor was on, and the
        // slot it was reading at.
        rememberReturnPosition(
            listState = listState,
            identity = "history",
            rowKeys = rowKeys,
            cursorKey = gutters.focusedKey,
            requestRow = rowActions.rows::request
        )
        SidekitList(
            padding,
            modifier = Modifier.listCursorKeys(cursor),
            state = listState,
            focusScroll = false
        ) {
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
                    Modifier.listFade(
                        listState,
                        index
                    ).then(rememberListItemModifier(cursor, index)),
                    audio = playback.audioFor(item),
                    neighbourKey = rowKeys.getOrNull(index + 1) ?: rowKeys.getOrNull(index - 1),
                    onAddToQueue = onAddToQueue,
                    onRemove = onRemove,
                    onClick = { onPlay(item) }
                )
            }
            if (playback.recent.size > visible.size) {
                val moreIndex = visible.size
                item(key = "moreHistory") {
                    ListItemRequester(cursor, moreIndex, moreFocus.moreFocus)
                    LoadMoreRow(
                        resources.getString(R.string.more_history),
                        loading = false,
                        onLoadMore = {
                            moreFocus.onLoadMore(visible.size)
                            shown += CATALOG_PAGE_SIZE
                        },
                        modifier = Modifier
                            .listFade(listState, moreIndex)
                            .listCursorItem(cursor, moreIndex),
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
