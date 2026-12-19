package io.github.manuelrtsch.sidetrack

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Library and Search draw the same category row from their own enums, in declaration order. The
 * two orders are therefore one decision stated twice, and this test keeps them from drifting
 * apart again: a cell may not move on one screen without moving on the other.
 */
class CategoryOrderTest {

    /**
     * The canonical order: the flat track list first (Liked Songs in the library, Tracks in search),
     * then the shelves a listener uses every day. Both rows also open on their first entry, which
     * is the screen's default category, so this order decides that too.
     */
    private val canonical = listOf("Tracks", "Playlists", "Albums", "Artists", "Shows")

    @Test
    fun `the library row follows the canonical order`() {
        assertEquals(canonical + "Audiobooks", LibraryFilter.entries.map { it.categoryName() })
    }

    @Test
    fun `the search row follows the canonical order`() {
        assertEquals(canonical, SearchScope.entries.map { it.categoryName() })
    }

    @Test
    fun `both rows open on the flat track list`() {
        assertEquals(LibraryFilter.LikedSongs, LibraryFilter.entries.first())
        assertEquals(SearchScope.Tracks, SearchScope.entries.first())
    }

    /**
     * Audiobooks is the library's service-aware last cell: the row draws it only where the service
     * fills it, and there it takes the Shows slot's place, so no service ever draws both.
     */
    @Test
    fun `audiobooks replaces the shows cell where the service fills it`() {
        val jellyfin = ServiceCapabilities.Jellyfin.availableLibraryFilters
        assertEquals(
            listOf("Tracks", "Playlists", "Albums", "Artists", "Audiobooks"),
            jellyfin.categoryRow().map { it.categoryName() }
        )
        val subsonic = ServiceCapabilities.Subsonic.availableLibraryFilters
        assertEquals(
            listOf("Tracks", "Playlists", "Albums", "Artists", "Shows"),
            subsonic.categoryRow().map { it.categoryName() }
        )
    }

    /** One name per cell, so the two enums can be compared without the app's translated labels. */
    private fun LibraryFilter.categoryName(): String = when (this) {
        LibraryFilter.LikedSongs -> "Tracks"
        LibraryFilter.Playlists -> "Playlists"
        LibraryFilter.Albums -> "Albums"
        LibraryFilter.Artists -> "Artists"
        LibraryFilter.Shows -> "Shows"
        LibraryFilter.Audiobooks -> "Audiobooks"
    }

    private fun SearchScope.categoryName(): String = when (this) {
        SearchScope.Tracks -> "Tracks"
        SearchScope.Playlists -> "Playlists"
        SearchScope.Albums -> "Albums"
        SearchScope.Artists -> "Artists"
        SearchScope.Shows -> "Shows"
    }
}
