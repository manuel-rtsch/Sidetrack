package io.github.manuelrtsch.sidetrack.playback

import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionCredit
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.catalogNotice
import io.github.manuelrtsch.sidetrack.core.MediaKeys
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.resolve
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.playlist.SavedHints
import kotlinx.coroutines.CancellationException

/**
 * The two station screens: song radio from the current track, and artist radio from an artist.
 *
 * Both build a station Collection from a catalog request, keep it in their own state field and
 * adopt its saved state. Song radio additionally rewrites the tail of the queue, but only if the
 * user has not touched it while the request was in flight and the seed it was built from is still
 * the track playing. The station itself is shown either way: the screen was opened for that seed,
 * so a track change during the request is not a failure, just a reason to leave the queue alone.
 */
internal class RadioController(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val mediaKeys: MediaKeys,
    private val driver: PlaybackDriver,
    private val queue: QueueRepository,
    private val effects: PlaybackEffects,
    private val hints: SavedHints,
    private val session: ServiceRuntime?,
    private val online: () -> Boolean,
    private val tasks: TaskRegistry,
    private val resources: android.content.res.Resources? = null
) {

    private val service: ServiceId get() = session?.service ?: ServiceId.Local

    private fun catalogNotice(error: Exception): UiText = catalogNotice(error, online())

    /** Cancels both stations; called when the account changes. */
    fun reset() {
        tasks.cancelWhere { it is TaskKey.Radio || it is TaskKey.ArtistRadio }
    }

    /**
     * Builds a station from the current track, queues it behind the still-playing seed, and makes
     * it available to the Song radio screen. Revisiting the same seed is a no-op.
     */
    fun ensureRadio() {
        val seed = store.value.current as? Track
        if (seed == null) {
            tasks.cancelWhere { it is TaskKey.Radio }
            store.update {
                it.copy(
                    radio = null,
                    radioSeedId = null,
                    radioError = UiText.of(R.string.state_nothing_playing)
                )
            }
            return
        }
        if (tasks.isRunning(TaskKey.Radio(seed.id))) return
        if (store.value.radioSeedId == seed.id && store.value.radio != null) return
        loadRadio(seed)
    }

    fun retryRadio() {
        tasks.cancelWhere { it is TaskKey.Radio }
        store.update { it.copy(radio = null, radioSeedId = null, radioError = null) }
        ensureRadio()
    }

    fun playRadio(index: Int) {
        val radio = store.value.radio ?: return
        driver.play(radio.items, index, radio.key)
    }

    /**
     * Builds the artist's station for the Artist radio screen. Revisiting the same artist is a
     * no-op, and unlike song radio the station never touches the queue on its own: the user starts
     * it from the station screen, so opening the screen cannot interrupt what is playing.
     */
    fun ensureArtistRadio(artist: Artist) {
        val id = artist.id
        val snapshot = store.value
        if (tasks.isRunning(TaskKey.ArtistRadio(id))) return
        if (snapshot.artistRadioArtistId == id && snapshot.artistRadio != null) return
        loadArtistRadio(artist)
    }

    fun retryArtistRadio(artist: Artist) {
        tasks.cancelWhere { it is TaskKey.ArtistRadio }
        store.update {
            it.copy(artistRadio = null, artistRadioArtistId = null, artistRadioError = null)
        }
        ensureArtistRadio(artist)
    }

    fun playArtistRadio(index: Int) {
        val station = store.value.artistRadio ?: return
        driver.play(station.items, index, station.key)
    }

    /**
     * Adopts the library state of a station's backing playlist, unless the user already toggled
     * the tile on this screen. Song radio and artist radio store their station in different
     * fields but resolve the saved state the same way.
     */
    private fun SidetrackUiState.withStationSaved(
        station: Collection,
        saved: Boolean?
    ): SidetrackUiState {
        if (saved == null) return this
        val key = mediaKeys.collection(CollectionType.Playlist, station.id)
        if (hints.collectionTouched(key)) return this
        val keys = savedCollectionKeys.toMutableSet()
        if (saved) keys.add(key) else keys.remove(key)
        return copy(savedCollectionKeys = keys)
    }

    fun loadArtistRadio(artist: Artist) {
        tasks.cancelWhere { it is TaskKey.ArtistRadio }
        val id = artist.id
        store.update {
            it.copy(artistRadio = null, artistRadioArtistId = id, artistRadioError = null)
        }
        tasks.start(TaskKey.ArtistRadio(id)) {
            try {
                val result = catalog.radioStation(mediaKeys.artist(id), CATALOG_PAGE_SIZE)
                val tracks = result.tracks
                    .filter { it.playable }
                    .distinctBy { it.id }
                // A station the user navigated away from must not overwrite the next artist's.
                if (store.value.artistRadioArtistId != id) return@start
                if (tracks.isEmpty()) {
                    store.update {
                        it.copy(artistRadioError = UiText.of(R.string.notice_radio_no_similar))
                    }
                    return@start
                }
                val station = Collection(
                    type = CollectionType.Playlist,
                    id = result.playlistId ?: "artistradio:$id",
                    title = resources?.getString(
                        R.string.radio_artist_title,
                        artist.name
                    ).orEmpty(),
                    subtitle = resources?.getString(
                        R.string.radio_based_on,
                        artist.name,
                        tracks.size
                    ).orEmpty(),
                    credit = artist.name,
                    creditKind = CollectionCredit.Seed,
                    artRes = artist.artRes,
                    items = tracks,
                    artUrl = artist.artUrl,
                    totalItems = tracks.size,
                    service = service,
                    saveable = result.playlistId != null
                )
                val saved = result.playlistId?.let {
                    runCatching {
                        hints.savedCollection(
                            mediaKeys.media(CollectionType.Playlist, it),
                            mediaKeys.collection(CollectionType.Playlist, it)
                        )
                    }.getOrNull()
                }
                store.update {
                    it.copy(
                        artistRadio = station,
                        artistRadioError = null
                    ).withStationSaved(station, saved)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (store.value.artistRadioArtistId == id) {
                    store.update {
                        it.copy(artistRadioError = catalogNotice(e))
                    }
                }
            }
        }
    }

    fun loadRadio(seed: Track) {
        tasks.cancelWhere { it is TaskKey.Radio }
        // The station request can take seconds. Remember the queue it was started from so a late
        // response cannot replace edits the user made while it loaded.
        val queueAtRequest = queue.snapshot
        store.update {
            it.copy(radio = null, radioSeedId = seed.id, radioError = null)
        }
        tasks.start(TaskKey.Radio(seed.id)) {
            try {
                val result = catalog.radioStation(mediaKeys.track(seed.id), CATALOG_PAGE_SIZE)
                val tracks = result.tracks
                    .filter { it.playable && it.id != seed.id }
                    .distinctBy { it.id }
                if (tracks.isEmpty()) {
                    store.update {
                        it.copy(radioError = UiText.of(R.string.notice_radio_no_similar))
                    }
                    return@start
                }
                val station = Collection(
                    type = CollectionType.Playlist,
                    id = result.playlistId ?: "radio:${seed.id}",
                    title = resources?.getString(R.string.option_song_radio).orEmpty(),
                    subtitle = resources?.getString(
                        R.string.radio_based_on,
                        seed.title,
                        tracks.size
                    ).orEmpty(),
                    credit = seed.title,
                    creditKind = CollectionCredit.Seed,
                    artRes = seed.artRes,
                    items = tracks,
                    artUrl = seed.artUrl,
                    totalItems = tracks.size,
                    service = service,
                    saveable = result.playlistId != null
                )
                val saved = result.playlistId?.let {
                    runCatching {
                        hints.savedCollection(
                            mediaKeys.media(CollectionType.Playlist, it),
                            mediaKeys.collection(CollectionType.Playlist, it)
                        )
                    }.getOrNull()
                }
                store.update {
                    it.copy(
                        radio = station,
                        radioSeedId = seed.id,
                        radioError = null
                    ).withStationSaved(station, saved)
                }
                // The seed keeps playing; the station becomes what follows it. Only do that if
                // the queue is still the one this request started from. A late response must not
                // overwrite a track the user added, removed, cleared or reordered meanwhile, and
                // neither must one that lands after the seed stopped playing: the station is
                // still worth showing, but the queue has moved on without it. The origin travels
                // through untouched: the station arriving is not the user pressing play on the
                // station screen, so that page's tile must not claim the queue.
                val queueNow = queue.snapshot
                if (
                    queueNow.current?.id == seed.id &&
                    queueNow.upcoming == queueAtRequest.upcoming &&
                    queueNow.shuffle == queueAtRequest.shuffle
                ) {
                    effects.applyQueue(
                        queue.play(listOf(seed) + tracks, 0, queueNow.origin),
                        syncNowPlaying = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (store.value.radioSeedId == seed.id) {
                    store.update { it.copy(radioError = catalogNotice(e)) }
                }
            }
        }
    }
}
