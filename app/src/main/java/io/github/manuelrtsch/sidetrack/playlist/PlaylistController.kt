package io.github.manuelrtsch.sidetrack.playlist

import hrln.interactive.sidekit.design.action.NoticeKind
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.PlaylistActions
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.catalogNotice
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.delete
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.MediaLibraryWriter
import io.github.manuelrtsch.sidetrack.library.withContainedPlaylist
import io.github.manuelrtsch.sidetrack.library.withContainedPlaylists
import io.github.manuelrtsch.sidetrack.library.withPlaylistRemoved
import io.github.manuelrtsch.sidetrack.library.withPlaylistRenamed
import io.github.manuelrtsch.sidetrack.library.withPlaylistTrackCount
import io.github.manuelrtsch.sidetrack.library.withoutContainedPlaylist
import io.github.manuelrtsch.sidetrack.playlistActions
import io.github.manuelrtsch.sidetrack.search.searchResultsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** One entry the editor staged for removal, at the index it held when the draft was opened. */
data class PlaylistRemoval(val item: MediaItem, val index: Int)

/**
 * The outcome of one add from the picker.
 *
 * [Added] carries the index the service placed the track at, for the row's Undo; a service that
 * does not report a position adds with `null` and the row simply has no Undo. [AlreadyPresent]
 * means the membership check found the track in the playlist, so nothing was written and the row
 * earns its checkmark instead. [Failed] means the write did not happen; the reason is in the bar.
 */
sealed interface PlaylistAddResult {
    data class Added(val index: Int?) : PlaylistAddResult

    data object AlreadyPresent : PlaylistAddResult

    data object Failed : PlaylistAddResult
}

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

    private var choicesOffset = 0

    private fun action(kind: TaskKey.Action.Kind, target: String = "") =
        TaskKey.Action(kind, target)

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
                invalidateChoices()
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
    fun ensureChoices() {
        val state = store.value
        if (!state.signedIn || state.playlistChoicesLoaded) return
        if (tasks.isRunning(TaskKey.PlaylistChoices)) return
        loadChoices(reset = true)
    }

    /**
     * Opens the picker on its first page.
     *
     * The cursor here counts catalog rows, while the list shows only the playlists that accept
     * items, so an expanded picker cannot be truncated without breaking the offset it would page
     * from. It is refetched from the top instead: one page of playlists, and a list that reflects
     * what the account can add to today.
     */
    fun openChoices() {
        if (store.value.playlistChoices.size > CATALOG_PAGE_SIZE) {
            choicesOffset = 0
            store.update { it.copy(playlistChoicesLoaded = false) }
        }
        ensureChoices()
    }

    fun retryChoices() {
        if (tasks.isRunning(TaskKey.PlaylistChoices)) return
        choicesOffset = 0
        loadChoices(reset = true)
    }

    fun loadMoreChoices() {
        val state = store.value
        if (!state.playlistChoicesHasMore || tasks.isRunning(TaskKey.PlaylistChoices)) return
        loadChoices(reset = false)
    }

    private fun loadChoices(reset: Boolean) {
        if (!store.value.signedIn) return
        val offset = if (reset) 0 else choicesOffset
        store.update {
            it.copy(playlistChoicesError = if (reset) null else it.playlistChoicesError)
        }
        tasks.start(TaskKey.PlaylistChoices) {
            try {
                val page = catalog.library(LibrarySection.Playlists, offset, CATALOG_PAGE_SIZE)
                val addable = page.items.filterIsInstance<Playlist>()
                    .filter { capabilities().playlistActions(it).canAddItems }
                choicesOffset = offset + page.items.size
                store.update {
                    val merged = if (reset) {
                        addable
                    } else {
                        (it.playlistChoices + addable).distinctBy { playlist ->
                            playlist.key.encode()
                        }
                    }
                    it.copy(
                        playlistChoices = merged,
                        playlistChoicesLoaded = true,
                        playlistChoicesHasMore = page.hasMore,
                        playlistChoicesError = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (reset) choicesOffset = 0
                store.update {
                    it.copy(
                        playlistChoicesLoaded = if (reset) false else it.playlistChoicesLoaded,
                        playlistChoicesError = catalogNotice(e)
                    )
                }
            }
        }
    }

    /**
     * Marks the playlists already holding [track] from the session's own caches: a playlist page
     * opened this session knows its track list, so the picker can show its checkmark with no
     * request at all. Never-opened playlists stay unmarked until a tap asks the service; the
     * cache is a best-effort pre-mark, because a cached page may only hold its first page.
     */
    fun prefetchContained(track: Track) {
        val state = store.value
        val marks = state.playlistChoices
            .filter { playlist ->
                val cached = state.collections[playlist.key.encode()] ?: return@filter false
                cached.items.any { it.id == track.id }
            }
            .map { it.key }
            .toSet()
        if (marks.isEmpty()) return
        store.update { it.withContainedPlaylists(track.key, marks) }
    }

    private fun invalidateChoices() {
        choicesOffset = 0
        tasks.cancel(TaskKey.PlaylistChoices)
        store.update {
            it.copy(
                playlistChoices = emptyList(),
                playlistChoicesLoaded = false,
                playlistChoicesHasMore = false,
                playlistChoicesError = null
            )
        }
    }

    /**
     * Appends one item, unless the playlist already holds it. The membership check runs before the
     * write, so a track can never be added twice; a service that cannot answer keeps the plain
     * add. The add is a creation, so it reports with a notice and offers no Undo.
     */
    suspend fun add(playlist: Playlist, item: MediaItem): PlaylistAddResult = tasks.submit(
        action(TaskKey.Action.Kind.AddToPlaylist, playlist.key.encode())
    ) {
        addNow(
            playlist.key,
            capabilities().playlistActions(playlist),
            playlist.trackCount,
            item,
            keepPage = false
        )
    }
        ?: PlaylistAddResult.Failed

    /**
     * Adds from the playlist's own editor: the open page is patched with the new row instead of
     * being dropped, so the draft the user came from is still there when the picker closes. Two
     * tracks can be added one after the other because the task names the track too.
     */
    suspend fun add(collection: Collection, item: MediaItem): PlaylistAddResult = tasks.submit(
        action(TaskKey.Action.Kind.AddToPlaylist, "${collection.key.encode()}:${item.key.encode()}")
    ) {
        addNow(
            collection.key,
            capabilities().playlistActions(collection),
            collection.totalItems,
            item,
            keepPage = true
        )
    }
        ?: PlaylistAddResult.Failed

    private suspend fun addNow(
        key: MediaKey,
        actions: PlaylistActions,
        fallbackCount: Int,
        item: MediaItem,
        keepPage: Boolean
    ): PlaylistAddResult {
        if (!actions.canAddItems) {
            store.update { it.say(UiText.of(R.string.notice_playlist_read_only)) }
            return PlaylistAddResult.Failed
        }
        val writer = writer ?: run {
            store.update { it.say(UiText.of(R.string.notice_cannot_edit_playlists)) }
            return PlaylistAddResult.Failed
        }
        // A duplicate is the one outcome that needs no words: the row takes the checkmark and the
        // tap writes nothing. A check that cannot run (no answer, or a refused read) falls through
        // to the add, which is exactly the behaviour a service without the check has always had.
        if (runCatching { writer.playlistContains(key, item) }.getOrNull() == true) {
            store.update { it.withContainedPlaylist(item.key, key) }
            return PlaylistAddResult.AlreadyPresent
        }
        return try {
            val index = writer.addToPlaylist(key, item)
            if (index == null) {
                store.update { it.say(UiText.of(R.string.notice_cannot_add_to_playlists)) }
                PlaylistAddResult.Failed
            } else {
                store.update { state ->
                    val count = state.playlistTrackCount(key, fallbackCount) + 1
                    val cacheKey = key.encode()
                    val cached = state.collections[cacheKey]
                    // The editor keeps its page: append the written row and its count, so the
                    // draft's removal indices still name the same occurrences. The picker drops
                    // the page instead, because it is not showing it and wants the fresh order.
                    val patched = cached?.takeIf { keepPage }?.let { page ->
                        if (page.items.any { it.id == item.id }) {
                            page
                        } else {
                            val items = page.items + item
                            page.copy(
                                items = items,
                                totalItems = (page.totalItems + 1).coerceAtLeast(items.size)
                            )
                        }
                    }
                    state.copy(
                        collections = when {
                            patched != null -> state.collections + (cacheKey to patched)
                            keepPage -> state.collections
                            else -> state.collections - cacheKey
                        }
                    )
                        .withPlaylistTrackCount(key, count)
                        .withContainedPlaylist(item.key, key)
                }
                // Keep the confirmation a fixed width: a long track title would stretch the bar.
                store.update {
                    it.say(UiText.of(R.string.notice_added_track_to_playlist), NoticeKind.Success)
                }
                PlaylistAddResult.Added(index)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.update { it.say(catalogNotice(e)) }
            PlaylistAddResult.Failed
        }
    }

    /**
     * Removes the occurrence an add placed at [index]. The Add-to picker presses the same playlist
     * a second time to undo its add. Returns false when the write did not happen, so the picker
     * keeps its "Added" marker rather than claiming a change the service refused.
     */
    suspend fun undoAdd(playlist: Playlist, item: MediaItem, index: Int): Boolean = tasks.submit(
        action(TaskKey.Action.Kind.RemoveFromPlaylist, playlist.key.encode())
    ) { undoAddNow(playlist, item, index) } ?: false

    private suspend fun undoAddNow(playlist: Playlist, item: MediaItem, index: Int): Boolean {
        if (!capabilities().playlistActions(playlist).canRemoveItems) {
            store.update { it.say(UiText.of(R.string.notice_playlist_read_only)) }
            return false
        }
        val writer = writer ?: run {
            store.update { it.say(UiText.of(R.string.notice_cannot_edit_playlists)) }
            return false
        }
        return try {
            writer.removeFromPlaylist(playlist.key, item, index)
            store.update { state ->
                val cacheKey = playlist.key.encode()
                val current = state.collections[cacheKey]
                val items = current?.items.orEmpty().toMutableList()
                val at = index.takeIf { items.getOrNull(it)?.id == item.id }
                    ?: items.indexOfFirst { it.id == item.id }.takeIf { it >= 0 }
                if (at != null) items.removeAt(at)
                val next = current?.copy(
                    items = items,
                    totalItems = (
                        current.totalItems - if (at !=
                            null
                        ) {
                            1
                        } else {
                            0
                        }
                        ).coerceAtLeast(items.size)
                )
                val count = (
                    state.playlistTrackCount(
                        playlist.key,
                        playlist.trackCount
                    ) - 1
                    ).coerceAtLeast(0)
                state.copy(
                    collections = if (next !=
                        null
                    ) {
                        state.collections + (cacheKey to next)
                    } else {
                        state.collections
                    }
                )
                    .withPlaylistTrackCount(playlist.key, count)
                    .withoutContainedPlaylist(item.key, playlist.key)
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

    /**
     * Removes the row at [index] after the writer confirms it. The local page drops exactly that
     * occurrence; `hasMore` stays as it was, so the next page's offset is still the number of rows
     * currently loaded.
     */
    fun remove(collection: Collection, item: MediaItem, index: Int) {
        if (!capabilities().playlistActions(collection).canRemoveItems) {
            store.update { it.say(UiText.of(R.string.notice_playlist_read_only)) }
            return
        }
        val writer = writer ?: run {
            store.update { it.say(UiText.of(R.string.notice_cannot_edit_playlists)) }
            return
        }
        val cacheKey = collection.key.encode()
        scope.launch {
            try {
                writer.removeFromPlaylist(collection.key, item, index)
                store.update { state ->
                    val current = state.collections[cacheKey] ?: collection
                    val items = current.items.toMutableList()
                    val at = index.takeIf { items.getOrNull(it)?.id == item.id }
                        ?: items.indexOfFirst { it.id == item.id }.takeIf { it >= 0 }
                    if (at != null) items.removeAt(at)
                    val next = current.copy(
                        items = items,
                        totalItems = (
                            current.totalItems - if (at !=
                                null
                            ) {
                                1
                            } else {
                                0
                            }
                            ).coerceAtLeast(items.size)
                    )
                    // No notice: the confirmation named the act and the row leaves the list in
                    // front of the user. A failure is the only outcome that needs words.
                    state.copy(collections = state.collections + (cacheKey to next))
                        .withPlaylistTrackCount(collection.key, next.totalItems)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.update { it.say(catalogNotice(e)) }
            }
        }
    }

    /**
     * The count currently shown for a playlist, wherever a cached row holds it. The object passed
     * from the UI can be older than the state after an earlier add or remove, so Undo must read the
     * patched count rather than `Playlist.trackCount` from the argument.
     */
    private fun SidetrackUiState.playlistTrackCount(key: MediaKey, fallback: Int): Int {
        val encoded = key.encode()
        fun Playlist.matches() = this.key.encode() == encoded

        collections[encoded]?.let { return it.totalItems }
        playlistChoices.firstOrNull { it.matches() }?.let { return it.trackCount }
        libraryPages.values.forEach { page ->
            page.items.filterIsInstance<Playlist>().firstOrNull {
                it.matches()
            }?.let { return it.trackCount }
        }
        librarySections.values.forEach { items ->
            items.filterIsInstance<Playlist>().firstOrNull {
                it.matches()
            }?.let { return it.trackCount }
        }
        searchResultsFor(searchPagesForQuery).run {
            playlists.firstOrNull { it.matches() }?.let { return it.trackCount }
        }
        return fallback
    }
}
