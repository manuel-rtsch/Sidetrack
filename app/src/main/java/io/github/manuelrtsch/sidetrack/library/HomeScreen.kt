package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.motion.BodyEntrance
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.HOME_HISTORY_LIMIT
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.LoadingScreen
import io.github.manuelrtsch.sidetrack.app.StatusScreen
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.DismissOnScroll
import io.github.manuelrtsch.sidetrack.core.HistoryRow
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.QueueTile
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.SeeMoreRow
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.listEndPadding
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.mediaContentType
import io.github.manuelrtsch.sidetrack.core.mediaRowKeys
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberRowActionBarState
import io.github.manuelrtsch.sidetrack.core.rowActionBarActions
import io.github.manuelrtsch.sidetrack.core.rowActions
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.core.settingsOption
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.playback.NowPlayingTile
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.section
import io.github.manuelrtsch.sidetrack.ui.ListItemRequester
import io.github.manuelrtsch.sidetrack.ui.declare
import io.github.manuelrtsch.sidetrack.ui.listCursorItem
import io.github.manuelrtsch.sidetrack.ui.listCursorKeys
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListItemModifier
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState
import kotlinx.coroutines.flow.StateFlow

/**
 * Holds the first Home of a cold launch behind the vinyl until the page has arrived.
 *
 * Sidekit's screens rise in over [BodyEntrance.DURATION_MS], each row lagging the one above it.
 * The home page draws its section label outside that stagger, so on a slow first start the label
 * is the only thing on screen while the tiles and rows climb in behind it: a page that looks half
 * built rather than loading. The cover lies over the page while the entrance plays underneath and
 * leaves in one frame, so the user only ever sees the finished page. Later visits compose with
 * [hold] false and keep the normal, quick arrival.
 *
 * [onArrived] releases the launch-time hold; it also runs if the screen is left mid-entrance, so
 * the hold can never outlive the visit that armed it.
 */
@Composable
internal fun HomeArrival(hold: Boolean, onArrived: () -> Unit, content: @Composable () -> Unit) {
    var covered by remember { mutableStateOf(hold) }
    if (covered) {
        LaunchedEffect(Unit) {
            // Wait on the frame clock, not wall time: the entrance only advances when frames do,
            // so a janky start must not uncover a page that is still climbing into place.
            val began = withFrameNanos { it }
            var now = began
            while (now - began < BodyEntrance.DURATION_MS * 1_000_000L) now = withFrameNanos { it }
            // The frame that reaches the duration also paints the entrance's final value.
            withFrameNanos { }
            covered = false
            onArrived()
        }
        DisposableEffect(Unit) { onDispose { onArrived() } }
    }
    Box(Modifier.fillMaxSize()) {
        content()
        if (covered) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(SidekitTheme.colors.dark)
                    // The page is live underneath, so swallow touches while it is hidden.
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    }
            ) {
                LoadingScreen(
                    title = LocalContext.current.resources.getString(R.string.app_name),
                    hint = null
                )
            }
        }
    }
}

@Composable
fun SidetrackHomeScreen(
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    sleepTimer: StateFlow<SleepTimerState>,
    onNowPlaying: () -> Unit,
    onLibrary: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onPlay: (MediaItem) -> Unit,
    onOpenQueue: () -> Unit,
    onAddToQueue: (MediaItem) -> Unit,
    /**
     * Opens the Save-to page for a history row; Home's rows carry the Membership verb in place of
     * the Forget one the History screen keeps. Null where the account cannot write playlists.
     */
    onSaveTo: ((Track) -> Unit)? = null,
    onHistory: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    // The slice is remembered so an unrelated state change (notice, save, etc.) does not give the
    // recent rows a new list instance and force them to rebuild.
    val recent = remember(playback.recent) { playback.recent.take(HOME_HISTORY_LIMIT) }
    val hasHistory = playback.recent.isNotEmpty()
    val recentGutters = rememberRowGutterState()
    val rowActions = rememberRowActionBarState()
    // The bar holds the two places a listener starts from, so home is where the collection is
    // entered: Library leads, and it is the one destination with no keypad key of its own (Sidekit
    // gives Home, Search and Now Playing one, and nothing else). The queue keeps its established
    // glyph in the tile beside Now Playing, where the landing page shows state rather than places.
    val resources = LocalContext.current.resources
    val baseActions = remember {
        listOf(
            SideAction(
                "library",
                resources.getString(R.string.action_library),
                SidekitIcon.Album,
                motion = ActionMotion.Forward,
                onClick = onLibrary
            ),
            SideAction(
                "search",
                resources.getString(R.string.action_search),
                SidekitIcon.Search,
                motion = ActionMotion.Forward,
                onClick = onSearch
            )
        )
    }
    val bar = rowActionBarActions(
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
    SidekitScaffold(
        title = resources.getString(R.string.app_name),
        modifier = Modifier.dismissRowActionsOnVerticalKey(rowActions),
        actions = bar,
        options = sidetrackOptions(resources, settingsOption(resources, onSettings))
    ) { padding ->
        val listState = rememberLazyListState()
        rowActions.DismissOnScroll(listState)
        val rowKeys = remember(recent) { mediaRowKeys(recent) }
        // The tiles lead the list, the way the library's category row does: a hold among the rows
        // stops on the first one, and only a fresh press climbs up onto the tiles.
        val cursor = rememberListCursor(padding, listState, listOf(recentGutters), topChrome = 1)
        // The tiles, the rows, and the Manage history row once there is any history to manage.
        // The history label between the tiles and the rows is not a place — nothing focusable
        // stands on it, so a step goes from the tiles straight to the first row, the way the queue
        // screen's section header is skipped.
        val places = buildList {
            add(0)
            addAll(2..recent.size + 1)
            if (hasHistory) add(recent.size + 2)
        }
        cursor.declare(places)

        @Composable
        fun Tiles(modifier: Modifier = Modifier) {
            SidekitItemRow(modifier) {
                NowPlayingTile(
                    playback.current,
                    playback.transport,
                    sleepTimer,
                    onNowPlaying,
                    Modifier.weight(1f)
                )
                QueueTile(onOpenQueue, Modifier.width(SidekitTheme.spacing.itemHeight))
            }
        }
        if (recent.isEmpty()) {
            // The page is the two top rows and a status block. The block is not a list item: a
            // LazyColumn measures its items with an unbounded height, so the block would pin itself
            // under the history label instead of centring in the space left below it.
            val gap = SidekitTheme.spacing.itemOuterGap
            Column(Modifier.fillMaxSize().padding(padding)) {
                Tiles()
                Spacer(Modifier.height(gap))
                SectionLabel(resources.getString(R.string.history_title))
                Spacer(Modifier.height(gap))
                StatusScreen(
                    resources.getString(R.string.home_nothing_played),
                    Modifier.weight(1f),
                    hint = resources.getString(R.string.home_nothing_played_hint)
                )
            }
            return@SidekitScaffold
        }
        SidekitList(
            padding,
            modifier = Modifier.listCursorKeys(cursor),
            state = listState,
            focusScroll = false
        ) {
            item(key = "tiles") {
                Tiles(
                    Modifier
                        .listFade(listState, 0)
                        .then(rememberListItemModifier(cursor, 0))
                )
            }
            item(key = "recentLabel") { SectionLabel(resources.getString(R.string.history_title)) }
            itemsIndexed(
                recent,
                key = { index, _ -> rowKeys[index] },
                contentType = { _, item -> mediaContentType(item) }
            ) { index, item ->
                val key = rowKeys[index]
                HistoryRow(
                    key,
                    item,
                    recentGutters,
                    rowActions,
                    Modifier
                        .listFade(listState, index + 2)
                        .then(rememberListItemModifier(cursor, index + 2)),
                    audio = playback.audioFor(item),
                    onAddToQueue = onAddToQueue,
                    onSaveTo = onSaveTo,
                    onClick = { onPlay(item) }
                )
            }
            if (hasHistory) {
                val moreIndex = recent.size + 2
                item(key = "moreHistory") {
                    SeeMoreRow(
                        resources.getString(R.string.home_manage_history),
                        loading = false,
                        onClick = onHistory,
                        modifier = Modifier
                            .listFade(listState, moreIndex)
                            .listEndPadding()
                            .then(rememberListItemModifier(cursor, moreIndex))
                    )
                }
            }
        }
    }
}
