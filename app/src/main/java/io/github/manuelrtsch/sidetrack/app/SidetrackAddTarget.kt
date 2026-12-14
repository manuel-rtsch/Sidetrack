package io.github.manuelrtsch.sidetrack.app

import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.core.saved
import java.util.LinkedHashMap

/**
 * The track behind the Add-to screen.
 *
 * The picker needs the whole [Track], not only its id: Spotify's writer appends by URI. A route
 * argument would put a complete track into the back stack's saved state, so the route carries a
 * short key and the object stays process-local. A restored stack without an entry shows a plain
 * "track is no longer available" hint instead of a stale target.
 */
internal object SidetrackAddTarget {
    private var sequence = 0
    private val entries = object : LinkedHashMap<String, Track>(
        ROUTE_TARGET_CAPACITY,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Track>?): Boolean =
            size > ROUTE_TARGET_CAPACITY
    }

    fun remember(track: Track): String {
        val key = "p${++sequence}"
        entries[key] = track
        return key
    }

    fun get(key: String?): Track? = key?.let(entries::get)
}
