package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable

internal fun NavGraphBuilder.libraryGraph(
    nav: NavHostController,
    holdHomeForStartup: () -> Boolean = { false },
    onHomeArrived: () -> Unit = {}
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
                onLibrary = { nav.navigate(LIBRARY) },
                onSearch = { nav.navigate(SEARCH) },
                onSettings = { nav.navigate(SETTINGS) },
                onPlay = { item -> nav.openTrack(vm, item) { vm.playNow(item) } },
                onOpenQueue = { nav.navigate(QUEUE) },
                onAddToQueue = vm::addToQueue,
                onRemoveHistory = vm::removeHistory,
                onHistory = { nav.navigate(HISTORY) },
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
            onBack = { nav.popBackStack() },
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
        // Entering the Library paints from the cached category and only refetches when that
        // category is missing, failed, or older than the cache window. Coming back from a playlist
        // is therefore a repaint, not a round trip — and keeps the pages the user had loaded.
        val reopened = rememberReopened()
        LaunchedEffect(Unit) {
            vm.openLibrary(reopened)
            vm.warmLibrarySections()
        }
        LibraryScreen(
            library,
            saved,
            playback,
            chrome,
            onBack = { nav.popBackStack() },
            onSearch = { nav.navigate(SEARCH) },
            onFilter = vm::setFilter,
            onAddToQueue = vm::addToQueue,
            onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
            onLoadMore = vm::loadMoreLibrary,
            onNowPlaying = { nav.openNowPlaying(vm) },
            onRetry = vm::retryLibrary,
            onCreatePlaylist = { nav.navigate(createPlaylistRoute()) },
            canCreatePlaylist = vm.capabilities.supportsPlaylistCreate,
            supportedFilters = vm.supportedFilters,
            rowActions = mediaRowActions(vm, nav),
            onDismissNotice = vm::dismissNotice,
            onUndoQueueReplace = vm::undoQueueReplace,
            onDismissNowPlaying = vm::dismissNowPlayingNotice,
            onSaveTo = nav.saveToAction(vm.capabilities.supportsPlaylistEdit)
        )
    }
    // The collection destinations (new playlist, Save-to picker, collection page, playlist
    // editor, add songs) live in collectionGraph, between the Library and the artist routes.
    collectionGraph(nav)
    composable(ARTIST, arguments = artistArgs) { entry ->
        val route = entry.sidetrackArtistRoute(nav)
        val artist = route.artist
        if (artist == null) {
            MissingArtistScreen(nav, route)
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
                onBack = { nav.popBackStack() },
                onPlay = { vm.playArtist(artist) },
                onPlayPause = vm::togglePlayPause,
                onTrack = { track -> nav.openTrack(vm, track) { vm.playNow(track) } },
                onAddToQueue = vm::addToQueue,
                onAlbum = { nav.navigate(collectionRoute(it.key)) },
                onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
                onFollow = { vm.toggleFollow(artist) },
                onRadio = { nav.navigate(artistRadioRoute(artist.key)) },
                canFollow = vm.capabilities.supportsFollowArtist,
                canRadio = vm.capabilities.supportsRadio,
                onNowPlaying = { nav.openNowPlaying(vm) },
                onArtwork = {
                    nav.navigate(artworkRoute(artist.artRes, artist.artUrl, artist.name))
                },
                onLoadMoreAlbums = { vm.loadMoreArtistAlbums(artist) },
                onLoadMoreTracks = { vm.loadMoreArtistTracks(artist) },
                onAllSongs = if (vm.capabilities.supportsArtistSongs) {
                    { nav.navigate(artistSongsRoute(artist.key)) }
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
                nav,
                route,
                title = LocalContext.current.resources.getString(R.string.artist_all_songs)
            )
        } else {
            val vm = route.vm
            val library = route.library
            val songs = vm.artistSongs(artist)
            val reopened = rememberReopened()
            LaunchedEffect(artist.id) { vm.openArtistSongs(artist, reopened) }
            if (songs.isEmpty()) {
                MissingCollectionScreen(
                    onBack = { nav.popBackStack() },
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
                    onBack = { nav.popBackStack() },
                    onPlay = { vm.playArtistSongs(artist) },
                    onPlayPause = vm::togglePlayPause,
                    onTrack = { track -> nav.openTrack(vm, track) { vm.playNow(track) } },
                    onAddToQueue = vm::addToQueue,
                    onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
                    onLoadMore = { vm.loadMoreArtistSongs(artist) },
                    onNowPlaying = { nav.openNowPlaying(vm) },
                    onArtwork = {
                        nav.navigate(artworkRoute(artist.artRes, artist.artUrl, artist.name))
                    },
                    onRadio = { nav.navigate(artistRadioRoute(artist.key)) },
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
            onBack = { nav.popBackStack() },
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
            onScopes = { nav.navigate(SEARCH_SCOPES) },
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
            onBack = { nav.popBackStack() },
            onAddToQueue = vm::addToQueue,
            onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
            onLoadMore = vm::loadMoreSearch,
            onRetry = vm::retrySearch,
            onScopes = { nav.navigate(SEARCH_SCOPES) },
            // The field holds the term and takes the keyboard again on return, so this is "edit the
            // query" rather than a second Back: the search page autofocuses a non-empty term.
            onEditSearch = { nav.popBackStack() },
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
            onBack = { nav.popBackStack() },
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
            onBack = { nav.popBackStack() },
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
            onBack = { nav.popBackStack() }
        )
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
        canFollow = vm.capabilities.supportsFollowArtist,
        onFollow = { vm.toggleFollow(it) },
        canRadio = vm.capabilities.supportsRadio,
        onRadio = { nav.navigate(artistRadioRoute(it.key)) },
        onQueueAlbum = { vm.queueAlbum(it) },
        onQueuePlaylist = { vm.queuePlaylist(it) },
        onAddLatestShowToQueue = { vm.queueLatestEpisode(it) },
        onTrack = { track -> nav.openTrack(vm, track) { vm.playNow(track) } },
        onPlaylist = { nav.navigate(collectionRoute(it.key)) },
        onAlbum = { nav.navigate(collectionRoute(it.key)) },
        onArtist = { nav.navigate(artistRoute(it.key)) },
        onShow = { nav.navigate(collectionRoute(it.key)) },
        onPrefetch = vm::prefetch
    )
