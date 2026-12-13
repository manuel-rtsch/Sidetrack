package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import kotlinx.coroutines.launch

/**
 * The collection destinations: the new-playlist form, the Save-to picker, a collection's own
 * page, a playlist's editor and its add-songs page. They are one area of the library — they all
 * open on, create, or write a collection — so they share the graph seam with the rest.
 */
internal fun NavGraphBuilder.collectionGraph(nav: NavHostController) {
    composable(CREATE_PLAYLIST, arguments = createPlaylistArgs) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val writes by vm.writesState.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        // The Save-to picker opens the form with the track it was adding already in it; without a
        // seed (the Library's own New playlist) the form offers the recent tracks as before.
        val seed = SidetrackAddTarget.get(entry.arguments?.getString("seed"))
        CreatePlaylistScreen(
            chrome,
            recentTracks = playback.recent.filterIsInstance<Track>(),
            seedTracks = listOfNotNull(seed),
            creating = writes.isRunning(TaskKey.Action.Kind.CreatePlaylist),
            onBack = { nav.popBackStack() },
            onSubmit = { name, seedKeys ->
                scope.launch {
                    val playlist = vm.createPlaylist(name, seedKeys)
                    if (playlist != null) {
                        nav.navigate(collectionRoute(playlist.key)) {
                            launchSingleTop = true
                            // A form opened from the picker is on the way to the new playlist, not
                            // beside it: the picker leaves the stack with it, so Back returns to
                            // the list the track came from rather than a page it is no longer on.
                            if (seed != null) {
                                popUpTo(SAVE_TO) { inclusive = true }
                            } else {
                                popUpTo(CREATE_PLAYLIST) { inclusive = true }
                            }
                        }
                    }
                }
            },
            onDismissNotice = vm::dismissNotice,
            onUndoQueueReplace = vm::undoQueueReplace,
            onDismissNowPlaying = vm::dismissNowPlayingNotice
        )
    }
    composable(SAVE_TO, arguments = addToArgs) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val playlists by vm.playlistState.collectAsStateWithLifecycle()
        val saved by vm.savedState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val writes by vm.writesState.collectAsStateWithLifecycle()
        val membership by vm.playlistMembershipState.collectAsStateWithLifecycle()
        val track = SidetrackAddTarget.get(entry.arguments?.getString("key"))
        LaunchedEffect(Unit) { vm.openPlaylistChoices() }
        LaunchedEffect(track) { track?.let { vm.ensureTrackSaved(it) } }
        // The cache pre-mark is free and best-effort: rerun it whenever the track or the loaded
        // choices change, so a page that lands after the track still gets its mark.
        LaunchedEffect(track, playlists.choices.size) { track?.let(vm::prefetchPlaylistMembership) }
        SaveToScreen(
            track,
            playlists,
            saved = track?.key?.encode() in saved.savedTrackIds,
            chrome,
            adding = writes.targets(TaskKey.Action.Kind.AddToPlaylist),
            removing = writes.targets(TaskKey.Action.Kind.RemoveFromPlaylist),
            contained = track?.let { membership[it.key.encode()] }.orEmpty(),
            onBack = { nav.popBackStack() },
            onLoadMore = vm::loadMorePlaylistChoices,
            onRetry = vm::retryPlaylistChoices,
            onLike = { track?.let(vm::toggleSaved) },
            // The picker's New playlist row hands the form the key this page already registered
            // for its track, so the new playlist is created with the track already in it.
            canCreatePlaylist = vm.capabilities.supportsPlaylistCreate,
            onCreatePlaylist = {
                val key = entry.arguments?.getString("key")
                if (key != null) nav.navigate(createPlaylistRoute(key))
            },
            onAdd = { playlist ->
                track?.let { vm.addToPlaylist(playlist, it) }
                    ?: PlaylistAddResult.Failed
            },
            onRemove = { playlist, index ->
                track?.let { vm.undoAddToPlaylist(playlist, it, index) }
                    ?: false
            },
            onDismissNotice = vm::dismissNotice,
            onUndoQueueReplace = vm::undoQueueReplace,
            onDismissNowPlaying = vm::dismissNowPlayingNotice
        )
    }
    composable(COLLECTION, arguments = collectionArgs) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val library by vm.libraryState.collectAsStateWithLifecycle()
        val saved by vm.savedState.collectAsStateWithLifecycle()
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val episodeProgress by vm.episodeProgress.collectAsStateWithLifecycle()
        val mediaKey = MediaKey.decode(entry.arguments?.getString("key").orEmpty())
        val type = mediaKey?.type?.toCollectionType()
        val id = mediaKey?.id.orEmpty()
        val reopened = rememberReopened()
        LaunchedEffect(mediaKey) { mediaKey?.let { vm.openCollection(it, reopened) } }
        val resources = LocalContext.current.resources
        val collection = mediaKey?.let { vm.collection(it) }
        if (collection == null) {
            val key = mediaKey?.encode()
            MissingCollectionScreen(
                onBack = { nav.popBackStack() },
                loading = key != null && key in library.pendingCollections,
                loadingTitle = when (type) {
                    CollectionType.Album -> resources.getString(R.string.loading_album)
                    CollectionType.Playlist -> resources.getString(R.string.loading_playlist)
                    CollectionType.Show -> resources.getString(R.string.loading_show)
                    null -> resources.getString(R.string.status_loading)
                },
                error = key?.let(library.collectionErrors::get),
                errorTitle = when (type) {
                    CollectionType.Album -> resources.getString(
                        R.string.collection_load_failed,
                        resources.getString(R.string.noun_album)
                    )

                    CollectionType.Playlist -> resources.getString(
                        R.string.collection_load_failed,
                        resources.getString(R.string.noun_playlist)
                    )

                    CollectionType.Show -> resources.getString(
                        R.string.collection_load_failed,
                        resources.getString(R.string.noun_show)
                    )

                    null -> resources.getString(R.string.status_load_failed)
                },
                missingTitle = resources.getString(
                    R.string.status_not_available,
                    resources.getString(R.string.noun_collection)
                ),
                onRetry = { mediaKey?.let { vm.retryCollection(it) } }
            )
        } else if (collection.type == CollectionType.Show) {
            ShowScreen(
                collection,
                saved,
                playback,
                chrome,
                episodeProgress,
                onBack = { nav.popBackStack() },
                onPlay = {
                    (collection.items.firstOrNull() as? Episode)?.let {
                        vm.playEpisode(it, collection.key)
                    }
                },
                onPlayPause = vm::togglePlayPause,
                onItem = { index ->
                    // An episode row is a row like any other: it plays that one now and keeps the
                    // queue. The show's Play tile is what starts the show's episode.
                    val episode = collection.items.getOrNull(index) as? Episode
                    if (episode != null) nav.openTrack(vm, episode) { vm.playNow(episode) }
                },
                onSave = { vm.toggleSaved(collection) },
                onAddLatestToQueue = { collection.items.firstOrNull()?.let(vm::addToQueue) },
                onAddItemToQueue = vm::addToQueue,
                onNowPlaying = { nav.openNowPlaying(vm) },
                onArtwork = {
                    nav.navigate(
                        artworkRoute(collection.artRes, collection.artUrl, collection.title)
                    )
                },
                onLoadMore = { vm.loadMoreCollection(mediaKey) },
                loadingMore = mediaKey.encode() in library.collectionMorePending,
                moreFailed = mediaKey.encode() in library.collectionMoreErrors,
                onShowNotes = {
                    nav.navigate(
                        notesRoute(
                            SidetrackNotes.remember(
                                collection.title,
                                plainPodcastText(collection.description),
                                resources.getString(R.string.notes_show)
                            )
                        )
                    )
                },
                onEpisodeNotes = { episode ->
                    nav.navigate(
                        notesRoute(
                            SidetrackNotes.remember(
                                episode.title,
                                plainPodcastText(episode.description),
                                resources.getString(R.string.option_episode_notes)
                            )
                        )
                    )
                },
                onDismissNotice = vm::dismissNotice,
                onUndoQueueReplace = vm::undoQueueReplace,
                onDismissNowPlaying = vm::dismissNowPlayingNotice
            )
        } else {
            CollectionScreen(
                collection,
                saved,
                playback,
                chrome,
                onBack = { nav.popBackStack() },
                onPlay = { vm.playCollection(collection, 0) },
                onPlayShuffled = { vm.playCollectionShuffled(collection) },
                onPlayPause = vm::togglePlayPause,
                onItem = { index ->
                    // A row asks for that track, not for the page's queue: the page Play tile is
                    // the anchor that starts the collection (and offers the old queue back).
                    collection.items.getOrNull(index)?.let { item ->
                        nav.openTrack(vm, item) { vm.playNow(item) }
                    }
                },
                onSave = { vm.toggleSaved(collection) },
                onArtist = {
                    collection.artistId.mediaIdOrNull()?.let {
                        nav.navigate(artistRoute(collection.key.with(MediaType.Artist, it)))
                    }
                        ?: vm.notice(UiText.of(R.string.notice_no_artist_page))
                },
                onAddToQueue = { vm.queueCollection(collection) },
                onAddItemToQueue = vm::addToQueue,
                onEpisodeNotes = { episode ->
                    nav.navigate(
                        notesRoute(
                            SidetrackNotes.remember(
                                episode.title,
                                plainPodcastText(episode.description),
                                resources.getString(R.string.option_episode_notes)
                            )
                        )
                    )
                },
                onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
                onNowPlaying = { nav.openNowPlaying(vm) },
                onArtwork = {
                    nav.navigate(
                        artworkRoute(collection.artRes, collection.artUrl, collection.title)
                    )
                },
                onLoadMore = { vm.loadMoreCollection(mediaKey) },
                loadingMore = mediaKey.encode() in library.collectionMorePending,
                moreFailed = mediaKey.encode() in library.collectionMoreErrors,
                onDismissNotice = vm::dismissNotice,
                onUndoQueueReplace = vm::undoQueueReplace,
                onDismissNowPlaying = vm::dismissNowPlayingNotice,
                // Every row offers Save to now that the playlist's own removal lives on the edit
                // page: the membership slot no longer competes with the list's verb.
                onSaveTo = nav.saveToAction(vm.capabilities.supportsPlaylistEdit),
                // The edit page owns the name, the rows and the deletion, so the page only offers
                // the way in, and only when there is something it could change.
                onEdit = if (vm.playlistActions(collection).let {
                        it.canRename || it.canDelete ||
                            it.canRemoveItems
                    }
                ) {
                    { nav.navigate(playlistEditRoute(collection.key)) }
                } else {
                    null
                }
            )
        }
    }
    composable(PLAYLIST_EDIT, arguments = collectionArgs) { entry ->
        PlaylistRoute(entry, nav) { vm, library, collection ->
            val chrome by vm.chromeState.collectAsStateWithLifecycle()
            val writes by vm.writesState.collectAsStateWithLifecycle()
            val actions = vm.playlistActions(collection)
            EditPlaylistScreen(
                collection,
                chrome,
                onBack = { nav.popBackStack() },
                onSave = if (actions.canRename || actions.canRemoveItems || actions.canAddItems) {
                    { edits -> vm.savePlaylistEdits(collection, edits) }
                } else {
                    null
                },
                saving = writes.isRunning(
                    TaskKey.Action.Kind.SavePlaylist,
                    collection.key.encode()
                ),
                canRename = actions.canRename,
                canRemoveItems = actions.canRemoveItems,
                canAddItems = actions.canAddItems,
                onAddSongs = if (actions.canAddItems) {
                    { nav.navigate(playlistAddRoute(collection.key)) }
                } else {
                    null
                },
                onDelete = if (actions.canDelete) {
                    { vm.deletePlaylist(collection) }
                } else {
                    null
                },
                onDeleteInBackground = if (actions.canDelete) {
                    { vm.deletePlaylistInBackground(collection) }
                } else {
                    null
                },
                // A deleted playlist has no page left behind it: the editor closes the playlist's
                // own page too, so the Library is what the user lands on.
                onDeleted = { nav.closePlaylistEditor(collection.key) },
                onLoadMore = { vm.loadMoreCollection(collection.key) },
                loadingMore = collection.key.encode() in library.collectionMorePending,
                moreFailed = collection.key.encode() in library.collectionMoreErrors,
                onDismissNotice = vm::dismissNotice,
                onUndoQueueReplace = vm::undoQueueReplace,
                onDismissNowPlaying = vm::dismissNowPlayingNotice
            )
        }
    }
    composable(PLAYLIST_ADD, arguments = collectionArgs) { entry ->
        PlaylistRoute(entry, nav) { vm, _, collection ->
            val playback by vm.playbackState.collectAsStateWithLifecycle()
            val chrome by vm.chromeState.collectAsStateWithLifecycle()
            PlaylistAddSongsScreen(
                collection,
                recentTracks = playback.recent.filterIsInstance<Track>(),
                chrome,
                onBack = { nav.popBackStack() },
                onAdd = { vm.addToPlaylist(collection, it) },
                onDismissNotice = vm::dismissNotice,
                onUndoQueueReplace = vm::undoQueueReplace,
                onDismissNowPlaying = vm::dismissNowPlayingNotice
            )
        }
    }
}

/**
 * A playlist route: the ViewModel and library it shares, the playlist the key names, and the
 * missing-collection page when there is none. The edit and add pages open the same playlist and
 * differ only in what they draw once it is loaded, so the lookup and the failure page live here
 * rather than twice.
 */
@Composable
private fun PlaylistRoute(
    entry: NavBackStackEntry,
    nav: NavHostController,
    content: @Composable (SidetrackViewModel, LibraryUiState, Collection) -> Unit
) {
    val vm = entry.sidetrackViewModel(nav)
    val library by vm.libraryState.collectAsStateWithLifecycle()
    val mediaKey = MediaKey.decode(entry.arguments?.getString("key").orEmpty())
    val reopened = rememberReopened()
    LaunchedEffect(mediaKey) { mediaKey?.let { vm.openCollection(it, reopened) } }
    val resources = LocalContext.current.resources
    val collection = mediaKey?.takeIf { it.type == MediaType.Playlist }?.let { vm.collection(it) }
    if (collection == null) {
        val key = mediaKey?.encode()
        MissingCollectionScreen(
            onBack = { nav.popBackStack() },
            loading = key != null && key in library.pendingCollections,
            loadingTitle = resources.getString(R.string.loading_playlist),
            error = key?.let(library.collectionErrors::get),
            errorTitle = resources.getString(
                R.string.collection_load_failed,
                resources.getString(R.string.noun_playlist)
            ),
            missingTitle = resources.getString(
                R.string.status_not_available,
                resources.getString(R.string.noun_playlist)
            ),
            onRetry = { mediaKey?.let { vm.retryCollection(it) } }
        )
    } else {
        content(vm, library, collection)
    }
}
