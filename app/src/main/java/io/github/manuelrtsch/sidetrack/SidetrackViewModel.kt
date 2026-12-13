package io.github.manuelrtsch.sidetrack

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.manuelrtsch.sidetrack.data.EpisodeMetaRepository
import io.github.manuelrtsch.sidetrack.data.EpisodeProgress
import io.github.manuelrtsch.sidetrack.data.EpisodeProgressRepository
import io.github.manuelrtsch.sidetrack.data.HistoryEntry
import io.github.manuelrtsch.sidetrack.data.HistoryRepository
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.MediaLibraryWriter
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.accountLinked
import io.github.manuelrtsch.sidetrack.data.cacheSizeBytes
import io.github.manuelrtsch.sidetrack.data.clearAudioCache
import io.github.manuelrtsch.sidetrack.data.linkAccountKind
import io.github.manuelrtsch.sidetrack.data.nativeAvailable
import io.github.manuelrtsch.sidetrack.data.setAudioQuality
import io.github.manuelrtsch.sidetrack.data.setGapless
import io.github.manuelrtsch.sidetrack.data.setNormalization
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** The account flow of a runtime that cannot have an account: always linked, never linkable. */
private val NeverLinked = MutableStateFlow(true)

/** How long a UI slice keeps its upstream after its last collector leaves. */
private const val UI_STATE_SUBSCRIPTION_MS = 5_000L

/**
 * State holder for the Sidetrack UI. Catalog reads, queue ordering and local history live in
 * their own domain objects; this class only maps them to the single immutable screen state and
 * implements the optimistic save/follow behaviour the action bars expect.
 *
 * The controllers are `internal` rather than `private` because the call surface is split by area
 * into extension files ([SidetrackViewModelPlayback.kt], [SidetrackViewModelLibrary.kt],
 * [SidetrackViewModelSearch.kt], [SidetrackViewModelPlaylists.kt]); each is a pure forward to the
 * controller that owns the area, so this class keeps the wiring and the state, not the calls.
 */
class SidetrackViewModel(
    private val catalog: MediaCatalog,
    private val writer: MediaLibraryWriter? = null,
    internal val queue: QueueRepository = QueueRepository(),
    private val history: HistoryRepository = HistoryRepository(),
    private val episodeProgressRepository: EpisodeProgressRepository = EpisodeProgressRepository(),
    private val episodeMetaRepository: EpisodeMetaRepository = EpisodeMetaRepository(),
    internal val session: ServiceRuntime? = null,
    private val openBrowser: (suspend (String) -> Unit)? = null,
    private val clearArtworkCache: () -> Unit = {},
    private val simulatePlayback: Boolean = true,
    private val loadSearchHistory: () -> List<String> = { emptyList() },
    private val saveSearchHistory: (List<String>) -> Unit = {},
    private val loadSearchScopes: () -> Set<SearchScope>? = { null },
    private val saveSearchScopes: (Set<SearchScope>) -> Unit = {},
    private val saveLastServerUrl: (String) -> Unit = {},
    private val resources: android.content.res.Resources? = null
) : ViewModel() {
    /** The active service's identity; fixtures without a runtime use the local service. */
    private val service: ServiceId get() = session?.service ?: ServiceId.Local

    private val mediaKeys = MediaKeys(service)

    /** What the active service can do. The UI asks this instead of asking which service it is. */
    val capabilities: ServiceCapabilities get() = session?.capabilities ?: ServiceCapabilities.All

    /** The library categories this service can fill. The category row mutes the rest. */
    val supportedFilters: Set<LibraryFilter> get() = capabilities.availableLibraryFilters

    /** The search categories this service can answer. The scope list mutes the rest. */
    val supportedScopes: Set<SearchScope> get() = capabilities.availableSearchScopes

    /** What the signed-in account may change on one playlist, service limits included. */
    fun playlistActions(playlist: Playlist): PlaylistActions =
        capabilities.playlistActions(playlist)

    /** The same answer for an open playlist page. Other collection kinds report no actions. */
    fun playlistActions(collection: Collection): PlaylistActions =
        capabilities.playlistActions(collection)

    private val store = UiStateStore(
        SidetrackUiState(
            signedIn = session?.signedIn?.value ?: false,
            // A stored choice from another service may name a category this one cannot answer;
            // the rule drops those and falls back to everything this service supports.
            searchScopes = restoredSearchScopes(loadSearchScopes(), supportedScopes),
            searchHistory = loadSearchHistory()
        )
    )
    val state: StateFlow<SidetrackUiState> = store.state

    /** The one owner of the jobs behind [SidetrackUiState.runningTasks]. */
    private val tasks = TaskRegistry(store, viewModelScope)

    /**
     * Focused slices of [state]. A screen collects only the slices it reads, so a change to an
     * unrelated slice (a search keystroke, a save toggle, a cache-size refresh) does not
     * recompose it. Each slice is distinct-until-changed, so equal values do not emit.
     */
    // The seek clock travels with the slice rather than in the state: it ticks once a second
    // and is not worth a state write. Only the row that is playing now collects it.
    val playbackState: StateFlow<PlaybackUiState> = state
        .slice({ it.playback.copy(position = clock.positionMs) }, state.value.playback)

    val libraryState: StateFlow<LibraryUiState> = state
        .slice({ it.library }, state.value.library)

    val searchState: StateFlow<SearchUiState> = state
        .slice({ it.search }, state.value.search)

    /**
     * The account slice, joined with the one fact that is not app state: whether the session carries
     * the service's account. A linkable service can lose it (a refused cookie) or gain it (Settings →
     * Account) without signing in or out, so the flow is read from the runtime, not copied into the
     * state and forgotten.
     */
    val accountState: StateFlow<AccountUiState> = combine(
        state.map { it.account },
        session?.accountLinked ?: NeverLinked
    ) { account, linked ->
        account.copy(linked = linked, linkable = session?.linkAccountKind != null)
    }
        .shared(state.value.account)

    val savedState: StateFlow<SavedUiState> = state
        .slice({ it.saved }, state.value.saved)

    val chromeState: StateFlow<ChromeUiState> = state
        .slice({ it.chrome }, state.value.chrome)

    val radioState: StateFlow<RadioUiState> = state
        .slice({ it.radioSlice }, state.value.radioSlice)

    val playlistState: StateFlow<PlaylistUiState> = state
        .slice({ it.playlistSlice }, state.value.playlistSlice)

    /**
     * Which playlists already hold a track, keyed by the track's encoded key. The Add-to picker
     * indexes it with the track it is adding to mark the rows whose checkmark is already earned.
     */
    val playlistMembershipState: StateFlow<Map<String, Set<String>>> = state
        .slice({ it.playlistMembership }, state.value.playlistMembership)

    /** The writes in flight, so the action that started one can name itself busy. */
    val writesState: StateFlow<WritesUiState> = state
        .slice({ it.writes }, state.value.writes)

    /** One slice of [state]: the picked part, deduplicated and shared on demand. */
    private fun <T : Any> StateFlow<SidetrackUiState>.slice(
        pick: (SidetrackUiState) -> T,
        initial: T
    ): StateFlow<T> = map(pick).shared(initial)

    /** The tail every slice shares: distinct-until-changed, then kept subscribed a few seconds
     * past the last collector so a configuration change does not restart the upstream. */
    private fun <T : Any> Flow<T>.shared(initial: T): StateFlow<T> = distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS), initial)

    /**
     * The seek bar's clock. Kept out of [state] so the position tick does not mutate the screen
     * state (which would invalidate and recompose every screen that collects it); only the Now
     * Playing seek bar subscribes to it.
     */
    internal val notifier = Notifier(store)

    private val clock: PlaybackClock = PlaybackClock(
        snapshot = store::value,
        onPosition = { session?.playback?.updatePosition(it) },
        onPlaying = { session?.playback?.updateState(true, it) },
        onEpisodeProgress = { effects.recordEpisodeProgress() }
    )

    private val transport = TransportState(store, viewModelScope)

    internal val effects = PlaybackEffects(
        store = store,
        queue = queue,
        history = history,
        episodes = episodeProgressRepository,
        episodeMeta = episodeMetaRepository,
        clock = clock,
        transport = transport,
        playback = { session?.playback },
        resumePoint = { session?.resumePoint },
        scope = viewModelScope
    )

    private val settings = SettingsController(
        store = store,
        session = session,
        history = history,
        queue = queue,
        effects = effects,
        clearArtworkCache = clearArtworkCache,
        scope = viewModelScope,
        tasks = tasks
    )

    internal val driver = PlaybackDriver(
        store = store,
        clock = clock,
        transport = transport,
        effects = effects,
        notifier = notifier,
        queue = queue,
        session = session,
        catalog = catalog,
        ensureTrackSaved = { track -> saves.ensureTrackSaved(track) },
        scope = viewModelScope
    )

    val playbackPositionMs: StateFlow<Long> = clock.positionMs

    /**
     * True while a Sidetrack destination is started. The position tick only runs when this is set,
     * so a backgrounded app does not wake the process ten times a second for an invisible bar.
     */
    private val uiVisible = MutableStateFlow(false)

    fun setUiVisible(visible: Boolean) {
        uiVisible.value = visible
    }

    /** Per-episode podcast progress, kept out of [state] so a five-second write does not redraw menus. */
    val episodeProgress: StateFlow<Map<String, EpisodeProgress>> =
        episodeProgressRepository.progress

    /**
     * The sleep timer is owned by the process-wide player so it survives this ViewModel. The
     * fallback flow only exists for context-free fixtures without a session.
     */
    private val offlineSleepTimer = MutableStateFlow<SleepTimerState>(SleepTimerState.Off)
    val sleepTimer: StateFlow<SleepTimerState> = session?.playback?.sleepTimer ?: offlineSleepTimer

    private val hints = SavedHints { writer }

    internal val library = LibraryController(
        store = store,
        catalog = catalog,
        mediaKeys = mediaKeys,
        driver = driver,
        supportedFilters = { supportedFilters },
        online = { session?.isOnline != false },
        hints = hints,
        notify = { notifier.say(it) },
        tasks = tasks,
        scope = viewModelScope
    )

    internal val radio = RadioController(
        store = store,
        catalog = catalog,
        mediaKeys = mediaKeys,
        driver = driver,
        queue = queue,
        effects = effects,
        hints = hints,
        session = session,
        online = { session?.isOnline != false },
        tasks = tasks,
        resources = resources
    )

    private val queueEditor = QueueController(
        store = store,
        queue = queue,
        history = history,
        effects = effects,
        catalog = catalog,
        library = library,
        mediaKeys = mediaKeys,
        online = { session?.isOnline != false },
        tasks = tasks
    )

    private val saves = SavesController(
        store = store,
        writer = writer,
        hints = hints,
        mediaKeys = mediaKeys,
        online = { session?.isOnline != false },
        scope = viewModelScope,
        tasks = tasks
    )

    internal val playlists = PlaylistController(
        store = store,
        catalog = catalog,
        writer = writer,
        capabilities = { capabilities },
        onCreated = { library.reload(LibraryFilter.Playlists) },
        online = { session?.isOnline != false },
        scope = viewModelScope,
        tasks = tasks
    )

    private val account = AccountController(
        store = store,
        session = session,
        openBrowser = openBrowser,
        clearArtworkCache = clearArtworkCache,
        queue = queue,
        history = history,
        library = library,
        radio = radio,
        hints = hints,
        rememberServerUrl = saveLastServerUrl,
        tasks = tasks
    )

    internal val search = SearchController(
        store = store,
        catalog = catalog,
        supportedScopes = { supportedScopes },
        searchStrategy = { capabilities.searchScopeStrategy },
        online = { session?.isOnline != false },
        saveSearchHistory = saveSearchHistory,
        saveSearchScopes = saveSearchScopes,
        tasks = tasks
    )

    private val sessionWiring = session?.let {
        SidetrackSessionWiring(
            viewModelScope,
            it,
            store,
            clock,
            transport,
            driver,
            account,
            library
        ) { text ->
            notice(text)
        }
    }

    init {
        sessionWiring?.install()
        driver.restore()
        // Cache size is read when Settings opens, not here: it walks thousands of files and no
        // other screen shows it.
        PlaybackTicker(
            viewModelScope,
            session,
            store,
            clock,
            driver,
            uiVisible,
            simulatePlayback
        ).start()
    }

    override fun onCleared() {
        sessionWiring?.detach()
    }

    fun toggleSaveCurrent() = saves.toggleSaveCurrent()

    fun toggleSaved(track: Track) = saves.toggleSaved(track)

    fun toggleSaved(collection: Collection) = saves.toggleSaved(collection)

    fun toggleSaved(entry: LibraryEntry) = saves.toggleSaved(entry)

    fun savedCollection(collection: Collection): Boolean = saves.savedCollection(collection)

    fun followed(artist: Artist): Boolean = saves.followed(artist)

    fun toggleFollow(artist: Artist) = saves.toggleFollow(artist)

    fun ensureTrackSaved(track: Track) = saves.ensureTrackSaved(track)

    fun removeUpcoming(index: Int): Int = queueEditor.removeUpcoming(index)

    fun restoreRemovedUpcoming(index: Int, item: MediaItem) =
        queueEditor.restoreRemovedUpcoming(index, item)

    fun moveUpcoming(from: Int, to: Int) = queueEditor.moveUpcoming(from, to)

    fun finishReorder() = queueEditor.finishReorder()

    fun removeHistory(item: MediaItem): (() -> Unit)? = queueEditor.removeHistory(item)

    fun addToQueue(item: MediaItem) = queueEditor.addToQueue(item)

    fun addToQueue(items: List<MediaItem>) = queueEditor.addToQueue(items)

    fun queueCollection(collection: Collection) = queueEditor.queueCollection(collection)

    fun queueAlbum(album: Album) = queueEditor.queueAlbum(album)

    fun queuePlaylist(playlist: Playlist) = queueEditor.queuePlaylist(playlist)

    fun queueLatestEpisode(show: Show) = queueEditor.queueLatestEpisode(show)

    fun clearUpcoming(): List<MediaItem> = queueEditor.clearUpcoming()

    fun restoreUpcoming(items: List<MediaItem>) = queueEditor.restoreUpcoming(items)

    fun signIn() = account.signIn()

    fun signInDevice() = account.signInDevice()

    fun signInAnonymous() = account.signInAnonymous()

    fun signInWeb(cookie: String, values: Map<String, String>) = account.signInWeb(cookie, values)

    fun signIn(serverUrl: String, username: String, password: String) =
        account.signIn(serverUrl, username, password)

    fun signOut() = account.signOut()

    /** Session-only: whether the search field was put away, so the history stays readable. */
    val searchFocusDismissed = search.searchFocusDismissed

    fun setAudioQuality(quality: AudioQuality) = settings.setAudioQuality(quality)

    fun toggleNormalization() = settings.toggleNormalization()

    fun toggleGapless() = settings.toggleGapless()

    fun toggleAutoplay() = settings.toggleAutoplay()

    fun clearHistory(): Boolean = settings.clearHistory()

    fun undoClearHistory() = settings.undoClearHistory()

    fun clearCache() = settings.clearCache()

    fun refreshCacheSize() = settings.refreshCacheSize()
}
