package io.github.manuelrtsch.sidetrack

/*
 * The playlist half of the ViewModel's action surface: creation, the add-to picker and the
 * editor's commits. Each is a pure forward to the PlaylistController that owns the area.
 */

/**
 * Creates a playlist named [name], optionally seeded with [seed], on the active service and
 * reloads the Playlists category so it is visible. Returns the created [Playlist] for the
 * caller to open, or null when the service cannot create playlists.
 */
suspend fun SidetrackViewModel.createPlaylist(
    name: String,
    seed: List<MediaKey> = emptyList()
): Playlist? = playlists.create(name, seed)

fun SidetrackViewModel.openPlaylistChoices() = playlists.openChoices()

fun SidetrackViewModel.retryPlaylistChoices() = playlists.retryChoices()

fun SidetrackViewModel.loadMorePlaylistChoices() = playlists.loadMoreChoices()

suspend fun SidetrackViewModel.addToPlaylist(
    playlist: Playlist,
    item: MediaItem
): PlaylistAddResult = playlists.add(playlist, item)

/** Adds from the playlist editor and patches the open page so the draft survives the picker. */
suspend fun SidetrackViewModel.addToPlaylist(
    collection: Collection,
    item: MediaItem
): PlaylistAddResult = playlists.add(collection, item)

/** Pre-marks the picker's rows from the session's cache of opened playlists; no request. */
fun SidetrackViewModel.prefetchPlaylistMembership(track: Track) = playlists.prefetchContained(track)

suspend fun SidetrackViewModel.undoAddToPlaylist(
    playlist: Playlist,
    item: MediaItem,
    index: Int
): Boolean = playlists.undoAdd(playlist, item, index)

fun SidetrackViewModel.removeFromPlaylist(collection: Collection, item: MediaItem, index: Int) {
    playlists.remove(collection, item, index)
}

suspend fun SidetrackViewModel.renamePlaylist(collection: Collection, name: String): Boolean =
    playlists.rename(collection, name)

/** Commits the editor's draft: its name and every staged removal in one batch. */
suspend fun SidetrackViewModel.savePlaylistEdits(
    collection: Collection,
    edits: PlaylistEdits
): Boolean = playlists.saveEdits(collection, edits)

suspend fun SidetrackViewModel.deletePlaylist(collection: Collection): Boolean =
    playlists.delete(collection)

fun SidetrackViewModel.deletePlaylistInBackground(collection: Collection) =
    playlists.deleteInBackground(collection)
