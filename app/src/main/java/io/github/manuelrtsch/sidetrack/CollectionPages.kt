package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import kotlinx.coroutines.CancellationException

/**
 * Paging for the collection pages — playlists, albums, shows — under the file's rule set: the
 * first page replaces, later pages append, a response for a page the user left is dropped, and a
 * failing page keeps the rows it has.
 */
internal class CollectionPages(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val mediaKeys: MediaKeys,
    private val hints: SavedHints,
    private val online: () -> Boolean,
    private val tasks: TaskRegistry
) {

    private fun catalogNotice(error: Exception): UiText = catalogNotice(error, online())

    fun collection(type: CollectionType, id: String): Collection? =
        collection(mediaKeys.media(type, id))

    fun collection(key: MediaKey): Collection? = store.value.collections[key.encode()]

    fun ensureCollection(type: CollectionType, id: String) =
        ensureCollection(mediaKeys.media(type, id))

    fun openCollection(type: CollectionType, id: String, reopened: Boolean = false) =
        openCollection(mediaKeys.media(type, id), reopened)

    fun retryCollection(type: CollectionType, id: String) =
        retryCollection(mediaKeys.media(type, id))

    fun loadMoreCollection(type: CollectionType, id: String) =
        loadMoreCollection(mediaKeys.media(type, id))

    /**
     * Opens a collection page on its first page, then fetches it if it was never opened. A playlist
     * paged deeper and left comes back as the batch of rows it opened with — unless this is a
     * return from the page above, where the rows it had are the rows its position points at.
     */
    fun openCollection(key: MediaKey, reopened: Boolean = false) {
        if (!reopened) {
            val cacheKey = key.encode()
            store.update {
                val collection = it.collections[cacheKey] ?: return@update it
                if (collection.items.size <= CATALOG_PAGE_SIZE) return@update it
                val firstPage = collection.copy(
                    items = collection.items.take(CATALOG_PAGE_SIZE),
                    hasMore = true
                )
                it.copy(collections = it.collections + (cacheKey to firstPage))
            }
        }
        ensureCollection(key)
    }

    fun ensureCollection(key: MediaKey) {
        val cacheKey = key.encode()
        val snapshot = store.value
        if (cacheKey in snapshot.collections) return
        tasks.start(TaskKey.Collection(cacheKey)) {
            try {
                val collection = catalog.collection(key, 0, CATALOG_PAGE_SIZE)
                val saved = if (collection == null) null else hints.savedCollection(key, cacheKey)
                store.update {
                    val keys = it.savedCollectionKeys.toMutableSet()
                    if (saved != null) {
                        if (saved) keys.add(cacheKey) else keys.remove(cacheKey)
                    }
                    it.copy(
                        collections = if (collection ==
                            null
                        ) {
                            it.collections
                        } else {
                            it.collections + (cacheKey to collection)
                        },
                        savedCollectionKeys = keys,
                        collectionErrors = it.collectionErrors - cacheKey
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SidetrackDebug.log("viewModel.ensureCollection key=$cacheKey failed", e)
                store.update {
                    it.copy(collectionErrors = it.collectionErrors + (cacheKey to catalogNotice(e)))
                }
            }
        }
    }

    fun retryCollection(key: MediaKey) {
        val cacheKey = key.encode()
        if (tasks.isRunning(TaskKey.Collection(cacheKey))) return
        store.update { it.copy(collectionErrors = it.collectionErrors - cacheKey) }
        ensureCollection(key)
    }

    fun loadMoreCollection(key: MediaKey) {
        val cacheKey = key.encode()
        val snapshot = store.value
        val collection = snapshot.collections[cacheKey] ?: return
        if (!collection.hasMore || tasks.isRunning(TaskKey.CollectionMore(cacheKey))) return
        tasks.start(TaskKey.CollectionMore(cacheKey)) {
            try {
                val next = catalog.collection(key, collection.items.size, CATALOG_PAGE_SIZE)
                store.update { state ->
                    val current = state.collections[cacheKey] ?: return@update state
                    // A page the catalog does not have is the end of the list; a page it could not
                    // deliver is not, and keeps its footer (see the catch below).
                    val page = if (next ==
                        null
                    ) {
                        current.copy(hasMore = false)
                    } else {
                        current.append(next)
                    }
                    state.copy(collections = state.collections + (cacheKey to page))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The rows and the footer stay: the failure becomes a notice and a retry row, so a
                // dropped page cannot hide the rest of the collection.
                val message = catalogNotice(e)
                tasks.fail(TaskKey.CollectionMore(cacheKey), message)
                store.update { it.say(message) }
            }
        }
    }

    suspend fun loadAll(collection: Collection): Collection {
        var current = collection
        while (current.hasMore) {
            val next =
                catalog.collection(
                    mediaKeys.media(current.type, current.id),
                    current.items.size,
                    CATALOG_PAGE_SIZE
                )
                    ?: break
            current = current.append(next)
            store.update {
                it.copy(
                    collections =
                        it.collections + (mediaKeys.collection(current.type, current.id) to current)
                )
            }
        }
        return current
    }

    private fun Collection.append(next: Collection): Collection = copy(
        items = items + next.items,
        totalItems = next.totalItems,
        hasMore = next.hasMore
    )
}
