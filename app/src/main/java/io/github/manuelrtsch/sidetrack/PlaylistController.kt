package io.github.manuelrtsch.sidetrack

import hrln.interactive.sidekit.design.action.NoticeKind
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.MediaLibraryWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** One entry the editor staged for removal, at the index it held when the draft was opened. */
data class PlaylistRemoval(val item: MediaItem, val index: Int)

/**
 * The editor's whole draft, committed by one Save press: the name it carries and the entries it
 * took out. The service is not touched until [PlaylistController.saveEdits] runs.
 */
data class PlaylistEdits(val name: String, val removals: List<PlaylistRemoval> = emptyList())

/**
 * The playlist writes the UI can reach: create a playlist, append one track, take one entry back
 * out, and load the playlists that are actually addable.
 *
 * Add and remove are separate permissions ([PlaylistActions]), so both operations check the
 * playlist row itself instead of trusting the service flag alone. The picker only shows playlists
 * that pass the add check; a read-only row never becomes a target that fails at the server.
 */
internal class PlaylistController(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val writer: MediaLibraryWriter?,
    private val capabilities: () -> ServiceCapabilities,
    private val onCreated: () -> Unit,
    private val online: () -> Boolean,
    private val scope: CoroutineScope,
    private val tasks: TaskRegistry
) {

    private fun catalogNotice(error: Exception): UiText = catalogNotice(error, online())

    private val choices = PlaylistChoices(store, catalog, capabilities, ::catalogNotice, tasks)

    private val mutations =
        PlaylistMutations(store, writer, capabilities, ::catalogNotice, scope, tasks)

    /**
     * Creates a playlist named [name], seeded with [seed] in that order, on the active service.
     * Returns null on failure so the caller can stay on the form; the reason is already in the bar.
     *
     * The write goes through the registry, so a second press while the first is still with the
     * service is refused instead of creating a second playlist with the same name.
     */
    suspend fun create(name: String, seed: List<MediaKey> = emptyList()): Playlist? =
        tasks.submit(action(TaskKey.Action.Kind.CreatePlaylist)) {
            createNow(name, seed)
        }

    private suspend fun createNow(name: String, seed: List<MediaKey>): Playlist? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            store.update { it.say(UiText.of(R.string.notice_enter_playlist_name)) }
            return null
        }
        val writer = writer ?: run {
            store.update { it.say(UiText.of(R.string.notice_cannot_create_playlists)) }
            return null
        }
        return try {
            val playlist = writer.createPlaylist(trimmed, seed)
            if (playlist == null) {
                store.update { it.say(UiText.of(R.string.notice_cannot_create_playlists)) }
            } else {
                // The new row belongs in the library and in a picker that was already loaded.
                choices.invalidate()
                onCreated()
            }
            playlist
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.update { it.say(catalogNotice(e)) }
            null
        }
    }

    /** Loads the first page once per picker visit; a later visit reuses the loaded list. */
    fun ensureChoices() = choices.ensureChoices()

    /** Opens the picker on its first page. */
    fun openChoices() = choices.openChoices()

    fun retryChoices() = choices.retryChoices()

    fun loadMoreChoices() = choices.loadMoreChoices()

    fun prefetchContained(track: Track) = choices.prefetchContained(track)

    suspend fun add(playlist: Playlist, item: MediaItem): PlaylistAddResult =
        mutations.add(playlist, item)

    suspend fun add(collection: Collection, item: MediaItem): PlaylistAddResult =
        mutations.add(collection, item)

    suspend fun undoAdd(playlist: Playlist, item: MediaItem, index: Int): Boolean =
        mutations.undoAdd(playlist, item, index)

    fun remove(collection: Collection, item: MediaItem, index: Int) =
        mutations.remove(collection, item, index)

    /**
     * Commits the editor's draft: the new name (when it differs) and every staged removal. The
     * removals run from the end of the list backwards, so each index still names the occurrence it
     * did in the draft. Returns false as soon as one step is refused or fails; a rename that landed
     * is patched at once, while the rows are patched only when the whole removal batch lands.
     */
    suspend fun saveEdits(collection: Collection, edits: PlaylistEdits): Boolean = tasks.submit(
        action(TaskKey.Action.Kind.SavePlaylist, collection.key.encode())
    ) { saveEditsNow(collection, edits) } ?: false

    private suspend fun saveEditsNow(collection: Collection, edits: PlaylistEdits): Boolean {
        val name = edits.name.trim()
        val renaming = name != collection.title
        val removals = edits.removals.distinctBy { it.index }
        val actions = capabilities().playlistActions(collection)
        if (renaming && name.isEmpty()) {
            store.update { it.say(UiText.of(R.string.notice_enter_playlist_name)) }
            return false
        }
        if (renaming && !actions.canRename) {
            store.update { it.say(UiText.of(R.string.notice_playlist_cannot_rename)) }
            return false
        }
        if (removals.isNotEmpty() && !actions.canRemoveItems) {
            store.update { it.say(UiText.of(R.string.notice_playlist_read_only)) }
            return false
        }
        if (!renaming && removals.isEmpty()) return true
        val writer = writer ?: run {
            store.update {
                it.say(
                    UiText.of(
                        if (renaming) {
                            R.string.notice_cannot_rename_playlists
                        } else {
                            R.string.notice_cannot_edit_playlists
                        }
                    )
                )
            }
            return false
        }
        if (renaming) {
            try {
                if (!writer.renamePlaylist(collection.key, name)) {
                    store.update { it.say(UiText.of(R.string.notice_cannot_rename_playlists)) }
                    return false
                }
                store.update { it.withPlaylistRenamed(collection.key, name) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.update { it.say(catalogNotice(e)) }
                return false
            }
        }
        val removed = mutableSetOf<Int>()
        for (removal in removals.sortedByDescending { it.index }) {
            try {
                writer.removeFromPlaylist(collection.key, removal.item, removal.index)
                removed += removal.index
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The draft's indexes name the collection as the page still shows it. Patching a
                // half-written batch would shift them under the rows the user is still editing,
                // so the cache is patched only once every write has landed.
                store.update { it.say(catalogNotice(e)) }
                return false
            }
        }
        applyRemovals(collection, removed)
        return true
    }

    /** Drops the confirmed occurrences from the open page and patches every cached row count. */
    private fun applyRemovals(collection: Collection, indexes: Set<Int>) {
        if (indexes.isEmpty()) return
        val cacheKey = collection.key.encode()
        store.update { state ->
            val current = state.collections[cacheKey] ?: collection
            val items = current.items.filterIndexed { index, _ -> index !in indexes }
            val next = current.copy(
                items = items,
                totalItems = (current.totalItems - indexes.size).coerceAtLeast(items.size)
            )
            state.copy(collections = state.collections + (cacheKey to next))
                .withPlaylistTrackCount(collection.key, next.totalItems)
        }
    }

    /**
     * Renames an open playlist. The title in the page header is the only field the service changes,
     * so every cached copy is patched instead of dropping the page and refetching it.
     */
    suspend fun rename(collection: Collection, name: String): Boolean = tasks.submit(
        action(TaskKey.Action.Kind.RenamePlaylist, collection.key.encode())
    ) { renameNow(collection, name) } ?: false

    private suspend fun renameNow(collection: Collection, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            store.update { it.say(UiText.of(R.string.notice_enter_playlist_name)) }
            return false
        }
        if (!capabilities().playlistActions(collection).canRename) {
            store.update { it.say(UiText.of(R.string.notice_playlist_cannot_rename)) }
            return false
        }
        val writer = writer ?: run {
            store.update { it.say(UiText.of(R.string.notice_cannot_rename_playlists)) }
            return false
        }
        return try {
            if (!writer.renamePlaylist(collection.key, trimmed)) {
                store.update { it.say(UiText.of(R.string.notice_cannot_rename_playlists)) }
                return false
            }
            // The notice names the kind, never the new title: a rename can carry 100 characters
            // and the bar's label slot is one dense line. The row that changed says the rest.
            store.update {
                it.withPlaylistRenamed(
                    collection.key,
                    trimmed
                ).say(UiText.of(R.string.notice_renamed_playlist), NoticeKind.Success)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.update { it.say(catalogNotice(e)) }
            false
        }
    }

    /**
     * Deletes an open playlist after the caller's Undo window has passed. The page and every cached
     * row are dropped only once the service confirms the deletion.
     */
    suspend fun delete(collection: Collection): Boolean = tasks.submit(
        action(TaskKey.Action.Kind.DeletePlaylist, collection.key.encode())
    ) { deleteNow(collection) } ?: false

    private suspend fun deleteNow(collection: Collection): Boolean {
        if (!capabilities().playlistActions(collection).canDelete) {
            store.update { it.say(UiText.of(R.string.notice_playlist_cannot_delete)) }
            return false
        }
        val writer = writer ?: run {
            store.update { it.say(UiText.of(R.string.notice_cannot_delete_playlists)) }
            return false
        }
        return try {
            if (!writer.deletePlaylist(collection.key)) {
                store.update { it.say(UiText.of(R.string.notice_cannot_delete_playlists)) }
                return false
            }
            // Kind, not title: the same reason the rename notice gives, and the page is gone by now.
            store.update {
                it.withPlaylistRemoved(
                    collection.key
                ).say(UiText.of(R.string.notice_deleted_playlist), NoticeKind.Success)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.update { it.say(catalogNotice(e)) }
            false
        }
    }

    /** Runs [delete] from the ViewModel's scope, for a deletion committed while leaving the page. */
    fun deleteInBackground(collection: Collection) {
        scope.launch { delete(collection) }
    }
}
