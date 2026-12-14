package io.github.manuelrtsch.sidetrack.app

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.navigation
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.sdk.media.RemoteArtwork
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.LibraryUiState
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.PromptBack
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.retryAction
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.data.AppSessions
import io.github.manuelrtsch.sidetrack.library.FileLibraryOrderStore
import io.github.manuelrtsch.sidetrack.library.libraryGraph
import io.github.manuelrtsch.sidetrack.playback.AskForNotificationsOnPlayback
import io.github.manuelrtsch.sidetrack.playback.playbackGraph
import io.github.manuelrtsch.sidetrack.playback.playbackState
import io.github.manuelrtsch.sidetrack.settings.SidetrackLocalSettings
import io.github.manuelrtsch.sidetrack.settings.settingsGraph
import java.io.File
import java.io.IOException

/**
 * Registers the Sidetrack screens. All screens share one account state holder.
 *
 * When [hostBacked] is true a compatible Sidekit launcher is installed and its configuration is
 * readable, so it owns appearance and keyboard settings; Sidetrack hides its own copies.
 */
fun NavGraphBuilder.sidetrackGraph(
    nav: NavHostController,
    startDestination: String = HOME,
    hostBacked: Boolean = false,
    onKeypadBackOverride: ((() -> Boolean)?) -> Unit = {},
    holdHomeForStartup: () -> Boolean = { false },
    onHomeArrived: () -> Unit = {}
) {
    navigation(startDestination = startDestination, route = ROOT) {
        libraryGraph(nav, holdHomeForStartup, onHomeArrived, onKeypadBackOverride)
        playbackGraph(nav, onKeypadBackOverride)
        settingsGraph(nav, hostBacked, onKeypadBackOverride)
    }
}

@Composable
internal fun MissingCollectionScreen(
    onBack: () -> Unit,
    title: String? = null,
    loading: Boolean = false,
    loadingTitle: String? = null,
    error: UiText? = null,
    errorTitle: String? = null,
    missingTitle: String? = null,
    onRetry: (() -> Unit)? = null
) {
    val retry = onRetry.takeIf { !loading }
    SidekitScaffold(
        title = title ?: stringResource(R.string.app_name),
        actions =
            sidetrackBack(stringResource(R.string.action_back), onBack) +
                listOfNotNull(retry?.let { retryAction(it, LocalContext.current.resources) })
    ) { padding ->
        LoadSurface(
            loading = loading,
            loadingTitle = loadingTitle ?: stringResource(R.string.status_loading),
            modifier = androidx.compose.ui.Modifier.fillMaxSize().padding(padding),
            error = error,
            errorTitle = errorTitle ?: stringResource(R.string.status_load_failed),
            emptyTitle =
                missingTitle
                    ?: stringResource(
                        R.string.status_not_available,
                        stringResource(R.string.noun_collection)
                    ),
            emptyHint = stringResource(R.string.status_go_back)
        )
    }
}

@Composable
internal fun NavBackStackEntry.sidetrackViewModel(nav: NavHostController): SidetrackViewModel {
    val parent = remember(this) { nav.getBackStackEntry(ROOT) }
    val context = LocalContext.current.applicationContext
    val localSettings = remember(context) { SidetrackLocalSettings(context) }
    val libraryOrderStore = remember(context) {
        FileLibraryOrderStore(File(context.filesDir, "sidetracks-library-order.bin"))
    }
    val appSession = remember(context) { AppSessions.get(context) }
    // Observe the selected service so provisioning it recreates the ViewModel for its runtime.
    appSession.active.collectAsStateWithLifecycle()
    val runtime = appSession.runtime
    val openBrowser: suspend (String) -> Unit = remember(context) {
        { url ->
            // A ROM without a browser (a bare GSI, a stripped keypad build) has nothing to hand
            // the sign-in page to. Say so instead of surfacing ActivityNotFoundException.
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: ActivityNotFoundException) {
                throw IOException("No browser is installed to finish sign-in", e)
            }
        }
    }
    val vm = viewModel<SidetrackViewModel>(
        parent,
        key = "sidetrack-${runtime.service.value}",
        factory = remember(runtime, openBrowser, context, libraryOrderStore) {
            viewModelFactory {
                initializer {
                    SidetrackViewModel(
                        catalog = runtime.catalog,
                        writer = runtime.writer,
                        queue = runtime.queue,
                        history = runtime.history,
                        episodeProgressRepository = runtime.episodeProgress,
                        episodeMetaRepository = runtime.episodeMeta,
                        session = runtime,
                        openBrowser = openBrowser,
                        clearArtworkCache = { RemoteArtwork.clear(context) },
                        loadSearchHistory = { localSettings.searchHistory },
                        saveSearchHistory = { localSettings.searchHistory = it },
                        loadSearchScopes = { localSettings.searchScopes(runtime.service) },
                        saveSearchScopes = {
                            localSettings.rememberSearchScopes(runtime.service, it)
                        },
                        saveLastServerUrl = {
                            localSettings.rememberServerUrl(runtime.service, it)
                        },
                        libraryOrderStore = libraryOrderStore,
                        resources = context.resources
                    )
                }
            }
        }
    )
    // The position tick is only useful while the nav host is on screen. The parent entry's
    // lifecycle tracks the whole graph, so one observer per destination is enough and the
    // boolean is idempotent when several destinations are composed during a transition.
    DisposableEffect(parent, vm) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> vm.setUiVisible(true)
                Lifecycle.Event.ON_STOP -> vm.setUiVisible(false)
                else -> Unit
            }
        }
        parent.lifecycle.addObserver(observer)
        onDispose { parent.lifecycle.removeObserver(observer) }
    }
    // The queue-replaced offer follows the tap, not the screen, so Back refuses it instead of
    // leaving — on whichever screen happens to be showing. A screen's own mode is composed deeper
    // and still takes the key first.
    val chrome by vm.chromeState.collectAsStateWithLifecycle()
    PromptBack(chrome.queueReplaced, onDismiss = vm::dismissQueueReplace)
    // Every screen resolves its ViewModel here, so the notification permission has one home no
    // matter which screen starts playback (see AskForNotificationsOnPlayback).
    AskForNotificationsOnPlayback(vm)
    return vm
}

/**
 * What an artist route reads before it can show its screen.
 *
 * Artist and Artist radio take the same `{key}` argument, open the artist on entry and read the
 * same library cache to decide between the artist and the loading, error or missing screen. What
 * the two screens show afterwards differs, so this stops at the lookup.
 */
internal class ArtistRouteState(
    val vm: SidetrackViewModel,
    val artist: Artist?,
    /** The artist id the route names, readable while the artist itself is still loading. */
    val id: String,
    val library: LibraryUiState,
    val saved: SavedUiState,
    val playback: PlaybackUiState,
    val chrome: ChromeUiState
)

@Composable
internal fun NavBackStackEntry.sidetrackArtistRoute(nav: NavHostController): ArtistRouteState {
    val vm = sidetrackViewModel(nav)
    val library by vm.libraryState.collectAsStateWithLifecycle()
    val saved by vm.savedState.collectAsStateWithLifecycle()
    val playback by vm.playbackState.collectAsStateWithLifecycle()
    val chrome by vm.chromeState.collectAsStateWithLifecycle()
    val key = MediaKey.decode(arguments?.getString("key").orEmpty())
    val id = key?.id.orEmpty()
    val reopened = rememberReopened()
    LaunchedEffect(key) { key?.let { vm.openArtist(it.id, reopened) } }
    val artist = key?.let { vm.artist(it.id) }
    return ArtistRouteState(vm, artist, id, library, saved, playback, chrome)
}

/** The fallback both artist routes show while the route has no artist to draw. */
@Composable
internal fun MissingArtistScreen(
    nav: NavHostController,
    route: ArtistRouteState,
    title: String? = null
) {
    val resources = LocalContext.current.resources
    MissingCollectionScreen(
        onBack = { nav.popBackStack() },
        title = title ?: resources.getString(R.string.app_name),
        loading = route.id in route.library.pendingArtists,
        loadingTitle = resources.getString(R.string.loading_artist),
        error = route.library.artistErrors[route.id],
        errorTitle = resources.getString(
            R.string.collection_load_failed,
            resources.getString(R.string.noun_artist)
        ),
        missingTitle = resources.getString(
            R.string.status_not_available,
            resources.getString(R.string.noun_artist)
        ),
        onRetry = { route.vm.retryArtist(route.id) }
    )
}
