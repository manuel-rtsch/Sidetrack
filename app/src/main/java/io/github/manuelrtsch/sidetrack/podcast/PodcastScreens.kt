package io.github.manuelrtsch.sidetrack.podcast

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.action.LocalChrome
import hrln.interactive.sidekit.design.components.SidekitCard
import hrln.interactive.sidekit.design.components.SidekitItemRow
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.EndOfListEgg
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ArtworkTile
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.CloseRowActionsWhenDisposed
import io.github.manuelrtsch.sidetrack.core.ContextPlayTile
import io.github.manuelrtsch.sidetrack.core.Cover
import io.github.manuelrtsch.sidetrack.core.DismissOnScroll
import io.github.manuelrtsch.sidetrack.core.EmptyMessage
import io.github.manuelrtsch.sidetrack.core.GutterMeatball
import io.github.manuelrtsch.sidetrack.core.IconTile
import io.github.manuelrtsch.sidetrack.core.ListItemContentInset
import io.github.manuelrtsch.sidetrack.core.LoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.LoadMoreRow
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.RegisterRowFocus
import io.github.manuelrtsch.sidetrack.core.RowActionBarState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.SkipTile
import io.github.manuelrtsch.sidetrack.core.TileTone
import io.github.manuelrtsch.sidetrack.core.addToQueueOption
import io.github.manuelrtsch.sidetrack.core.addToQueueRowAction
import io.github.manuelrtsch.sidetrack.core.artworkShapeFor
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.core.episodeNotesRowAction
import io.github.manuelrtsch.sidetrack.core.gutterRowModifier
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberLoadMoreFocus
import io.github.manuelrtsch.sidetrack.core.rememberReturnPosition
import io.github.manuelrtsch.sidetrack.core.rememberRowActionBarState
import io.github.manuelrtsch.sidetrack.core.rowActionBarActions
import io.github.manuelrtsch.sidetrack.core.rowActions
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.savedCollectionGlyph
import io.github.manuelrtsch.sidetrack.core.showNotesAction
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.sidetrackBar
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.data.EPISODE_MIN_RESUME_MS
import io.github.manuelrtsch.sidetrack.data.EpisodeProgress
import io.github.manuelrtsch.sidetrack.playback.ProgressLine
import io.github.manuelrtsch.sidetrack.playback.RowAudio
import io.github.manuelrtsch.sidetrack.playback.RowPlaybackLine
import io.github.manuelrtsch.sidetrack.playback.RowProgressActiveHeight
import io.github.manuelrtsch.sidetrack.playback.playbackState
import io.github.manuelrtsch.sidetrack.ui.GutterRow
import io.github.manuelrtsch.sidetrack.ui.InfoLine
import io.github.manuelrtsch.sidetrack.ui.ListItemRequester
import io.github.manuelrtsch.sidetrack.ui.MeatballIcon
import io.github.manuelrtsch.sidetrack.ui.RowActionSquare
import io.github.manuelrtsch.sidetrack.ui.RowGutterState
import io.github.manuelrtsch.sidetrack.ui.collectionInfo
import io.github.manuelrtsch.sidetrack.ui.declare
import io.github.manuelrtsch.sidetrack.ui.gutterSquareFocus
import io.github.manuelrtsch.sidetrack.ui.keyScroll
import io.github.manuelrtsch.sidetrack.ui.listCursorItem
import io.github.manuelrtsch.sidetrack.ui.listCursorKeys
import io.github.manuelrtsch.sidetrack.ui.rememberListCursor
import io.github.manuelrtsch.sidetrack.ui.rememberListItemModifier
import io.github.manuelrtsch.sidetrack.ui.rememberRowGutterState

/** How long the focused episode's notes take to unfold under the card. */
private const val EPISODE_NOTES_ANIM_MS = 180

/**
 * A podcast show page. It shares the collection header grammar but gives episodes their own row:
 * real publishing number, publication date, running time and, below the row under the cursor, a
 * three-line notes section of its own. The list has no heading: the page title and the play tile
 * already say what it is.
 */
@Composable
fun ShowScreen(
    collection: Collection,
    saved: SavedUiState,
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    episodeProgress: Map<String, EpisodeProgress>,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onPlayPause: () -> Unit,
    onItem: (Int) -> Unit,
    onSave: () -> Unit,
    onAddLatestToQueue: () -> Unit,
    onAddItemToQueue: (MediaItem) -> Unit,
    onNowPlaying: () -> Unit,
    onArtwork: () -> Unit,
    onLoadMore: () -> Unit,
    loadingMore: Boolean,
    moreFailed: Boolean = false,
    onShowNotes: () -> Unit,
    onEpisodeNotes: (Episode) -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    val colors = SidekitTheme.colors
    val savedCollection = collection.key.encode() in saved.savedCollectionKeys
    val resources = LocalContext.current.resources
    val back = remember { sidetrackBack(resources.getString(R.string.action_back), onBack).first() }
    val rowActions = rememberRowActionBarState()
    val showNotes = remember(collection.description) { plainPodcastText(collection.description) }
    // The notes preview stays at the top of the list; the reader is the bar's second button, so it
    // is one press away from anywhere in an episode list that can run for hundreds of rows.
    val notes = remember(showNotes, resources, onShowNotes) {
        if (showNotes.isBlank()) null else showNotesAction(resources, onShowNotes)
    }
    val actions = rowActionBarActions(
        rowActions,
        sidetrackBar(
            chrome,
            onDismissNotice,
            onNowPlaying,
            onDismissNowPlaying,
            back,
            extra = listOfNotNull(notes),
            onUndoQueueReplace = onUndoQueueReplace,
            resources = LocalContext.current.resources
        ),
        resources = LocalContext.current.resources
    )
    val options = sidetrackOptions(
        resources,
        collection.items.firstOrNull()?.let {
            addToQueueOption(resources, onClick = onAddLatestToQueue)
        },
        onNowPlaying = onNowPlaying
    )
    SidekitScaffold(
        title = collection.title,
        modifier = Modifier.dismissRowActionsOnVerticalKey(rowActions),
        actions = actions,
        options = options
    ) { padding ->
        val listState = rememberLazyListState()
        rowActions.DismissOnScroll(listState)
        val playFocus = remember { FocusRequester() }
        val resources = LocalContext.current.resources
        val moreFocus = rememberLoadMoreFocus()
        val gutters = rememberRowGutterState()
        LaunchedEffect(collection.id) { moreFocus.reset() }
        val latest = collection.items.firstOrNull() as? Episode
        val latestProgress = latest?.let { episodeProgress[it.id] }
        val playLabel = if (latestProgress != null && !latestProgress.completed &&
            latestProgress.positionMs >= EPISODE_MIN_RESUME_MS
        ) {
            resources.getString(R.string.podcast_continue_latest)
        } else {
            resources.getString(R.string.podcast_play_latest)
        }
        // Tiles and the metadata line, then the optional show-notes preview, then the episodes.
        val itemsBase = 2 + (if (showNotes.isNotBlank()) 1 else 0)
        // Coming back from an episode's notes or from Now Playing lands on the episode that was
        // under the cursor, not on the show's Play tile above it.
        rememberReturnPosition(
            listState = listState,
            identity = collection.id,
            // The rows are keyed by episode id here, not by media key, so the position resolves
            // through the same names the rows register with the bar.
            rowKeys = remember(collection.items) { collection.items.map { it.id } },
            cursorKey = gutters.focusedKey,
            requestRow = rowActions.rows::request,
            entryFocus = { runCatching { playFocus.requestFocus() } },
            firstRowIndex = itemsBase
        )
        // The tiles lead the way to the episodes; the credit line and the notes preview between
        // them are not places — nothing focusable stands on them, so a step skips them the way the
        // eye does.
        // The tiles lead the list: a hold among the rows stops on the first one, and only a fresh
        // press climbs up onto the header, the way a hold stops on the last row at the other end.
        val cursor = rememberListCursor(padding, listState, listOf(gutters), topChrome = 1)
        cursor.declare(
            buildList {
                add(0)
                addAll(
                    itemsBase until itemsBase + collection.items.size +
                        (if (collection.hasMore) 1 else 0)
                )
            }
        )
        LoadMoreFocus(
            moreFocus,
            cursor,
            collection.items.size,
            loadingMore,
            firstItemListIndex = itemsBase
        )
        SidekitList(
            padding,
            modifier = Modifier.listCursorKeys(cursor),
            state = listState,
            focusScroll = false
        ) {
            // A value, not the running counter: an item composes after the builder has walked the
            // whole list, so a captured counter would put the header's requester on the last row.
            val tilesIndex = 0
            var rowIndex = tilesIndex
            item(key = "tiles") {
                SidekitItemRow(
                    Modifier.listFade(listState, tilesIndex)
                        .then(rememberListItemModifier(cursor, tilesIndex))
                ) {
                    ContextPlayTile(
                        collection.key,
                        playback.origin,
                        playback.transport,
                        onPlay,
                        onPlayPause,
                        Modifier.weight(1f).focusRequester(playFocus),
                        playLabel = playLabel,
                        pauseLabel = resources.getString(R.string.podcast_pause_episode)
                    )
                    ArtworkTile(
                        collection.artRes,
                        stringResource(R.string.a11y_artwork_of, collection.title),
                        Modifier.weight(1f),
                        collection.artUrl,
                        onClick = onArtwork
                    )
                    IconTile(
                        savedCollectionGlyph(savedCollection),
                        if (savedCollection) {
                            resources.getString(
                                R.string.a11y_saved
                            )
                        } else {
                            resources.getString(R.string.action_save)
                        },
                        onSave,
                        tone = if (savedCollection) TileTone.Active else TileTone.Neutral
                    )
                }
            }
            rowIndex += 1
            val metaIndex = rowIndex
            item(key = "meta") {
                // A show has no destination on its credit line: the publisher is a fact, not a
                // page, so the line is the same InfoLine every collection page uses, unlinked.
                InfoLine(
                    collectionInfo(collection),
                    Modifier.padding(start = 12.dp, end = 12.dp).listFade(listState, metaIndex)
                )
            }
            rowIndex += 1
            if (showNotes.isNotBlank()) {
                val notesIndex = rowIndex
                item(key = "showNotes") {
                    // Three lines, not two: the "Read full show notes" row that used to sit below
                    // the preview is the bar's button now, and its slot buys the third line, so
                    // the page shows more of the notes without growing any taller.
                    SidekitText(
                        showNotes,
                        Modifier
                            .padding(horizontal = 18.dp)
                            .padding(top = 4.dp, bottom = 16.dp)
                            .listFade(listState, notesIndex),
                        style = SidekitTheme.typography.caption,
                        color = colors.surfaceA6,
                        maxLines = 3
                    )
                }
                rowIndex += 1
            }
            // Keyed by episode id, not position: the list is newest-first, so a newly published
            // episode prepends and every index shifts. The notes are a second row inside the same
            // item: below the card, outside its gutter, with the list's own 3 dp between them.
            itemsIndexed(
                collection.items,
                key = { _, item -> item.id },
                contentType = { _, item -> if (item is Track) "track" else "episode" }
            ) { index, item ->
                if (item is Episode) {
                    val modifier = Modifier
                        .fillMaxWidth()
                        .listFade(listState, itemsBase + index)
                        .then(rememberListItemModifier(cursor, itemsBase + index))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        EpisodeRow(
                            item.id,
                            item,
                            episodeProgress[item.id],
                            episodeCounter(
                                maxOf(collection.totalItems, collection.items.size),
                                index
                            ),
                            gutters,
                            rowActions,
                            modifier,
                            audio = playback.audioFor(item),
                            onAddToQueue = onAddItemToQueue,
                            onNotes = { onEpisodeNotes(item) },
                            onClick = { onItem(index) }
                        )
                        AnimatedVisibility(
                            visible = gutters.isDetailOpen(
                                item.id
                            ) && item.description.isNotBlank(),
                            enter = expandVertically(
                                animationSpec = tween(durationMillis = EPISODE_NOTES_ANIM_MS)
                            ) + fadeIn(
                                animationSpec = tween(durationMillis = EPISODE_NOTES_ANIM_MS / 2)
                            ),
                            exit = shrinkVertically(
                                animationSpec = tween(durationMillis = EPISODE_NOTES_ANIM_MS)
                            ) + fadeOut(
                                animationSpec = tween(durationMillis = EPISODE_NOTES_ANIM_MS / 2)
                            )
                        ) {
                            EpisodeNotesRow(item)
                        }
                    }
                }
            }
            rowIndex += collection.items.size
            if (collection.items.isEmpty()) {
                val emptyIndex = rowIndex
                item(key = "emptyEpisodes") {
                    EmptyMessage(
                        resources.getString(R.string.podcast_no_episodes),
                        Modifier.listFade(listState, emptyIndex),
                        hint = resources.getString(R.string.podcast_no_episodes_hint)
                    )
                }
                rowIndex += 1
            }
            if (collection.hasMore) {
                val moreIndex = itemsBase + collection.items.size
                item(key = "more") {
                    ListItemRequester(cursor, moreIndex, moreFocus.moreFocus)
                    LoadMoreRow(
                        resources.getString(R.string.more_episodes),
                        loadingMore,
                        onLoadMore = {
                            moreFocus.onLoadMore(collection.items.size)
                            onLoadMore()
                        },
                        Modifier
                            .listFade(listState, moreIndex)
                            .listCursorItem(cursor, moreIndex),
                        focusState = moreFocus,
                        failed = moreFailed
                    )
                }
            } else {
                item(key = "egg") {
                    EndOfListEgg(collection.items.size)
                }
            }
        }
    }
}

/**
 * An episode card: `10 + max(80, 2 x 39 + 2 + 34) + 10 = 134` dp, the list's usual inset around an
 * 80 dp artwork, the full two-line episode title, its identity line and no notes. The 435 dp body
 * still fits three rows plus a sliver at a 137 dp pitch. The focused row's notes are a sibling item
 * below the card, so the card keeps the normal gutter slide without carrying them off-screen.
 */
@Composable
private fun EpisodeRow(
    key: Any,
    episode: Episode,
    progress: EpisodeProgress?,
    /** The row's position in the show, newest highest; always present, unlike the service's number. */
    counter: Int,
    focus: RowGutterState,
    bar: RowActionBarState,
    modifier: Modifier = Modifier,
    /** Non-null marks the episode playing now, whose line follows the audio instead of the resume point. */
    audio: RowAudio? = null,
    focusRequester: FocusRequester? = null,
    onAddToQueue: (MediaItem) -> Unit,
    onNotes: () -> Unit,
    onClick: () -> Unit
) {
    val colors = SidekitTheme.colors
    val notes = remember(episode.description) { plainPodcastText(episode.description) }
    val resume = progress?.takeIf { !it.completed }
    val selected = bar.selection?.key == key
    val rowFocus = remember { FocusRequester() }
    RegisterRowFocus(bar.rows, key, rowFocus)
    CloseRowActionsWhenDisposed(selected, bar)
    val resources = LocalContext.current.resources
    GutterRow(key, focus, modifier = modifier, content = {
        // Free-height card rather than SidekitTile: a podcast row needs the title, its identity
        // and a progress line, which cannot fit the fixed single-item height. The notes are a
        // sibling item below, so the normal gutter slide never carries them off-screen.
        Box(
            gutterRowModifier(
                key,
                selected,
                focus,
                rowFocus,
                focusRequester,
                Modifier.fillMaxWidth()
            )
                .clip(SidekitTheme.shapes.item)
                .background(if (episode.playable) colors.surfaceA3 else colors.surfaceA2)
                .playbackState(audio)
                .clickable(
                    onClickLabel = resources.getString(R.string.a11y_play_episode, episode.title),
                    role = Role.Button,
                    onClick = {
                        focus.touchDismissed(key)
                        onClick()
                    }
                )
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(ListItemContentInset),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    Cover(
                        episode.artRes,
                        Modifier.size(80.dp),
                        shape = artworkShapeFor(ListItemContentInset),
                        artUrl = episode.artUrl
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        SidekitText(
                            episode.title,
                            style = SidekitTheme.typography.bodySmall,
                            maxLines = 2
                        )
                        SidekitText(
                            episodeMetaLine(
                                episode,
                                resources,
                                progress,
                                compactProgress = true,
                                counter = counter
                            ),
                            style = SidekitTheme.typography.caption,
                            color = colors.surfaceA6,
                            maxLines = 1
                        )
                    }
                }
            }
            // Line along the card's own lower edge, its ends tucked under the corner: no spacing,
            // clipped by the radius so it disappears into the corners instead of reading as a
            // scrubbable control. The episode playing now draws where the audio has got to, which
            // is the same line at a live offset; the others draw where they were left off.
            if (audio != null) {
                RowPlaybackLine(audio, episode.durationMs, Modifier.align(Alignment.BottomCenter))
            } else if (resume != null) {
                EpisodeProgressBar(
                    resume.fraction(),
                    Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }) {
        GutterMeatball(
            key,
            episode.title,
            focus,
            bar,
            rowFocus,
            rowActions(
                // The list's Queue leads; Notes is the one Direct action the bar may carry
                // beside the tap, so it sits second.
                addToQueueRowAction(episode.title) { onAddToQueue(episode) },
                if (notes.isNotBlank()) episodeNotesRowAction(episode.title, onNotes) else null
            )
        )
    }
}

/**
 * The focused episode's notes as their own list row, sibling to the episode card. It lives outside
 * the card and its gutter, so the normal slide can reveal the action square without taking the
 * three-line section with it. It takes no focus: the gutter bar already owns the Notes action, and
 * a focusable row here would pull focus off the episode and close the section it belongs to.
 */
@Composable
private fun EpisodeNotesRow(episode: Episode, modifier: Modifier = Modifier) {
    val notes = remember(episode.description) { plainPodcastText(episode.description) }
    val colors = SidekitTheme.colors
    Box(
        modifier
            .fillMaxWidth()
            .clip(SidekitTheme.shapes.item)
            .background(if (episode.playable) colors.surfaceA3 else colors.surfaceA2)
    ) {
        SidekitText(
            notes,
            Modifier
                .fillMaxWidth()
                .padding(ListItemContentInset)
                // A couple of pixels more at each side than the row above, so the notes read as
                // their own inset block under the artwork instead of starting on its edge.
                .padding(horizontal = 2.dp),
            style = SidekitTheme.typography.caption,
            color = colors.surfaceA6,
            // Three lines always, so the opened section has the same shape for every episode
            // instead of resizing with the length of its notes.
            minLines = 3,
            maxLines = 3
        )
    }
}

/**
 * A thin local resume line under the episode notes; the seek bar owns the playing screen. Drawn by
 * the same [ProgressLine] as the playing row, at the same [RowProgressActiveHeight] so a played but
 * inactive episode reads at the weight of the active row: grey instead of the playing row's accent,
 * because this is a frozen offset and not the audio moving now. The card's corner arc swallows its
 * square ends, so the resume point reads as part of the card rather than as a cut-off bar.
 */
@Composable
private fun EpisodeProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    ProgressLine(
        fraction.coerceIn(0f, 1f),
        SidekitTheme.colors.surfaceA6,
        modifier,
        height = RowProgressActiveHeight
    )
}
