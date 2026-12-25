package io.github.manuelrtsch.sidetrack.app

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.mediaTextOrNull

const val SIDE_PLAY_ROOT = "sidetrack"
internal const val ROOT = SIDE_PLAY_ROOT
const val SIDE_PLAY_START = "sidetrack/home"
const val SIDE_PLAY_ONBOARDING = "sidetrack/welcome"
const val SIDE_PLAY_SIGN_IN = "sidetrack/sign-in"
const val SIDE_PLAY_SERVICE_PICKER = "sidetrack/service"
const val SIDE_PLAY_SEARCH = "sidetrack/search"
internal const val HOME = SIDE_PLAY_START
internal const val ONBOARDING = SIDE_PLAY_ONBOARDING
internal val HELP = "$ROOT/help"
internal val HISTORY = "$ROOT/history"
internal val LIBRARY = "$ROOT/library"
internal val COLLECTION = "$ROOT/collection/{key}"
internal val ARTIST = "$ROOT/artist/{key}"
internal val ARTIST_SONGS = "$ROOT/artist-songs/{key}"

// The seed is the track a picker wants in the new playlist, held in SidetrackAddTarget under the
// key the picker already registered; the form opens with it selected.
internal val CREATE_PLAYLIST = "$ROOT/playlist/create?seed={seed}"
internal val createPlaylistArgs = listOf(
    navArgument("seed") {
        type = NavType.StringType
        defaultValue = ""
    }
)
internal val PLAYLIST_EDIT = "$ROOT/playlist/edit/{key}"
internal val PLAYLIST_ADD = "$ROOT/playlist/add/{key}"
internal val SAVE_TO = "$ROOT/add/{key}"
internal val SEARCH = SIDE_PLAY_SEARCH
internal val SEARCH_RESULTS = "$ROOT/search/results"
internal val SEARCH_SCOPES = "$ROOT/search/scopes"
internal val NOW_PLAYING = "$ROOT/now-playing"
internal val QUEUE = "$ROOT/queue"
internal val RADIO = "$ROOT/song-radio"
internal val ARTIST_RADIO = "$ROOT/artist-radio/{key}"
internal val SLEEP_TIMER = "$ROOT/sleep-timer"
internal val SETTINGS = "$ROOT/settings"
internal val SERVICE_PICKER = SIDE_PLAY_SERVICE_PICKER
internal val AUDIO_QUALITY = "$ROOT/audio-quality"
internal val ACCOUNT = "$ROOT/account"
internal val PLAYBACK = "$ROOT/playback"
internal val SIGN_IN = SIDE_PLAY_SIGN_IN

/** Connecting an account to a session that already exists; not the picker's sign-in gate. */
internal val LINK_ACCOUNT = "$ROOT/account/connect"
internal val APPEARANCE = "$ROOT/appearance"
internal val APPEARANCE_THEME = "$ROOT/appearance/theme"
internal val APPEARANCE_LAYOUT = "$ROOT/appearance/layout"
internal val KEYBOARD = "$ROOT/keyboard"
internal val KEYPAD_MODULE = "$ROOT/keypad"
internal val KEYPAD_GUIDE = "$ROOT/keyboard/guide"
internal val ABOUT = "$ROOT/about"
internal val CHANGELOG = "$ROOT/changelog"
internal val CHANGELOG_ENTRY = "$ROOT/changelog/{version}"
internal val LICENCES = "$ROOT/licenses"
internal val LICENCE_TEXT = "$ROOT/licenses/{software}"
internal val ARTWORK = "$ROOT/artwork/{artRes}?url={url}&label={label}&ratio={ratio}"
internal val NOTES = "$ROOT/notes/{key}"

internal fun collectionRoute(key: MediaKey) = "$ROOT/collection/${Uri.encode(key.encode())}"
internal fun playlistEditRoute(key: MediaKey) = "$ROOT/playlist/edit/${Uri.encode(key.encode())}"
internal fun playlistAddRoute(key: MediaKey) = "$ROOT/playlist/add/${Uri.encode(key.encode())}"
internal fun createPlaylistRoute(seed: String? = null) =
    "$ROOT/playlist/create?seed=${Uri.encode(seed.orEmpty())}"
internal fun artistRoute(key: MediaKey) = "$ROOT/artist/${Uri.encode(key.encode())}"
internal fun addToRoute(key: String) = "$ROOT/add/${Uri.encode(key)}"
internal fun artistRadioRoute(key: MediaKey) = "$ROOT/artist-radio/${Uri.encode(key.encode())}"
internal fun artistSongsRoute(key: MediaKey) = "$ROOT/artist-songs/${Uri.encode(key.encode())}"
internal fun MediaKey.with(type: MediaType, id: String) = MediaKey(service, type, id)
internal fun artworkRoute(artRes: Int, artUrl: String?, label: String, ratio: Float = 1f): String {
    // Blank when the caller has no title: the artwork screen's own label resource takes over.
    val safeLabel = label.mediaTextOrNull().orEmpty()
    return "$ROOT/artwork/$artRes?url=${Uri.encode(
        artUrl.mediaTextOrNull().orEmpty()
    )}&label=${Uri.encode(safeLabel)}&ratio=$ratio"
}
internal fun notesRoute(key: String) = "$ROOT/notes/${Uri.encode(key)}"
internal fun changelogEntryRoute(version: String) = "$ROOT/changelog/${Uri.encode(version)}"
internal fun licenceTextRoute(software: String) = "$ROOT/licenses/${Uri.encode(software)}"

/**
 * Routes with a way back: either a Back action (or a named "Home"/"Library" back), or, for the
 * service picker, no action bar at all but a step behind it. The keypad's Back key uses the same
 * set, so it must not pop a screen that offers no way out: Home and Welcome leave the press to
 * the system. The tests read this set rather than repeating it, so a new screen is covered the
 * moment it is listed here.
 */
internal val KEYPAD_BACK_ROUTES = setOf(
    HISTORY,
    LIBRARY,
    COLLECTION,
    CREATE_PLAYLIST,
    PLAYLIST_EDIT,
    PLAYLIST_ADD,
    SAVE_TO,
    ARTIST,
    ARTIST_SONGS,
    SEARCH,
    SEARCH_RESULTS,
    SEARCH_SCOPES,
    NOW_PLAYING,
    QUEUE,
    RADIO,
    ARTIST_RADIO,
    SLEEP_TIMER,
    SETTINGS,
    SERVICE_PICKER,
    SIGN_IN,
    // Welcome itself has no left action on the first run; the picker's Help page (same body, Back
    // in the bar) does.
    HELP,
    AUDIO_QUALITY,
    ACCOUNT,
    PLAYBACK,
    APPEARANCE,
    APPEARANCE_THEME,
    APPEARANCE_LAYOUT,
    KEYBOARD,
    KEYPAD_MODULE,
    KEYPAD_GUIDE,
    ABOUT,
    CHANGELOG,
    CHANGELOG_ENTRY,
    LICENCES,
    LICENCE_TEXT,
    ARTWORK,
    NOTES
)

internal fun keypadBackIsLeftAction(route: String?, canPop: Boolean): Boolean =
    canPop && route in KEYPAD_BACK_ROUTES

/** Navigates without stacking a duplicate when a shared button is tapped again mid-transition. */
internal fun NavHostController.navigateOnce(route: String) {
    navigate(route) { launchSingleTop = true }
}

/** Pops this screen only while [entry] is still on top; stale shared-chrome taps are no-ops. */
internal fun NavHostController.popScreen(entry: NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}

/** Home's Library entry: a second tap during the transition keeps one Library on the stack. */
internal fun NavHostController.openLibrary() = navigateOnce(LIBRARY)

/** Library's Home action: anchored at Home, so a repeated tap cannot pop Home itself. */
internal fun NavHostController.closeLibrary() {
    popBackStack(HOME, inclusive = false)
}

/** The keypad Back key is the touch/keypad equivalent of the screen's left action. */
internal fun NavHostController.keypadBack(): Boolean {
    if (!keypadBackIsLeftAction(currentDestination?.route, previousBackStackEntry != null)) {
        return false
    }
    return popBackStack()
}

internal val collectionArgs = listOf(navArgument("key") { type = NavType.StringType })
internal val artistArgs = listOf(navArgument("key") { type = NavType.StringType })
internal val addToArgs = listOf(navArgument("key") { type = NavType.StringType })

internal fun MediaType.toCollectionType(): CollectionType? = when (this) {
    MediaType.Album -> CollectionType.Album
    MediaType.Playlist -> CollectionType.Playlist
    MediaType.Show -> CollectionType.Show
    else -> null
}
internal val changelogArgs = listOf(navArgument("version") { type = NavType.StringType })
internal val licenceTextArgs = listOf(navArgument("software") { type = NavType.StringType })
internal val notesArgs = listOf(
    navArgument("key") {
        type = NavType.StringType
        defaultValue = ""
    }
)
internal val artworkArgs = listOf(
    navArgument("artRes") { type = NavType.IntType },
    navArgument("url") {
        type = NavType.StringType
        defaultValue = ""
    },
    navArgument("label") {
        type = NavType.StringType
        defaultValue = ""
    },
    navArgument("ratio") {
        type = NavType.FloatType
        defaultValue = 1f
    }
)

internal fun NavHostController.openSaveTo(track: Track) {
    navigate(addToRoute(SidetrackAddTarget.remember(track)))
}

/**
 * The row action as a screen should receive it: the Add-to picker where the account may change a
 * playlist, and nothing at all where it may not.
 */
internal fun NavHostController.saveToAction(capable: Boolean): ((Track) -> Unit)? =
    if (capable) { track -> openSaveTo(track) } else null

/**
 * Closes the playlist editor and the playlist page it belongs to: a deleted playlist has no page
 * left to return to, so both entries leave the stack and the Library is what is behind them.
 */
internal fun NavHostController.closePlaylistEditor(key: MediaKey) {
    // The filled route names the page the editor was opened from; the pattern covers a stack that
    // was restored from arguments. When neither is there the editor was deep-linked, so leaving it
    // is all that is left to do.
    if (!popBackStack(collectionRoute(key), inclusive = true) &&
        !popBackStack(COLLECTION, inclusive = true)
    ) {
        popBackStack()
    }
}

internal fun NavHostController.openNowPlaying(vm: SidetrackViewModel) {
    vm.dismissNowPlayingNotice()
    if (!popBackStack(NOW_PLAYING, inclusive = false)) {
        navigate(NOW_PLAYING) { launchSingleTop = true }
    }
}

/** A tap on the already-playing item opens Now Playing instead of restarting or toggling it. */
internal fun NavHostController.openTrack(
    vm: SidetrackViewModel,
    item: MediaItem,
    play: () -> Unit
) {
    if (vm.state.value.current?.id == item.id) openNowPlaying(vm) else play()
}

/**
 * Whether this destination is being composed again after the page above it was popped.
 *
 * A paged list shrinks to its first page when its screen is opened, which is what an entry wants
 * and what a return must not do: the reading position the list kept points at a row the shrink
 * would delete. The entry's own saveable state answers it — a new navigation starts empty, a
 * return restores `true` — and it is `true` after a process restart too, where the pages are gone
 * and the fetch behind the entry asks for the first one anyway.
 */
@Composable
internal fun rememberReopened(): Boolean {
    var entered by rememberSaveable { mutableStateOf(false) }
    val reopened = entered
    LaunchedEffect(Unit) { entered = true }
    return reopened
}
