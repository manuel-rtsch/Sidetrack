package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The queue ran out with Autoplay on: ask the catalog for the artist's top tracks, drop what the
 * queue and history already hold, and let the advance path start the first. The guard keeps a slow
 * request from hijacking a track the user started meanwhile.
 */
internal class PlaybackAutoplay(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val queue: QueueRepository,
    private val effects: PlaybackEffects,
    private val session: ServiceRuntime?,
    private val scope: CoroutineScope,
    /** The fresh tracks are queued; starting the first one is the advance path's job. */
    private val onFilled: () -> Unit
) {

    private val service: ServiceId get() = session?.service ?: ServiceId.Local

    private var autoplayJob: Job? = null

    fun similar(current: MediaItem) {
        if (autoplayJob?.isActive == true) return
        if (session?.isOnline == false) {
            effects.stopAtQueueEnd(UiText.of(R.string.notice_autoplay_no_internet))
            return
        }
        val track = current as? Track
        val artistId = track?.artistId?.mediaIdOrNull()
        if (track == null || artistId == null) {
            effects.stopAtQueueEnd()
            return
        }
        autoplayJob = scope.launch {
            try {
                val artist = Artist(artistId, track.artist, 0, emptyList(), service = service)
                val page = catalog.topTracks(artist.key, 0, CATALOG_PAGE_SIZE)
                if (store.value.current?.id != track.id || !store.value.autoplay) return@launch
                val known = buildSet {
                    add(track.id)
                    addAll(store.value.history.map { it.id })
                    addAll(store.value.upcoming.map { it.id })
                }
                val similar = page.items.filter { it.id !in known && it.playable }
                if (similar.isEmpty()) {
                    effects.stopAtQueueEnd()
                    return@launch
                }
                val tail = if (store.value.shuffle) similar.shuffled() else similar
                effects.applyQueue(queue.addToQueue(tail), syncNowPlaying = false)
                onFilled()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (store.value.current?.id == track.id) {
                    val reason = when {
                        session?.isOnline == false -> UiText.of(R.string.service_no_connection)

                        (e as? ServiceException)?.failure == ServiceFailure.Network -> UiText.of(
                            R.string.service_unreachable
                        )

                        else -> session.playbackNotice(e)
                    }
                    effects.stopAtQueueEnd(UiText.of(R.string.notice_autoplay_stopped, reason))
                }
            }
        }
    }
}
