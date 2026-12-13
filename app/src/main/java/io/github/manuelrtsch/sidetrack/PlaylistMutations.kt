package io.github.manuelrtsch.sidetrack

import hrln.interactive.sidekit.design.action.NoticeKind
import io.github.manuelrtsch.sidetrack.data.MediaLibraryWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal fun action(kind: TaskKey.Action.Kind, target: String = "") = TaskKey.Action(kind, target)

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
 * The writes a playlist page and the add picker make: append one track, take one entry back out,
 * and undo an add the same way the picker's own Undo does.
 */
internal class PlaylistMutations(
    private val store: UiStateStore,
    private val writer: MediaLibraryWriter?,
    private val capabilities: () -> ServiceCapabilities,
    private val notice: (Exception) -> UiText,
    private val scope: CoroutineScope,
    private val tasks: TaskRegistry
) {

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
            store.update { it.say(notice(e)) }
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
            store.update { it.say(notice(e)) }
            false
        }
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
                store.update { it.say(notice(e)) }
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
