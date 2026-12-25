package io.github.manuelrtsch.sidetrack.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.ARTIST
import io.github.manuelrtsch.sidetrack.app.ARTIST_SONGS
import io.github.manuelrtsch.sidetrack.app.ARTWORK
import io.github.manuelrtsch.sidetrack.app.COLLECTION
import io.github.manuelrtsch.sidetrack.app.CREATE_PLAYLIST
import io.github.manuelrtsch.sidetrack.app.HISTORY
import io.github.manuelrtsch.sidetrack.app.HOME
import io.github.manuelrtsch.sidetrack.app.LIBRARY
import io.github.manuelrtsch.sidetrack.app.LINK_ACCOUNT
import io.github.manuelrtsch.sidetrack.app.MissingArtistScreen
import io.github.manuelrtsch.sidetrack.app.MissingCollectionScreen
import io.github.manuelrtsch.sidetrack.app.NOTES
import io.github.manuelrtsch.sidetrack.app.PLAYLIST_ADD
import io.github.manuelrtsch.sidetrack.app.PLAYLIST_EDIT
import io.github.manuelrtsch.sidetrack.app.QUEUE
import io.github.manuelrtsch.sidetrack.app.SAVE_TO
import io.github.manuelrtsch.sidetrack.app.SEARCH
import io.github.manuelrtsch.sidetrack.app.SEARCH_RESULTS
import io.github.manuelrtsch.sidetrack.app.SEARCH_SCOPES
import io.github.manuelrtsch.sidetrack.app.SETTINGS
import io.github.manuelrtsch.sidetrack.app.SIGN_IN
import io.github.manuelrtsch.sidetrack.app.SidetrackAddTarget
import io.github.manuelrtsch.sidetrack.app.SidetrackViewModel
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.addToArgs
import io.github.manuelrtsch.sidetrack.app.artistArgs
import io.github.manuelrtsch.sidetrack.app.artistRadioRoute
import io.github.manuelrtsch.sidetrack.app.artistRoute
import io.github.manuelrtsch.sidetrack.app.artistSongsRoute
import io.github.manuelrtsch.sidetrack.app.artworkArgs
import io.github.manuelrtsch.sidetrack.app.artworkRoute
import io.github.manuelrtsch.sidetrack.app.closeLibrary
import io.github.manuelrtsch.sidetrack.app.closePlaylistEditor
import io.github.manuelrtsch.sidetrack.app.collectionArgs
import io.github.manuelrtsch.sidetrack.app.collectionRoute
import io.github.manuelrtsch.sidetrack.app.createPlaylistArgs
import io.github.manuelrtsch.sidetrack.app.createPlaylistRoute
import io.github.manuelrtsch.sidetrack.app.navigateOnce
import io.github.manuelrtsch.sidetrack.app.notesArgs
import io.github.manuelrtsch.sidetrack.app.notesRoute
import io.github.manuelrtsch.sidetrack.app.openLibrary
import io.github.manuelrtsch.sidetrack.app.openNowPlaying
import io.github.manuelrtsch.sidetrack.app.openTrack
import io.github.manuelrtsch.sidetrack.app.playlistAddRoute
import io.github.manuelrtsch.sidetrack.app.playlistEditRoute
import io.github.manuelrtsch.sidetrack.app.popScreen
import io.github.manuelrtsch.sidetrack.app.rememberReopened
import io.github.manuelrtsch.sidetrack.app.saveToAction
import io.github.manuelrtsch.sidetrack.app.sidetrackArtistRoute
import io.github.manuelrtsch.sidetrack.app.sidetrackViewModel
import io.github.manuelrtsch.sidetrack.app.toCollectionType
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.LibraryUiState
import io.github.manuelrtsch.sidetrack.core.MediaRowActions
import io.github.manuelrtsch.sidetrack.core.ReadingScreen
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rowActions
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.mediaIdOrNull
import io.github.manuelrtsch.sidetrack.playback.playbackState
import io.github.manuelrtsch.sidetrack.playlist.CreatePlaylistScreen
import io.github.manuelrtsch.sidetrack.playlist.EditPlaylistScreen
import io.github.manuelrtsch.sidetrack.playlist.PlaylistAddResult
import io.github.manuelrtsch.sidetrack.playlist.PlaylistAddSongsScreen
import io.github.manuelrtsch.sidetrack.playlist.SaveToScreen
import io.github.manuelrtsch.sidetrack.playlistActions
import io.github.manuelrtsch.sidetrack.podcast.ShowScreen
import io.github.manuelrtsch.sidetrack.podcast.plainPodcastText
import io.github.manuelrtsch.sidetrack.search.SearchResultsScreen
import io.github.manuelrtsch.sidetrack.search.SearchScopesScreen
import io.github.manuelrtsch.sidetrack.search.SearchScreen
import io.github.manuelrtsch.sidetrack.settings.SidetrackNotes
import kotlinx.coroutines.launch

internal fun NavGraphBuilder.libraryGraph(
    nav: NavHostController,
    holdHomeForStartup: () -> Boolean = {
        false
    },
    onHomeArrived: () -> Unit = {},
    onKeypadBackOverride: ((() -> Boolean)?) -> Unit = {}
) {
    composable(HOME) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val account by vm.accountState.collectAsStateWithLifecycle()
        LaunchedEffect(account.signedIn) {
            if (!account.signedIn) nav.navigate(SIGN_IN) { launchSingleTop = true }
        }
        HomeArrival(holdHomeForStartup(), onHomeArrived) {
            SidetrackHomeScreen(
                playback,
                chrome,
                vm.sleepTimer,
                onNowPlaying = { nav.openNowPlaying(vm) },
                onLibrary = { nav.openLibrary() },
                onSearch = { nav.navigateOnce(SEARCH) },
                onSettings = { nav.navigateOnce(SETTINGS) },
                onPlay = { item -> nav.openTrack(vm, item) { vm.playNow(item) } },
                onOpenQueue = { nav.navigateOnce(QUEUE) },
                onAddToQueue = vm::addToQueue,
                // Home's rows trade the History screen's Forget verb for the Membership one: the
                // same Save-to entry the library's track rows offer, hidden where the account
                // cannot write playlists.
                onSaveTo = nav.saveToAction(vm.capabilities.supportsPlaylistEdit),
                onHistory = { nav.navigateOnce(HISTORY) },
                onDismissNotice = vm::dismissNotice,
                onUndoQueueReplace = vm::undoQueueReplace,
                onDismissNowPlaying = vm::dismissNowPlayingNotice
            )
        }
    }
    composable(HISTORY) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        HistoryScreen(
            playback,
            chrome,
            onBack = { nav.popScreen(entry) },
            onPlay = { item -> nav.openTrack(vm, item) { vm.playNow(item) } },
            onAddToQueue = vm::addToQueue,
            onRemove = vm::removeHistory,
            onNowPlaying = { nav.openNowPlaying(vm) },
            onDismissNotice = vm::dismissNotice,
            onDismissNowPlaying = vm::dismissNowPlayingNotice,
            onClearHistory = vm::clearHistory,
            onUndoClearHistory = vm::undoClearHistory,
            onUndoQueueReplace = vm::undoQueueReplace
        )
    }
    composable(LIBRARY) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val library by vm.libraryState.collectAsStateWithLifecycle()
        val saved by vm.savedState.collectAsStateWithLifecycle()
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val account by vm.accountState.collectAsStateWithLifecycle()
        // Entering the Library paints from the cached category and only refetches when that
        // category is missing, failed, or older than the cache window. Coming back from a playlist
        // is therefore a repaint, not a round trip — and keeps the pages the user had loaded.
        val reopened = rememberReopened()
        LaunchedEffect(account.linked, reopened) {
            if (account.linked) {
                vm.openLibrary(reopened)
                vm.warmLibrarySections()
            }
        }
        // Route-anchored: Home is the only screen below Library, so a second tap on the shared
        // Back/Home button (or a held key) cannot pop Home off the stack and leave a blank screen.
        val backHome: () -> Unit = { nav.closeLibrary() }
        if (account.signedIn && account.linkable && !account.linked) {
            LibraryAccountScreen(
                chrome,
                onBack = backHome,
                onConnectAccount = {
                    nav.navigate(LINK_ACCOUNT) { launchSingleTop = true }
                },
                onNowPlaying = { nav.openNowPlaying(vm) },
                onDismissNotice = vm::dismissNotice,
                onDismissNowPlaying = vm::dismissNowPlayingNotice,
                onUndoQueueReplace = vm::undoQueueReplace
            )
        } else {
            LibraryScreen(
                library,
                saved,
                playback,
                chrome,
                onBack = backHome,
                onSearch = { nav.navigateOnce(SEARCH) },
                onFilter = vm::setFilter,
                onAddToQueue = vm::addToQueue,
                onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
                onLoadMore = vm::loadMoreLibrary,
                onNowPlaying = { nav.openNowPlaying(vm) },
                onRetry = vm::retryLibrary,
                onCreatePlaylist = { nav.navigateOnce(createPlaylistRoute()) },
                canCreatePlaylist = vm.capabilities.supportsPlaylistCreate,
                supportedFilters = vm.supportedFilters,
                rowActions = mediaRowActions(vm, nav),
                onDismissNotice = vm::dismissNotice,
                onUndoQueueReplace = vm::undoQueueReplace,
                onDismissNowPlaying = vm::dismissNowPlayingNotice,
                onSaveTo = nav.saveToAction(vm.capabilities.supportsPlaylistEdit),
                onSaveOrder = vm::saveLibraryOrder,
                onResetOrder = vm::resetLibraryOrder,
                onKeypadBackOverride = onKeypadBackOverride
            )
        }
    }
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
            onBack = { nav.popScreen(entry) },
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
            onBack = { nav.popScreen(entry) },
            onLoadMore = vm::loadMorePlaylistChoices,
            onRetry = vm::retryPlaylistChoices,
            onLike = { track?.let(vm::toggleSaved) },
            // The picker's New playlist row hands the form the key this page already registered
            // for its track, so the new playlist is created with the track already in it.
            canCreatePlaylist = vm.capabilities.supportsPlaylistCreate,
            onCreatePlaylist = {
                val key = entry.arguments?.getString("key")
                if (key != null) nav.navigateOnce(createPlaylistRoute(key))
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
                onBack = { nav.popScreen(entry) },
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
                onBack = { nav.popScreen(entry) },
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
                    nav.navigateOnce(
                        artworkRoute(collection.artRes, collection.artUrl, collection.title)
                    )
                },
                onLoadMore = { vm.loadMoreCollection(mediaKey) },
                loadingMore = mediaKey.encode() in library.collectionMorePending,
                moreFailed = mediaKey.encode() in library.collectionMoreErrors,
                onShowNotes = {
                    nav.navigateOnce(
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
                    nav.navigateOnce(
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
                onBack = { nav.popScreen(entry) },
                onPlay = { vm.playCollection(collection, 0) },
                onPlayShuffled = { vm.playCollectionShuffled(collection) },
                onPlayPause = vm::togglePlayPause,
                onItem = { index ->
                    // A row asks for that track, not for the page's queue: the page Play tile is
                    // the anchor that starts the collection (and offers the old queue back). A
                    // playlist is also named so its library row can mark the track as playing;
                    // album and show rows already mark by the ids their items carry.
                    collection.items.getOrNull(index)?.let { item ->
                        val origin = collection.key.takeIf {
                            collection.type ==
                                CollectionType.Playlist
                        }
                        nav.openTrack(vm, item) { vm.playNow(item, origin) }
                    }
                },
                onSave = { vm.toggleSaved(collection) },
                onArtist = {
                    collection.artistId.mediaIdOrNull()?.let {
                        nav.navigateOnce(artistRoute(collection.key.with(MediaType.Artist, it)))
                    }
                        ?: vm.notice(UiText.of(R.string.notice_no_artist_page))
                },
                onAddToQueue = { vm.queueCollection(collection) },
                onAddItemToQueue = vm::addToQueue,
                onEpisodeNotes = { episode ->
                    nav.navigateOnce(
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
                    nav.navigateOnce(
                        artworkRoute(collection.artRes, collection.artUrl, collection.title)
                    )
                },
                onLoadMore = { vm.loadMoreCollection(mediaKey) },
                loadingMore = mediaKey.encode() in library.collectionMorePending,
                moreFailed = mediaKey.encode() in library.collectionMoreErrors,
                onDismissNotice = vm::dismissNotice,
                onUndoQueueReplace = vm::undoQueueReplace,
                onDismissNowPlaying = vm::dismissNowPlayingNotice,
                showSave = collection.saveable && vm.capabilities.supportsSave,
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
                    { nav.navigateOnce(playlistEditRoute(collection.key)) }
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
                onBack = { nav.popScreen(entry) },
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
                    { nav.navigateOnce(playlistAddRoute(collection.key)) }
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
                onDeleted = {
                    if (nav.currentBackStackEntry?.id == entry.id) {
                        nav.closePlaylistEditor(collection.key)
                    }
                },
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
                onBack = { nav.popScreen(entry) },
                onAdd = { vm.addToPlaylist(collection, it) },
                onDismissNotice = vm::dismissNotice,
                onUndoQueueReplace = vm::undoQueueReplace,
                onDismissNowPlaying = vm::dismissNowPlayingNotice
            )
        }
    }
    composable(ARTIST, arguments = artistArgs) { entry ->
        val route = entry.sidetrackArtistRoute(nav)
        val artist = route.artist
        if (artist == null) {
            MissingArtistScreen(route, onBack = { nav.popScreen(entry) })
        } else {
            val vm = route.vm
            val library = route.library
            val albums = vm.albumsBy(artist)
            val tracks = vm.topTracks(artist)
            ArtistScreen(
                artist,
                albums,
                tracks,
                route.saved,
                route.playback,
                route.chrome,
                onBack = { nav.popScreen(entry) },
                onPlay = { vm.playArtist(artist) },
                onPlayPause = vm::togglePlayPause,
                onTrack = { track -> nav.openTrack(vm, track) { vm.playNow(track) } },
                onAddToQueue = vm::addToQueue,
                onAlbum = { nav.navigateOnce(collectionRoute(it.key)) },
                onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
                onFollow = { vm.toggleFollow(artist) },
                onRadio = { nav.navigateOnce(artistRadioRoute(artist.key)) },
                canFollow = vm.capabilities.supportsFollowArtist,
                canRadio = vm.capabilities.supportsRadio,
                onNowPlaying = { nav.openNowPlaying(vm) },
                onArtwork = {
                    nav.navigateOnce(artworkRoute(artist.artRes, artist.artUrl, artist.name))
                },
                onLoadMoreAlbums = { vm.loadMoreArtistAlbums(artist) },
                onLoadMoreTracks = { vm.loadMoreArtistTracks(artist) },
                onAllSongs = if (vm.capabilities.supportsArtistSongs) {
                    { nav.navigateOnce(artistSongsRoute(artist.key)) }
                } else {
                    null
                },
                albumHasMore = library.artistAlbumHasMore[artist.id] == true,
                trackHasMore = library.artistTrackHasMore[artist.id] == true,
                loadingMore = artist.id in library.artistMorePending,
                moreFailed = artist.id in library.artistMoreErrors,
                onDismissNotice = vm::dismissNotice,
                onUndoQueueReplace = vm::undoQueueReplace,
                onDismissNowPlaying = vm::dismissNowPlayingNotice,
                onSaveTo = nav.saveToAction(vm.capabilities.supportsPlaylistEdit)
            )
        }
    }
    // The artist's whole catalogue. A service whose top list is already everything never sends
    // anyone here, so the empty state is only reachable after a failed or empty catalogue load.
    composable(ARTIST_SONGS, arguments = artistArgs) { entry ->
        val route = entry.sidetrackArtistRoute(nav)
        val artist = route.artist
        if (artist == null) {
            MissingArtistScreen(
                route,
                title = LocalContext.current.resources.getString(R.string.artist_all_songs),
                onBack = { nav.popScreen(entry) }
            )
        } else {
            val vm = route.vm
            val library = route.library
            val songs = vm.artistSongs(artist)
            val reopened = rememberReopened()
            LaunchedEffect(artist.id) { vm.openArtistSongs(artist, reopened) }
            if (songs.isEmpty()) {
                MissingCollectionScreen(
                    onBack = { nav.popScreen(entry) },
                    title = LocalContext.current.resources.getString(R.string.artist_all_songs),
                    loading = artist.id in library.pendingArtistSongs,
                    loadingTitle = LocalContext.current.resources.getString(R.string.loading_songs),
                    error = library.artistSongsErrors[artist.id],
                    errorTitle = LocalContext.current.resources.getString(
                        R.string.artist_songs_load_failed
                    ),
                    missingTitle = LocalContext.current.resources.getString(
                        R.string.library_no_songs_for_artist
                    ),
                    onRetry = { vm.retryArtistSongs(artist) }
                )
            } else {
                ArtistSongsScreen(
                    artist,
                    songs,
                    route.saved,
                    route.playback,
                    route.chrome,
                    hasMore = library.artistSongHasMore[artist.id] == true,
                    loadingMore = artist.id in library.artistSongsMorePending,
                    moreFailed = artist.id in library.artistSongsMoreErrors,
                    onBack = { nav.popScreen(entry) },
                    onPlay = { vm.playArtistSongs(artist) },
                    onPlayPause = vm::togglePlayPause,
                    onTrack = { track -> nav.openTrack(vm, track) { vm.playNow(track) } },
                    onAddToQueue = vm::addToQueue,
                    onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
                    onLoadMore = { vm.loadMoreArtistSongs(artist) },
                    onNowPlaying = { nav.openNowPlaying(vm) },
                    onArtwork = {
                        nav.navigateOnce(artworkRoute(artist.artRes, artist.artUrl, artist.name))
                    },
                    onRadio = { nav.navigateOnce(artistRadioRoute(artist.key)) },
                    canRadio = vm.capabilities.supportsRadio,
                    onDismissNotice = vm::dismissNotice,
                    onUndoQueueReplace = vm::undoQueueReplace,
                    onDismissNowPlaying = vm::dismissNowPlayingNotice,
                    onSaveTo = nav.saveToAction(vm.capabilities.supportsPlaylistEdit)
                )
            }
        }
    }
    composable(SEARCH) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val search by vm.searchState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val focusDismissed by vm.searchFocusDismissed.collectAsStateWithLifecycle()
        SearchScreen(
            search,
            chrome,
            supportedScopes = vm.supportedScopes,
            onBack = { nav.popScreen(entry) },
            focusDismissed = focusDismissed,
            onDismissFocus = vm::dismissSearchFocus,
            onRestoreFocus = vm::restoreSearchFocus,
            onDraftQuery = vm::setSearchDraft,
            onSearch = { query ->
                vm.submitSearch(query)
                nav.navigate(SEARCH_RESULTS) { launchSingleTop = true }
            },
            onClear = vm::clearQuery,
            onRemoveHistory = vm::removeSearchHistory,
            onClearHistory = vm::clearSearchHistory,
            onRestoreHistory = vm::restoreSearchHistory,
            onScopes = { nav.navigateOnce(SEARCH_SCOPES) },
            onNowPlaying = { nav.openNowPlaying(vm) },
            onDismissNotice = vm::dismissNotice,
            onUndoQueueReplace = vm::undoQueueReplace,
            onDismissNowPlaying = vm::dismissNowPlayingNotice
        )
    }
    composable(SEARCH_RESULTS) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val search by vm.searchState.collectAsStateWithLifecycle()
        val saved by vm.savedState.collectAsStateWithLifecycle()
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        // Entering the results puts every category back on its first page: a result set left paged
        // deeper is not the list it was entered on. A return from a track's page is not an entry
        // and keeps the rows, which is where the reading position points.
        val reopened = rememberReopened()
        LaunchedEffect(Unit) { vm.openSearchResults(reopened) }
        SearchResultsScreen(
            search,
            saved,
            chrome,
            supportedScopes = vm.supportedScopes,
            onBack = { nav.popScreen(entry) },
            onAddToQueue = vm::addToQueue,
            onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
            onLoadMore = vm::loadMoreSearch,
            onRetry = vm::retrySearch,
            // The field holds the term and takes the keyboard again on return, so this is "edit the
            // query" rather than a second Back: the search page autofocuses a non-empty term.
            onEditSearch = { nav.popScreen(entry) },
            onNowPlaying = { nav.openNowPlaying(vm) },
            onDismissNotice = vm::dismissNotice,
            onUndoQueueReplace = vm::undoQueueReplace,
            onDismissNowPlaying = vm::dismissNowPlayingNotice,
            onSaveTo = nav.saveToAction(vm.capabilities.supportsPlaylistEdit),
            playback = playback,
            rowActions = mediaRowActions(vm, nav)
        )
    }
    composable(SEARCH_SCOPES) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val search by vm.searchState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        SearchScopesScreen(
            search,
            chrome,
            supportedScopes = vm.supportedScopes,
            onBack = { nav.popScreen(entry) },
            onToggleScope = vm::toggleScope,
            onNowPlaying = { nav.openNowPlaying(vm) },
            onDismissNotice = vm::dismissNotice,
            onUndoQueueReplace = vm::undoQueueReplace,
            onDismissNowPlaying = vm::dismissNowPlayingNotice
        )
    }
    composable(ARTWORK, arguments = artworkArgs) { entry ->
        val args = entry.arguments
        SidetrackArtworkScreen(
            artRes = args?.getInt("artRes") ?: 0,
            artUrl = args?.getString("url")?.takeIf { it.isNotBlank() },
            label = args?.getString("label").orEmpty().ifBlank {
                LocalContext.current.resources.getString(R.string.artwork_title)
            },
            onBack = { nav.popScreen(entry) },
            aspectRatio = args?.getFloat("ratio") ?: 1f
        )
    }
    composable(NOTES, arguments = notesArgs) { entry ->
        // The body travels through the registry instead of the route: the back stack is part
        // of the saved instance state, and show notes are unbounded text.
        val note = SidetrackNotes.get(entry.arguments?.getString("key"))
        ReadingScreen(
            title = note?.title.orEmpty(),
            body = note?.body.orEmpty(),
            label = note?.label.orEmpty().ifBlank {
                LocalContext.current.resources.getString(R.string.action_notes)
            },
            missingHint = LocalContext.current.resources.getString(R.string.notes_missing),
            onBack = { nav.popScreen(entry) }
        )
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
            onBack = { nav.popScreen(entry) },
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

/**
 * The verbs a media row offers, built once for both lists that draw rows.
 *
 * The Library and a result set are the same destinations with the same capabilities, and a row's
 * menu is the same menu in both: typing the wiring twice is how one of the two drifts. What
 * differs between the screens stays on the screen (its categories, its paging, its own actions).
 */
private fun mediaRowActions(vm: SidetrackViewModel, nav: NavHostController): MediaRowActions =
    MediaRowActions(
        onSaveCollection = { vm.toggleSaved(it) },
        canSaveCollection = vm.capabilities.supportsSave,
        canFollow = vm.capabilities.supportsFollowArtist,
        onFollow = { vm.toggleFollow(it) },
        canRadio = vm.capabilities.supportsRadio,
        onRadio = { nav.navigateOnce(artistRadioRoute(it.key)) },
        onQueueAlbum = { vm.queueAlbum(it) },
        onQueuePlaylist = { vm.queuePlaylist(it) },
        onAddLatestShowToQueue = { vm.queueLatestEpisode(it) },
        onTrack = { track -> nav.openTrack(vm, track) { vm.playNow(track) } },
        onPlaylist = { nav.navigateOnce(collectionRoute(it.key)) },
        onAlbum = { nav.navigateOnce(collectionRoute(it.key)) },
        onArtist = { nav.navigateOnce(artistRoute(it.key)) },
        onShow = { nav.navigateOnce(collectionRoute(it.key)) },
        onPrefetch = vm::prefetch
    )
