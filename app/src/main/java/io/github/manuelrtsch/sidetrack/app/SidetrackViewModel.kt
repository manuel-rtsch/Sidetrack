package io.github.manuelrtsch.sidetrack.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import hrln.interactive.sidekit.design.action.NoticeKind
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.LibraryEntry
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.PlaylistActions
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.account.AccountController
import io.github.manuelrtsch.sidetrack.availableLibraryFilters
import io.github.manuelrtsch.sidetrack.availableSearchScopes
import io.github.manuelrtsch.sidetrack.core.AccountUiState
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.LibraryUiState
import io.github.manuelrtsch.sidetrack.core.MediaKeys
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.PlaylistUiState
import io.github.manuelrtsch.sidetrack.core.RadioUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.SearchUiState
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.WritesUiState
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.delete
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.playlistSlice
import io.github.manuelrtsch.sidetrack.core.radioSlice
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.core.writes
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
import io.github.manuelrtsch.sidetrack.forLinkedAccount
import io.github.manuelrtsch.sidetrack.library.InMemoryLibraryOrderStore
import io.github.manuelrtsch.sidetrack.library.LibraryController
import io.github.manuelrtsch.sidetrack.library.LibraryOrderStore
import io.github.manuelrtsch.sidetrack.playback.PODCAST_SKIP_MS
import io.github.manuelrtsch.sidetrack.playback.PlaybackClock
import io.github.manuelrtsch.sidetrack.playback.PlaybackDriver
import io.github.manuelrtsch.sidetrack.playback.PlaybackEffects
import io.github.manuelrtsch.sidetrack.playback.PlaybackEvent
import io.github.manuelrtsch.sidetrack.playback.PlaybackTicker
import io.github.manuelrtsch.sidetrack.playback.QueueController
import io.github.manuelrtsch.sidetrack.playback.RadioController
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.playback.TransportState
import io.github.manuelrtsch.sidetrack.playback.playbackState
import io.github.manuelrtsch.sidetrack.playlist.PlaylistAddResult
import io.github.manuelrtsch.sidetrack.playlist.PlaylistController
import io.github.manuelrtsch.sidetrack.playlist.PlaylistEdits
import io.github.manuelrtsch.sidetrack.playlist.SavedHints
import io.github.manuelrtsch.sidetrack.playlist.SavesController
import io.github.manuelrtsch.sidetrack.playlistActions
import io.github.manuelrtsch.sidetrack.search.SearchController
import io.github.manuelrtsch.sidetrack.search.restoredSearchScopes
import io.github.manuelrtsch.sidetrack.settings.SettingsController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The account flow of a runtime that cannot have an account: always linked, never linkable. */
private val NeverLinked = MutableStateFlow(true)

/** How long a UI slice keeps its upstream after its last collector leaves. */
private const val UI_STATE_SUBSCRIPTION_MS = 5_000L

/**
 * State holder for the Sidetrack UI. Catalog reads, queue ordering and local history live in
 * their own domain objects; this class only maps them to the single immutable screen state and
 * implements the optimistic save/follow behaviour the action bars expect.
 */
class SidetrackViewModel(
    private val catalog: MediaCatalog,
    private val writer: MediaLibraryWriter? = null,
    private val queue: QueueRepository = QueueRepository(),
    private val history: HistoryRepository = HistoryRepository(),
    private val episodeProgressRepository: EpisodeProgressRepository = EpisodeProgressRepository(),
    private val episodeMetaRepository: EpisodeMetaRepository = EpisodeMetaRepository(),
    private val session: ServiceRuntime? = null,
    private val openBrowser: (suspend (String) -> Unit)? = null,
    private val clearArtworkCache: () -> Unit = {},
    private val simulatePlayback: Boolean = true,
    private val loadSearchHistory: () -> List<String> = { emptyList() },
    private val saveSearchHistory: (List<String>) -> Unit = {},
    private val loadSearchScopes: () -> Set<SearchScope>? = { null },
    private val saveSearchScopes: (Set<SearchScope>) -> Unit = {},
    private val saveLastServerUrl: (String) -> Unit = {},
    private val libraryOrderStore: LibraryOrderStore = InMemoryLibraryOrderStore(),
    private val resources: android.content.res.Resources? = null
) : ViewModel() {
    /** The active service's identity; fixtures without a runtime use the local service. */
    private val service: ServiceId get() = session?.service ?: ServiceId.Local

    private val mediaKeys = MediaKeys(service)

    /**
     * Whether a linkable session carries the service's account. Non-linkable services are always
     * linked: their session is their account, so the capability set stays what the provider says.
     */
    private val accountLinked = session?.accountLinked ?: NeverLinked

    /** What the active service can do. The UI asks this instead of asking which service it is. */
    val capabilities: ServiceCapabilities
        get() = (session?.capabilities ?: ServiceCapabilities.All)
            .forLinkedAccount(accountLinked.value)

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
    val playbackState: StateFlow<PlaybackUiState> = state
        // The seek clock travels with the slice rather than in the state: it ticks once a second
        // and is not worth a state write. Only the row that is playing now collects it.
        .map { it.playback.copy(position = clock.positionMs) }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.playback
        )

    val libraryState: StateFlow<LibraryUiState> = state
        .map { it.library }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.library
        )

    val searchState: StateFlow<SearchUiState> = state
        .map { it.search }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.search
        )

    /**
     * The account slice, joined with the one fact that is not app state: whether the session carries
     * the service's account. A linkable service can lose it (a refused cookie) or gain it (Settings →
     * Account) without signing in or out, so the flow is read from the runtime, not copied into the
     * state and forgotten.
     */
    val accountState: StateFlow<AccountUiState> = combine(
        state.map { it.account },
        accountLinked
    ) { account, linked ->
        account.copy(linked = linked, linkable = session?.linkAccountKind != null)
    }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.account
        )

    val savedState: StateFlow<SavedUiState> = state
        .map { it.saved }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.saved
        )

    val chromeState: StateFlow<ChromeUiState> = state
        .map { it.chrome }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.chrome
        )

    val radioState: StateFlow<RadioUiState> = state
        .map { it.radioSlice }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.radioSlice
        )

    val playlistState: StateFlow<PlaylistUiState> = state
        .map { it.playlistSlice }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.playlistSlice
        )

    /**
     * Which playlists already hold a track, keyed by the track's encoded key. The Add-to picker
     * indexes it with the track it is adding to mark the rows whose checkmark is already earned.
     */
    val playlistMembershipState: StateFlow<Map<String, Set<String>>> = state
        .map { it.playlistMembership }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.playlistMembership
        )

    /** The writes in flight, so the action that started one can name itself busy. */
    val writesState: StateFlow<WritesUiState> = state
        .map { it.writes }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(UI_STATE_SUBSCRIPTION_MS),
            state.value.writes
        )

    /**
     * The seek bar's clock. Kept out of [state] so the position tick does not mutate the screen
     * state (which would invalidate and recompose every screen that collects it); only the Now
     * Playing seek bar subscribes to it.
     */
    private val notifier = Notifier(store)

    private val clock: PlaybackClock = PlaybackClock(
        snapshot = store::value,
        onPosition = { session?.playback?.updatePosition(it) },
        onPlaying = { session?.playback?.updateState(true, it) },
        onEpisodeProgress = { effects.recordEpisodeProgress() }
    )

    private val transport = TransportState(store, viewModelScope)

    private val effects = PlaybackEffects(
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

    private val driver = PlaybackDriver(
        store = store,
        clock = clock,
        transport = transport,
        effects = effects,
        notifier = notifier,
        queue = queue,
        session = session,
        catalog = catalog,
        mediaKeys = mediaKeys,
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

    private val library = LibraryController(
        store = store,
        catalog = catalog,
        mediaKeys = mediaKeys,
        driver = driver,
        session = session,
        supportedFilters = { supportedFilters },
        online = { session?.isOnline != false },
        hints = hints,
        orderStore = libraryOrderStore,
        notify = { notifier.say(it) },
        tasks = tasks,
        scope = viewModelScope
    )

    private val radio = RadioController(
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

    private val playlists = PlaylistController(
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

    private val search = SearchController(
        store = store,
        catalog = catalog,
        supportedScopes = { supportedScopes },
        searchStrategy = { capabilities.searchScopeStrategy },
        online = { session?.isOnline != false },
        saveSearchHistory = saveSearchHistory,
        saveSearchScopes = saveSearchScopes,
        tasks = tasks,
        // A search page's saved/followed state is otherwise never read: the library's loader is
        // the only other caller, and search results do not pass through it.
        lookUpMembership = saves::lookUpMembership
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

    fun setSleepTimer(minutes: Int) {
        session?.playback?.setSleepTimer(minutes)
    }

    fun setSleepTimerEndOfTrack() {
        session?.playback?.setSleepTimerEndOfTrack()
    }

    fun setSleepTimerEndOfChapter() {
        session?.playback?.setSleepTimerEndOfChapter()
    }

    fun clearSleepTimer() {
        session?.playback?.clearSleepTimer()
    }

    /**
     * Closes whichever prompt owns the bar: the notice if there is one, otherwise the queue-replaced
     * offer. A notice hides an offer without consuming it, so dismissing the notice leaves it
     * running.
     */
    fun dismissNotice() {
        if (!notifier.dismiss()) driver.discardQueueReplaceOffer()
    }

    /** Shows a transient bar message; [kind] decides how long it stays. */
    fun notice(text: UiText, kind: NoticeKind = NoticeKind.Other) = notifier.say(text, kind)

    /** Dismisses the transient now-playing confirmation and returns the normal action bar. */
    fun dismissNowPlayingNotice() = effects.dismissNowPlayingNotice()

    /** Puts back the queue the last page Play replaced, and resumes what was playing. */
    fun undoQueueReplace() = driver.undoQueueReplaced()

    /** Withdraws the queue-replaced offer without restoring anything: Back and the close square. */
    fun dismissQueueReplace() = driver.discardQueueReplaceOffer()

    /**
     * Creates a playlist named [name], optionally seeded with [seed], on the active service and
     * reloads the Playlists category so it is visible. Returns the created [Playlist] for the
     * caller to open, or null when the service cannot create playlists.
     */
    suspend fun createPlaylist(name: String, seed: List<MediaKey> = emptyList()): Playlist? =
        playlists.create(name, seed)

    fun openPlaylistChoices() = playlists.openChoices()

    fun retryPlaylistChoices() = playlists.retryChoices()

    fun loadMorePlaylistChoices() = playlists.loadMoreChoices()

    suspend fun addToPlaylist(playlist: Playlist, item: MediaItem): PlaylistAddResult =
        playlists.add(playlist, item)

    /** Adds from the playlist editor and patches the open page so the draft survives the picker. */
    suspend fun addToPlaylist(collection: Collection, item: MediaItem): PlaylistAddResult =
        playlists.add(collection, item)

    /** Pre-marks the picker's rows from the session's cache of opened playlists; no request. */
    fun prefetchPlaylistMembership(track: Track) = playlists.prefetchContained(track)

    suspend fun undoAddToPlaylist(playlist: Playlist, item: MediaItem, index: Int): Boolean =
        playlists.undoAdd(playlist, item, index)

    fun removeFromPlaylist(collection: Collection, item: MediaItem, index: Int) {
        playlists.remove(collection, item, index)
    }

    suspend fun renamePlaylist(collection: Collection, name: String): Boolean =
        playlists.rename(collection, name)

    /** Commits the editor's draft: its name and every staged removal in one batch. */
    suspend fun savePlaylistEdits(collection: Collection, edits: PlaylistEdits): Boolean =
        playlists.saveEdits(collection, edits)

    suspend fun deletePlaylist(collection: Collection): Boolean = playlists.delete(collection)

    fun deletePlaylistInBackground(collection: Collection) =
        playlists.deleteInBackground(collection)

    fun playNow(item: MediaItem, origin: MediaKey? = null) = driver.playNow(item, origin)

    fun play(items: List<MediaItem>, index: Int) = driver.play(items, index)

    fun playItem(item: MediaItem) = driver.playItem(item)

    fun playEpisode(episode: Episode, origin: MediaKey? = null) =
        driver.playEpisode(episode, origin)

    fun ensureRadio() = radio.ensureRadio()

    fun retryRadio() = radio.retryRadio()

    fun playRadio(index: Int) = radio.playRadio(index)

    fun ensureArtistRadio(artist: Artist) = radio.ensureArtistRadio(artist)

    fun retryArtistRadio(artist: Artist) = radio.retryArtistRadio(artist)

    fun playArtistRadio(index: Int) = radio.playArtistRadio(index)

    fun skipBack(milliseconds: Long = PODCAST_SKIP_MS) = driver.skipBack(milliseconds)

    fun skipForward(milliseconds: Long = PODCAST_SKIP_MS) = driver.skipForward(milliseconds)

    fun togglePlayPause() = driver.togglePlayPause()

    fun next() = driver.next()

    fun previous() = driver.previous()

    fun seekTo(positionMs: Long) = driver.seekTo(positionMs)

    fun jumpTo(index: Int) = driver.jumpTo(index)

    internal fun handlePlaybackEvent(event: PlaybackEvent) = driver.handlePlaybackEvent(event)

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

    fun toggleShuffle() = effects.applyQueue(queue.toggleShuffle(), syncNowPlaying = false)

    fun cycleRepeat() = effects.applyQueue(queue.cycleRepeat(), syncNowPlaying = false)

    fun collection(type: CollectionType, id: String): Collection? = library.collection(type, id)

    fun collection(key: MediaKey): Collection? = library.collection(key)

    fun artist(id: String): Artist? = library.artist(id)

    fun albumsBy(artist: Artist): List<Album> = library.albumsBy(artist)

    fun topTracks(artist: Artist): List<Track> = library.topTracks(artist)

    fun ensureCollection(type: CollectionType, id: String) = library.ensureCollection(type, id)

    fun ensureCollection(key: MediaKey) = library.ensureCollection(key)

    /** Opens a collection page on its first page: a list left paged deeper reopens at one batch. */
    fun openCollection(type: CollectionType, id: String, reopened: Boolean = false) =
        library.openCollection(type, id, reopened)

    fun openCollection(key: MediaKey, reopened: Boolean = false) =
        library.openCollection(key, reopened)

    /**
     * Warms a row's detail page while it merely holds focus, so opening it is cache-only. Only
     * collections are prefetched: `ensureArtist` still fans out into three serial calls (and the
     * Subsonic adapter turns those into one request per album), so firing it while the user browses
     * a list of artists would cost more than the tap it saves.
     */
    fun prefetch(entry: LibraryEntry) {
        when (entry) {
            is Album, is Playlist, is Show -> library.ensureCollection(entry.key)
            else -> Unit
        }
    }

    fun retryCollection(type: CollectionType, id: String) = library.retryCollection(type, id)

    fun retryCollection(key: MediaKey) = library.retryCollection(key)

    fun loadMoreCollection(type: CollectionType, id: String) = library.loadMoreCollection(type, id)

    fun loadMoreCollection(key: MediaKey) = library.loadMoreCollection(key)

    fun loadMoreArtistAlbums(artist: Artist) = library.loadMoreArtistAlbums(artist)

    fun loadMoreArtistTracks(artist: Artist) = library.loadMoreArtistTracks(artist)

    fun artistSongs(artist: Artist): List<Track> = library.artistSongs(artist)

    fun openArtistSongs(artist: Artist, reopened: Boolean = false) =
        library.openArtistSongs(artist, reopened)

    fun retryArtistSongs(artist: Artist) = library.retryArtistSongs(artist)

    fun loadMoreArtistSongs(artist: Artist) = library.loadMoreArtistSongs(artist)

    fun playArtistSongs(artist: Artist) = library.playArtistSongs(artist)

    fun ensureArtist(id: String) = library.ensureArtist(id)

    /** Opens an artist page on its first page, albums and tracks alike. */
    fun openArtist(id: String, reopened: Boolean = false) = library.openArtist(id, reopened)

    fun retryArtist(id: String) = library.retryArtist(id)

    fun playCollection(collection: Collection, index: Int) =
        library.playCollection(collection, index)

    fun playCollectionShuffled(collection: Collection) = library.playCollectionShuffled(collection)

    fun playArtist(artist: Artist) = library.playArtist(artist)

    fun setFilter(filter: LibraryFilter) = library.setFilter(filter)

    fun loadMoreLibrary() = library.loadMoreLibrary()

    /**
     * Opening the Library: the category goes back to its first page, and the cache-first fetch
     * only runs when that category is missing or ageing.
     */
    fun openLibrary(reopened: Boolean = false) = library.open(reopened = reopened)

    /** Commits a manual order for the open category; persistence happens here, never mid-drag. */
    fun saveLibraryOrder(keys: List<String>) = library.saveOrder(keys = keys)

    /** Clears the open category's manual order and returns it to provider order. */
    fun resetLibraryOrder() = library.resetOrder()

    /**
     * Warms the remaining library categories, one after another, once the Library is actually on
     * screen. Starting it at sign-in spent the requests on a screen the user might never open.
     */
    fun warmLibrarySections() = library.loadSections()

    fun retryLibrary() = library.retry()

    /** Session-only: whether the search field was put away, so the history stays readable. */
    val searchFocusDismissed = search.searchFocusDismissed

    fun dismissSearchFocus() = search.dismissSearchFocus()

    fun restoreSearchFocus() = search.restoreSearchFocus()

    fun setSearchDraft(query: String) = search.setDraftQuery(query)

    fun submitSearch(query: String) = search.submitSearch(query)

    fun removeSearchHistory(query: String) = search.removeSearchHistory(query)

    fun clearSearchHistory() = search.clearSearchHistory()

    fun restoreSearchHistory(history: List<String>) = search.restoreSearchHistory(history)

    fun clearQuery() = search.clearQuery()

    fun toggleScope(scope: SearchScope) = search.toggleScope(scope)

    fun retrySearch() = search.retrySearch()

    fun loadMoreSearch(scope: SearchScope) = search.loadMoreSearch(scope)

    /** Opening the results: every category of the query goes back to its first page. */
    fun openSearchResults(reopened: Boolean = false) = search.openResults(reopened)

    fun setAudioQuality(quality: AudioQuality) = settings.setAudioQuality(quality)

    fun toggleNormalization() = settings.toggleNormalization()

    fun toggleGapless() = settings.toggleGapless()

    fun toggleAutoplay() = settings.toggleAutoplay()

    fun clearHistory(): Boolean = settings.clearHistory()

    fun undoClearHistory() = settings.undoClearHistory()

    fun clearCache() = settings.clearCache()

    fun refreshCacheSize() = settings.refreshCacheSize()

    private fun playbackNotice(error: Exception): UiText = playbackNotice(
        error,
        session?.isOnline != false
    )
}
