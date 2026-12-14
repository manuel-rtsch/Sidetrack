package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.SearchScope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The scope a search asks for decides the `params` that travels with it.
 *
 * Without a filter YouTube Music answers a mixed shelf — songs, videos and uploads interleaved —
 * and `MusicSearchTree` then has to guess what each row is. The filter is the whole reason a
 * `Tracks` search returns songs, so the mapping is pinned here rather than only through a live
 * request.
 */
class SearchFilterTest {

    @Test fun `every scope maps to the filter YouTube Music names for it`() {
        assertEquals(SearchFilter.Songs, SearchFilter.of(SearchScope.Tracks))
        assertEquals(SearchFilter.Albums, SearchFilter.of(SearchScope.Albums))
        assertEquals(SearchFilter.Artists, SearchFilter.of(SearchScope.Artists))
        assertEquals(SearchFilter.Playlists, SearchFilter.of(SearchScope.Playlists))
        // YouTube Music has no show shelf, so the sampler has nothing to ask for.
        assertNull(SearchFilter.of(SearchScope.Shows))
    }

    @Test fun `the unfiltered search travels without params`() {
        assertNull(SearchFilter.All.requestParams)
        // The rest are opaque base64 protobufs; only their presence matters, not their contents.
        SearchFilter.entries.filter { it != SearchFilter.All }.forEach { filter ->
            assertTrue(
                "${filter.name} must carry params",
                filter.requestParams.orEmpty().isNotEmpty()
            )
        }
    }

    /**
     * A scope the service cannot answer returns an empty page instead of asking. There is no
     * request to send: `params` is what tells YouTube Music which shelf, and there is no value for
     * a show shelf. Failing here (rather than answering empty) would surface as a search error.
     */
    @Test fun `a search for a scope without a filter asks nothing`() = runTest {
        val engine = MockEngine { respondError(HttpStatusCode.InternalServerError) }
        val api = InnerTubeMusicApi.create(YouTubeSession(cookie = "SID=abc"), HttpClient(engine))

        val page = api.search("anything", SearchScope.Shows, continuation = null)

        assertTrue(page.items.isEmpty())
        assertNull(page.continuation)
        assertEquals(0, engine.requestHistory.size)
        api.close()
    }

    /**
     * The sign-in screen evaluates these against `music.youtube.com` after the user signs in. The
     * keys are contract with `YouTubeSession.of`, which reads the same three values back, so a
     * rename on one side is an empty session on the other.
     */
    @Test fun `the page expressions cover the three values a session needs`() {
        val expressions = YouTubePageValues.expressions
        assertEquals(setOf("visitorData", "dataSyncId", "authUser"), expressions.keys)
        expressions.forEach { (key, expression) ->
            assertNotNull(key)
            assertTrue("$key needs a window expression", expression.startsWith("window.yt"))
        }
    }
}
