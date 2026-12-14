package io.github.manuelrtsch.sidetrack.playback

import hrln.interactive.sidekit.design.action.NoticeKind
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.catalogNotice
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.MediaKeys
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.HistoryRepository
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.library.LibraryController
import kotlinx.coroutines.CancellationException

/**
 * Edits to Up next and History: add, remove, reorder, clear and undo.
 *
 * The screens treat the queue as a list they own, so each edit is a single commit and a single
 * undo. Paged sources (a playlist behind "See more") are resolved to their complete list first,
 * so the queue never reflects a page the user was still loading.
 */
internal class QueueController(
    private val store: UiStateStore,
    private val queue: QueueRepository,
    private val history: HistoryRepository,
    private val effects: PlaybackEffects,
    private val catalog: MediaCatalog,
    private val library: LibraryController,
    private val mediaKeys: MediaKeys,
    private val online: () -> Boolean,
    private val tasks: TaskRegistry
) {

    private fun catalogNotice(error: Exception): UiText = catalogNotice(error, online())

    /**
     * Removes one upcoming occurrence by index and returns where it was, so the caller can offer
     * Undo. The index keeps duplicated tracks from taking each other with them.
     */
    fun removeUpcoming(index: Int): Int {
        val at = queue.removeUpcoming(index)
        if (at >= 0) effects.applyQueue(queue.snapshot, syncNowPlaying = false)
        return at
    }

    fun restoreRemovedUpcoming(index: Int, item: MediaItem) =
        effects.applyQueue(queue.restoreRemovedUpcoming(index, item), syncNowPlaying = false)

    fun moveUpcoming(from: Int, to: Int) {
        effects.applyQueue(queue.moveUpcoming(from, to), syncNowPlaying = false)
    }

    /** The user kept the hand-picked order: shuffle no longer describes it. */
    fun finishReorder() {
        effects.applyQueue(queue.finishReorder(), syncNowPlaying = false)
    }

    /** Removes one history entry and returns the action that puts it back, if it was there. */
    fun removeHistory(item: MediaItem): (() -> Unit)? {
        val removed = history.removeEntry(item) ?: return null
        val queueIndex = queue.snapshot.history.indexOfFirst { it.id == item.id }
        effects.applyQueue(queue.removeHistory(item), syncNowPlaying = false)
        store.update { it.copy(recent = history.items()) }
        return {
            history.restore(removed)
            effects.applyQueue(queue.restoreHistory(queueIndex, item), syncNowPlaying = false)
            store.update { it.copy(recent = history.items()) }
        }
    }

    fun addToQueue(item: MediaItem) = addToQueue(listOf(item))

    /**
     * Queues a whole collection. Paged collections are resolved first so the queue always matches
     * the list the page represents, and the items land as one batch instead of one commit and one
     * queue-file write per track. If a page cannot be loaded, nothing is queued rather than a
     * partial playlist.
     */
    fun queueCollection(collection: Collection) {
        if (!collection.hasMore) {
            addToQueue(collection.items)
            return
        }
        val key = mediaKeys.collection(collection.type, collection.id)
        val task = TaskKey.CollectionMore(key)
        val noun = collectionNoun(collection.type)
        if (tasks.isRunning(task)) {
            store.update { it.say(UiText.of(R.string.notice_list_still_loading, noun)) }
            return
        }
        tasks.start(task) {
            try {
                val complete = library.loadAll(collection)
                if (complete.hasMore) {
                    store.update { it.say(UiText.of(R.string.notice_list_load_failed, noun)) }
                    return@start
                }
                addToQueue(complete.items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.update { it.say(catalogNotice(e)) }
            }
        }
    }

    /**
     * Queues an album straight from a library row. The album's tracks are not loaded until its page
     * opens, so the collection is fetched first and queued as one complete batch.
     */
    fun queueAlbum(album: Album) = queueLibraryCollection(album.key, UiText.of(R.string.noun_album))

    /** Playlist pages are paged too, so the same complete-collection rule applies. */
    fun queuePlaylist(playlist: Playlist) =
        queueLibraryCollection(playlist.key, UiText.of(R.string.noun_playlist))

    /** Queues the newest episode from a show row without opening the show page. */
    fun queueLatestEpisode(show: Show) {
        val latest = show.episodes.firstOrNull()
        if (latest == null) {
            store.update { it.say(UiText.of(R.string.notice_no_episodes)) }
            return
        }
        addToQueue(latest)
    }

    /**
     * The word a queue notice calls this collection by. A notice names the kind of thing, never the
     * item, so the sentence is one resource and the noun is the only part that changes.
     */
    private fun collectionNoun(type: CollectionType): UiText = when (type) {
        CollectionType.Album -> UiText.of(R.string.noun_album)
        CollectionType.Playlist -> UiText.of(R.string.noun_playlist)
        CollectionType.Show -> UiText.of(R.string.noun_show)
    }

    private fun queueLibraryCollection(key: MediaKey, noun: UiText) {
        val cacheKey = key.encode()
        store.value.collections[cacheKey]?.let { cached ->
            queueCollection(cached)
            return
        }
        val task = TaskKey.CollectionMore(cacheKey)
        if (tasks.isRunning(task)) {
            store.update { it.say(UiText.of(R.string.notice_list_still_loading, noun)) }
            return
        }
        tasks.start(task) {
            try {
                val first = catalog.collection(key, 0, CATALOG_PAGE_SIZE)
                if (first == null) {
                    store.update { it.say(UiText.of(R.string.notice_nothing_to_queue)) }
                    return@start
                }
                val complete = library.loadAll(first)
                if (complete.hasMore) {
                    store.update { it.say(UiText.of(R.string.notice_list_load_failed, noun)) }
                    return@start
                }
                addToQueue(complete.items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.update { it.say(catalogNotice(e)) }
            }
        }
    }

    /**
     * Appends a batch with one queue commit: a row's Queue is a batch of one and a page's Queue is
     * the whole page, so both confirm the same way. Queueing is silent in the player, so the notice
     * is the only confirmation the action landed — especially before anything is playing.
     */
    fun addToQueue(items: List<MediaItem>) {
        if (items.isEmpty()) {
            store.update { it.say(UiText.of(R.string.notice_nothing_to_queue)) }
            return
        }
        effects.applyQueue(queue.addToQueue(items), syncNowPlaying = false)
        store.update { it.say(queuedNotice(items), NoticeKind.Success) }
    }

    /** A show queues its latest episode, so the count alone would call an episode a track. */
    private fun queuedNotice(items: List<MediaItem>): UiText {
        val episodes = items.all { it is Episode }
        return UiText.quantity(
            if (episodes) {
                R.plurals.notice_added_episodes_to_queue
            } else {
                R.plurals.notice_added_tracks_to_queue
            },
            items.size
        )
    }

    fun clearUpcoming(): List<MediaItem> {
        val removed = queue.clearUpcoming()
        effects.applyQueue(queue.snapshot, syncNowPlaying = false)
        return removed
    }

    fun restoreUpcoming(items: List<MediaItem>) =
        effects.applyQueue(queue.restoreUpcoming(items), syncNowPlaying = false)
}
