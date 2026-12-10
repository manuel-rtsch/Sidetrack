package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.search.restoredSearchScopes
import org.junit.Assert.assertEquals
import org.junit.Test

/** Search always keeps at least one category selected. */
class SearchScopesToggleTest {
    @Test
    fun `turning off the last category is refused`() {
        val scopes = setOf(SearchScope.Shows)

        assertEquals(scopes, toggledSearchScopes(scopes, SearchScope.Shows))
    }

    @Test
    fun `categories can be turned off while another one remains`() {
        val scopes = SearchScope.entries.toSet()

        assertEquals(scopes - SearchScope.Shows, toggledSearchScopes(scopes, SearchScope.Shows))
    }

    @Test
    fun `a turned-off category can be turned back on`() {
        val scopes = setOf(SearchScope.Tracks)

        assertEquals(
            setOf(SearchScope.Tracks, SearchScope.Albums),
            toggledSearchScopes(scopes, SearchScope.Albums)
        )
    }

    @Test
    fun `a stored choice keeps the categories the service supports`() {
        val stored = setOf(SearchScope.Albums, SearchScope.Tracks)

        assertEquals(
            setOf(SearchScope.Tracks, SearchScope.Albums),
            restoredSearchScopes(stored, SearchScope.entries.toSet())
        )
    }

    @Test
    fun `a stored choice from another service drops what it cannot answer`() {
        val subsonic = ServiceCapabilities.Subsonic.availableSearchScopes

        assertEquals(
            setOf(SearchScope.Tracks),
            restoredSearchScopes(setOf(SearchScope.Tracks, SearchScope.Shows), subsonic)
        )
    }

    @Test
    fun `a stored choice with nothing valid left is everything supported`() {
        val subsonic = ServiceCapabilities.Subsonic.availableSearchScopes

        assertEquals(
            subsonic,
            restoredSearchScopes(setOf(SearchScope.Shows), subsonic)
        )
    }
}
