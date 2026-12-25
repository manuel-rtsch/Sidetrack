package io.github.manuelrtsch.sidetrack.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.ARTIST_RADIO
import io.github.manuelrtsch.sidetrack.app.MissingArtistScreen
import io.github.manuelrtsch.sidetrack.app.MissingCollectionScreen
import io.github.manuelrtsch.sidetrack.app.NOW_PLAYING
import io.github.manuelrtsch.sidetrack.app.QUEUE
import io.github.manuelrtsch.sidetrack.app.RADIO
import io.github.manuelrtsch.sidetrack.app.SLEEP_TIMER
import io.github.manuelrtsch.sidetrack.app.SidetrackViewModel
import io.github.manuelrtsch.sidetrack.app.artistArgs
import io.github.manuelrtsch.sidetrack.app.artistRoute
import io.github.manuelrtsch.sidetrack.app.artworkRoute
import io.github.manuelrtsch.sidetrack.app.collectionRoute
import io.github.manuelrtsch.sidetrack.app.navigateOnce
import io.github.manuelrtsch.sidetrack.app.notesRoute
import io.github.manuelrtsch.sidetrack.app.openNowPlaying
import io.github.manuelrtsch.sidetrack.app.openSaveTo
import io.github.manuelrtsch.sidetrack.app.popScreen
import io.github.manuelrtsch.sidetrack.app.sidetrackArtistRoute
import io.github.manuelrtsch.sidetrack.app.sidetrackViewModel
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.artistStation
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.songStation
import io.github.manuelrtsch.sidetrack.library.CollectionScreen
import io.github.manuelrtsch.sidetrack.mediaIdOrNull
import io.github.manuelrtsch.sidetrack.podcast.plainPodcastText
import io.github.manuelrtsch.sidetrack.settings.SidetrackNotes

internal fun NavGraphBuilder.playbackGraph(
    nav: NavHostController,
    onKeypadBackOverride: ((() -> Boolean)?) -> Unit
) {
    composable(NOW_PLAYING) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        val saved by vm.savedState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val resources = LocalContext.current.resources
        // The position is collected inside the seek composable, so the playback position flow
        // only recomposes the small seek bar, not the whole Now Playing screen.
        NowPlayingScreen(
            playback,
            saved,
            chrome,
            vm.playbackPositionMs,
            vm.sleepTimer,
            onBack = { nav.popScreen(entry) },
            onPlayPause = vm::togglePlayPause,
            onPrevious = vm::previous,
            onNext = vm::next,
            onSeek = vm::seekTo,
            onSkipBack = vm::skipBack,
            onSkipForward = vm::skipForward,
            onShuffle = vm::toggleShuffle,
            onRepeat = vm::cycleRepeat,
            onSave = vm::toggleSaveCurrent,
            showSave = vm.capabilities.supportsSave,
            onSaveTo = if (vm.capabilities.supportsPlaylistEdit) {
                { track -> nav.openSaveTo(track) }
            } else {
                null
            },
            onOpenQueue = { nav.navigateOnce(QUEUE) },
            onRadio = { nav.navigateOnce(RADIO) },
            onAlbum = {
                (playback.current as? Track)?.albumId?.mediaIdOrNull()?.let { id ->
                    nav.navigateOnce(
                        collectionRoute(playback.current!!.key.with(MediaType.Album, id))
                    )
                }
            },
            onShow = {
                (playback.current as? Episode)?.showId?.mediaIdOrNull()?.let { id ->
                    nav.navigateOnce(
                        collectionRoute(playback.current!!.key.with(MediaType.Show, id))
                    )
                }
            },
            onArtist = {
                playback.current?.artistId.mediaIdOrNull()?.let {
                    nav.navigateOnce(artistRoute(playback.current!!.key.with(MediaType.Artist, it)))
                }
            },
            onSleepTimer = { nav.navigateOnce(SLEEP_TIMER) },
            onEpisodeNotes = {
                (playback.current as? Episode)?.let { episode ->
                    nav.navigateOnce(
                        notesRoute(
                            SidetrackNotes.remember(
                                episode.title,
                                plainPodcastText(episode.description),
                                resources.getString(R.string.option_episode_notes)
                            )
                        )
                    )
                }
            },
            onDismissNotice = vm::dismissNotice,
            onUndoQueueReplace = vm::undoQueueReplace
        )
    }
    composable(SLEEP_TIMER) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        SleepTimerScreen(
            vm.sleepTimer,
            hasChapters = playback.current?.chapters?.isNotEmpty() == true,
            onBack = { nav.popScreen(entry) },
            onOff = {
                vm.clearSleepTimer()
                nav.popScreen(entry)
            },
            onDuration = { minutes ->
                vm.setSleepTimer(minutes)
                nav.popScreen(entry)
            },
            onEndOfTrack = {
                vm.setSleepTimerEndOfTrack()
                nav.popScreen(entry)
            },
            onEndOfChapter = {
                vm.setSleepTimerEndOfChapter()
                nav.popScreen(entry)
            }
        )
    }
    composable(RADIO) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val radioState by vm.radioState.collectAsStateWithLifecycle()
        val saved by vm.savedState.collectAsStateWithLifecycle()
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        val resources = LocalContext.current.resources
        // The seed this screen was opened with, not whatever plays next: starting a station row or
        // pressing its Play tile changes the track, not the station the user is reading.
        val seedId = remember { playback.current?.id }
        LaunchedEffect(Unit) { vm.ensureRadio() }
        // The seed is the attempt's identity; before the request stamps it, the screen is loading
        // rather than empty, and one that ended without a station settles on the missing state.
        // The seed does not have to still be playing: a station that lands after the track moved
        // on is still this screen's, it just leaves the queue alone.
        val station = radioState.songStation(seedId)
        val radio = station.station
        if (radio == null) {
            MissingCollectionScreen(
                onBack = { nav.popScreen(entry) },
                title = resources.getString(R.string.option_song_radio),
                loading = station.loading,
                loadingTitle = resources.getString(R.string.radio_starting),
                error = station.error,
                errorTitle = resources.getString(R.string.radio_song_failed),
                missingTitle = resources.getString(R.string.radio_song_none),
                onRetry = vm::retryRadio
            )
        } else {
            RadioCollectionScreen(
                nav,
                vm,
                radio,
                saved,
                playback,
                chrome,
                onBack = { nav.popScreen(entry) },
                onPlay = { vm.playRadio(0) },
                // A station row plays that one track now and keeps the queue, like any list row.
                onItem = { index -> radio.items.getOrNull(index)?.let(vm::playNow) },
                onArtwork = { nav.openNowPlaying(vm) }
            )
        }
    }
    composable(ARTIST_RADIO, arguments = artistArgs) { entry ->
        val route = entry.sidetrackArtistRoute(nav)
        val artist = route.artist
        val resources = LocalContext.current.resources
        if (artist == null) {
            MissingArtistScreen(
                route,
                title = resources.getString(R.string.action_artist_radio),
                onBack = { nav.popScreen(entry) }
            )
        } else {
            val vm = route.vm
            val radioState by vm.radioState.collectAsStateWithLifecycle()
            LaunchedEffect(artist.id) { vm.ensureArtistRadio(artist) }
            // A station built for another artist is not this screen's station, nor is its error:
            // the identity of the attempt is what says the request has settled.
            val station = radioState.artistStation(artist.id)
            val radio = station.station
            if (radio == null) {
                MissingCollectionScreen(
                    onBack = { nav.popScreen(entry) },
                    title = resources.getString(R.string.action_artist_radio),
                    loading = station.loading,
                    loadingTitle = resources.getString(R.string.radio_starting),
                    error = station.error,
                    errorTitle = resources.getString(R.string.radio_artist_failed),
                    missingTitle = resources.getString(R.string.radio_artist_none),
                    onRetry = { vm.retryArtistRadio(artist) }
                )
            } else {
                RadioCollectionScreen(
                    nav,
                    vm,
                    radio,
                    route.saved,
                    route.playback,
                    route.chrome,
                    onBack = { nav.popScreen(entry) },
                    onPlay = { vm.playArtistRadio(0) },
                    onItem = { index -> radio.items.getOrNull(index)?.let(vm::playNow) },
                    onArtwork = {
                        nav.navigateOnce(artworkRoute(artist.artRes, artist.artUrl, artist.name))
                    }
                )
            }
        }
    }
    composable(QUEUE) { entry ->
        val vm = entry.sidetrackViewModel(nav)
        val playback by vm.playbackState.collectAsStateWithLifecycle()
        val chrome by vm.chromeState.collectAsStateWithLifecycle()
        // Collected here so the queue's Options entry can say the timer is armed, as Now Playing's
        // does. Only a timer change recomposes this route, not the whole list.
        val sleepTimer by vm.sleepTimer.collectAsStateWithLifecycle()
        QueueScreen(
            playback,
            chrome,
            sleepTimerActive = sleepTimer.active,
            onBack = { nav.popScreen(entry) },
            onKeypadBackOverride = onKeypadBackOverride,
            onNowPlaying = { nav.openNowPlaying(vm) },
            onSleepTimer = { nav.navigateOnce(SLEEP_TIMER) },
            onJump = vm::jumpTo,
            onMoveUpcoming = vm::moveUpcoming,
            onCommitReorder = vm::finishReorder,
            onRemove = vm::removeUpcoming,
            onRestoreRemoved = vm::restoreRemovedUpcoming,
            onClearUpcoming = vm::clearUpcoming,
            onRestoreUpcoming = vm::restoreUpcoming,
            onShuffle = vm::toggleShuffle,
            onDismissNotice = vm::dismissNotice,
            onUndoQueueReplace = vm::undoQueueReplace,
            onDismissNowPlaying = vm::dismissNowPlayingNotice
        )
    }
}

/**
 * The body both radio routes show.
 *
 * A song station and an artist station are the same generated collection: they differ only in what
 * Play and a row tap start, and in where Artwork goes. Everything else, including the Save and
 * queue wiring, is the same collection screen.
 */
@Composable
private fun RadioCollectionScreen(
    nav: NavHostController,
    vm: SidetrackViewModel,
    radio: Collection,
    saved: SavedUiState,
    playback: PlaybackUiState,
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onItem: (Int) -> Unit,
    onArtwork: () -> Unit
) {
    CollectionScreen(
        radio,
        saved,
        playback,
        chrome,
        onBack = onBack,
        onPlay = onPlay,
        // Shuffle Play stays off a station: its rows are already a generated mix, and a queue-level
        // shuffle is a queue the user changed, so a station that lands after one must not rewrite
        // it. Passing Play keeps the required callback honest should the entry ever be enabled.
        onPlayShuffled = onPlay,
        onPlayPause = vm::togglePlayPause,
        onItem = onItem,
        onSave = { vm.toggleSaved(radio) },
        onArtist = {},
        onAddToQueue = { vm.queueCollection(radio) },
        onAddItemToQueue = vm::addToQueue,
        onEnsureSavedTrack = { vm.ensureTrackSaved(it) },
        onNowPlaying = { nav.openNowPlaying(vm) },
        onArtwork = onArtwork,
        onLoadMore = {},
        loadingMore = false,
        onDismissNotice = vm::dismissNotice,
        onUndoQueueReplace = vm::undoQueueReplace,
        onDismissNowPlaying = vm::dismissNowPlayingNotice,
        showSave = radio.saveable && vm.capabilities.supportsSave,
        showPlayShuffled = false,
        onSaveTo = if (vm.capabilities.supportsPlaylistEdit) {
            { track -> nav.openSaveTo(track) }
        } else {
            null
        }
    )
}
