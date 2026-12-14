package io.github.manuelrtsch.sidetrack.playlist

import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.LibraryEntry
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.catalogNotice
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.MediaKeys
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.data.MediaLibraryWriter
import io.github.manuelrtsch.sidetrack.library.libraryFilterFor
import io.github.manuelrtsch.sidetrack.library.libraryItemFor
import io.github.manuelrtsch.sidetrack.library.withLibraryItemAdded
import io.github.manuelrtsch.sidetrack.library.withLibraryItemRemoved
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Saving a track or a collection and following an artist.
 *
 * All three are optimistic: the state flips first, the service is told after, and a failure puts
 * the tile back with a notice. The touched sets in [SavedHints] keep a page load that is still in
 * flight from overwriting the tap.
 */
internal class SavesController(
    private val store: UiStateStore,
    private val writer: MediaLibraryWriter?,
    private val hints: SavedHints,
    private val mediaKeys: MediaKeys,
    private val online: () -> Boolean,
    private val scope: CoroutineScope,
    private val tasks: TaskRegistry
) {

    private fun catalogNotice(error: Exception): UiText = catalogNotice(error, online())

    /**
     * The one optimistic write: [apply] renders the new value now, [write] tells the service, and a
     * failure renders the *old* value through the same lambda and says why.
     *
     * Taking the value to render rather than separate flip and undo lambdas keeps the rollback
     * from drifting away from the forward move. The write runs under [key], so a rapid second tap
     * supersedes the first: the state already shows the newer intent, and only that intent reaches
     * the service. A service with no writer still flips locally; there is nothing to tell.
     */
    private fun optimistic(
        key: TaskKey,
        desired: Boolean,
        apply: (SidetrackUiState, Boolean) -> SidetrackUiState,
        write: suspend (MediaLibraryWriter) -> Unit
    ) {
        store.update { apply(it, desired) }
        val writer = writer ?: return
        tasks.restart(key) {
            try {
                write(writer)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.update { apply(it, !desired).say(catalogNotice(e)) }
            }
        }
    }

    fun toggleSaveCurrent() {
        val track = store.value.current as? Track ?: return
        toggleTrackSaved(track.id, track)
    }

    fun toggleSaved(track: Track) = toggleTrackSaved(track.id, track)

    fun toggleTrackSaved(id: String, track: Track?) {
        // State is keyed by the row's own key so every screen reads back what it shows; demo
        // content carries its own service while the session that writes may be Spotify.
        val savedKey = track?.key?.encode() ?: mediaKeys.track(id).encode()
        val desired = savedKey !in store.value.savedTrackIds
        hints.markTrack(savedKey)
        optimistic(
            key = TaskKey.Action(TaskKey.Action.Kind.Save, savedKey),
            desired = desired,
            apply = { state, saved ->
                val ids = state.savedTrackIds.toMutableSet()
                if (saved) ids.add(savedKey) else ids.remove(savedKey)
                val next = state.copy(savedTrackIds = ids)
                if (saved) {
                    track?.let { item ->
                        next.withLibraryItemAdded(LibraryFilter.LikedSongs, item, mediaKeys)
                    }
                        ?: next
                } else {
                    next.withLibraryItemRemoved(LibraryFilter.LikedSongs, id, mediaKeys)
                }
            },
            write = { writer -> writer.setSaved(mediaKeys.track(id), desired) }
        )
    }

    fun savedCollection(collection: Collection): Boolean =
        collection.key.encode() in store.value.savedCollectionKeys

    fun toggleSaved(collection: Collection) =
        toggleSaved(collection.type, collection.key, collection.id, libraryItemFor(collection))

    /** The same write for a library row, which holds the entry itself rather than a page's view. */
    fun toggleSaved(entry: LibraryEntry) {
        when (entry) {
            is Album -> toggleSaved(CollectionType.Album, entry.key, entry.id, entry)

            is Playlist -> toggleSaved(CollectionType.Playlist, entry.key, entry.id, entry)

            is Show -> toggleSaved(CollectionType.Show, entry.key, entry.id, entry)

            // Track, Artist and Episode are membership of their own kinds; only the three
            // collection-shaped rows call this overload.
            else -> Unit
        }
    }

    private fun toggleSaved(type: CollectionType, mediaKey: MediaKey, id: String, addedItem: Any?) {
        val key = mediaKey.encode()
        val desired = key !in store.value.savedCollectionKeys
        hints.markCollection(key)
        optimistic(
            key = TaskKey.Action(TaskKey.Action.Kind.Save, key),
            desired = desired,
            apply = { state, saved ->
                val keys = state.savedCollectionKeys.toMutableSet()
                if (saved) keys.add(key) else keys.remove(key)
                val next = state.copy(savedCollectionKeys = keys)
                if (saved) {
                    addedItem?.let { item ->
                        next.withLibraryItemAdded(libraryFilterFor(type), item, mediaKeys)
                    }
                        ?: next
                } else {
                    next.withLibraryItemRemoved(libraryFilterFor(type), id, mediaKeys)
                }
            },
            write = { writer -> writer.setSaved(mediaKeys.media(type, id), desired) }
        )
    }

    fun followed(artist: Artist): Boolean = artist.key.encode() in store.value.followedArtistIds

    fun toggleFollow(artist: Artist) {
        val id = artist.id
        // State is keyed by the row's own key so a page can read it back; demo content carries
        // its own service while the session that writes the change may be Spotify.
        val followedKey = artist.key.encode()
        val desired = followedKey !in store.value.followedArtistIds
        hints.markFollow(followedKey)
        optimistic(
            key = TaskKey.Action(TaskKey.Action.Kind.Follow, followedKey),
            desired = desired,
            apply = { state, following ->
                val ids = state.followedArtistIds.toMutableSet()
                if (following) ids.add(followedKey) else ids.remove(followedKey)
                val next = state.copy(followedArtistIds = ids)
                if (following) {
                    next.withLibraryItemAdded(LibraryFilter.Artists, artist, mediaKeys)
                } else {
                    next.withLibraryItemRemoved(LibraryFilter.Artists, id, mediaKeys)
                }
            },
            write = { writer -> writer.setFollowed(mediaKeys.artist(id), desired) }
        )
    }

    /**
     * Reads a track's saved state when it first becomes relevant: starting it, opening its row's
     * gutter, or landing on a search page. Idempotent, so a list can call it on every reveal.
     */
    fun ensureTrackSaved(track: Track) = ensureMembership(
        key = track.key,
        members = { it.savedTrackIds },
        withMembers = { state, ids -> state.copy(savedTrackIds = ids) },
        touched = { hints.trackTouched(track.key.encode()) },
        read = { writer -> writer.isSaved(track.key) }
    )

    /** Reads a collection's saved state; see [ensureTrackSaved]. */
    fun ensureCollectionSaved(key: MediaKey) = ensureMembership(
        key = key,
        members = { it.savedCollectionKeys },
        withMembers = { state, keys -> state.copy(savedCollectionKeys = keys) },
        touched = { hints.collectionTouched(key.encode()) },
        read = { writer -> writer.isSaved(key) }
    )

    /** Reads an artist's followed state; the artist page's Follow tile and a search row share it. */
    fun ensureArtistFollowed(key: MediaKey) = ensureMembership(
        key = key,
        members = { it.followedArtistIds },
        withMembers = { state, ids -> state.copy(followedArtistIds = ids) },
        touched = { hints.followTouched(key.encode()) },
        read = { writer -> writer.isFollowed(key) }
    )

    /**
     * Reads membership for one page of results in one go. Fire-and-forget and idempotent per item,
     * so a search can call it on every page it lands: a service with no writer answers nothing,
     * and a service that cannot answer an item leaves the row plain rather than guessing.
     */
    fun lookUpMembership(items: List<Any>) {
        items.forEach { item ->
            when (item) {
                is Track -> ensureTrackSaved(item)
                is Album -> ensureCollectionSaved(item.key)
                is Playlist -> ensureCollectionSaved(item.key)
                is Show -> ensureCollectionSaved(item.key)
                is Artist -> ensureArtistFollowed(item.key)
                else -> Unit
            }
        }
    }

    /**
     * The one lookup behind all three facts: the set it lands in, the word the service is asked,
     * and the touched set that keeps a stale answer from undoing a tap. A lookup already answered
     * by the state — or already decided by the user — makes no request at all.
     */
    private fun ensureMembership(
        key: MediaKey,
        members: (SidetrackUiState) -> Set<String>,
        withMembers: (SidetrackUiState, Set<String>) -> SidetrackUiState,
        touched: () -> Boolean,
        read: suspend (MediaLibraryWriter) -> Boolean?
    ) {
        val writer = writer ?: return
        val cacheKey = key.encode()
        if (cacheKey in members(store.value) || touched()) return
        scope.launch {
            val saved = runCatching { read(writer) }.getOrNull() ?: return@launch
            if (touched()) return@launch
            store.update { state ->
                val next = members(state).toMutableSet()
                if (saved) next.add(cacheKey) else next.remove(cacheKey)
                withMembers(state, next)
            }
        }
    }
}
