package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import kotlinx.coroutines.CancellationException

/**
 * The picker's page of playlists that actually accept items: one visit at a time, paged from the
 * catalog, with the add check applied so a read-only row never becomes a target.
 *
 * The add and remove are separate permissions ([PlaylistActions]), so both operations check the
 * playlist row itself instead of trusting the service flag alone. The picker only shows playlists
 * that pass the add check; a read-only row never becomes a target that fails at the server.
 */
internal class PlaylistChoices(
    private val store: UiStateStore,
    private val catalog: MediaCatalog,
    private val capabilities: () -> ServiceCapabilities,
    private val notice: (Exception) -> UiText,
    private val tasks: TaskRegistry
) {

    private var choicesOffset = 0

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
                        playlistChoicesError = notice(e)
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

    fun invalidate() {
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
}
