package io.github.manuelrtsch.sidetrack.core

import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.section

/**
 * Builds the service-scoped keys and collection cache keys.
 *
 * Every key Sidetrack stores is namespaced by the active service, so the service has to travel
 * with the code that builds them. Keeping that in a small value object instead of four private
 * methods on the ViewModel lets the state reducers below stay pure and lets an extracted
 * collaborator build keys without reaching back for the ViewModel.
 */
internal class MediaKeys(private val service: ServiceId) {

    fun collection(type: CollectionType, id: String) = "${service.value}:${type.route}:$id"

    fun media(type: CollectionType, id: String) = MediaKey(service, type.mediaType, id)

    fun artist(id: String) = MediaKey(service, MediaType.Artist, id)

    fun track(id: String) = MediaKey(service, MediaType.Track, id)
}

/** The identity of a row inside a library section; the type prefix keeps ids from colliding. */
internal fun libraryItemId(item: Any): String? = when (item) {
    is Track -> item.id
    is Playlist -> item.id
    is Album -> item.id
    is Artist -> item.id
    is Show -> item.id
    else -> null
}
