package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.ignoreFailure
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The library, the account it needs, and what a session says when there is none. */
internal class YouTubeMusicCatalogLibraryTest : YouTubeMusicCatalogTestBase() {
    @Test fun `the library reads its own section and walks that section's token chain`() = runTest {
        val shelf = (1..CATALOG_PAGE_SIZE).map { YouTubeRow.Song(row.copy(videoId = "liked$it")) }
        api.libraryPages += YouTubePage(shelf, continuation = "liked-2")
        api.libraryPages += YouTubePage(listOf(YouTubeRow.Song(row.copy(videoId = "olson"))))

        val first = accountLibrary.library(
            LibrarySection.Liked,
            offset = 0,
            limit = CATALOG_PAGE_SIZE
        )
        val second = accountLibrary.library(
            LibrarySection.Liked,
            offset = CATALOG_PAGE_SIZE,
            limit = CATALOG_PAGE_SIZE
        )

        assertEquals(CATALOG_PAGE_SIZE, first.items.size)
        assertEquals(listOf("olson"), second.items.map { (it as Track).id })
        assertEquals(
            listOf(LibrarySection.Liked to null, LibrarySection.Liked to "liked-2"),
            api.libraryCalls
        )
    }

    @Test fun `every library section maps its rows onto the item the UI opens`() = runTest {
        val album = YouTubeAlbum(browseId = "MPREb_library", title = "Geogaddi")
        val artist = YouTubeArtist(browseId = "UC_library", name = "Boards of Canada")
        val playlist =
            YouTubePlaylist(browseId = "VLPL_library", title = "Late night", owner = "Manuel")
        api.libraryPages += YouTubePage(
            listOf(
                YouTubeRow.AlbumRow(album),
                YouTubeRow.ArtistRow(artist),
                YouTubeRow.PlaylistRow(playlist)
            )
        )

        val items = accountLibrary.library(LibrarySection.Albums, offset = 0, limit = 10).items

        assertEquals(listOf("MPREb_library", "UC_library", "VLPL_library"), items.map { it.key.id })
        assertEquals(
            ServiceId.YouTubeMusic,
            (items[0] as io.github.manuelrtsch.sidetrack.Album).service
        )
        assertEquals("Late night", (items[2] as io.github.manuelrtsch.sidetrack.Playlist).name)
    }

    @Test fun `a session without an account never asks YouTube for a library`() = runTest {
        val anonymous = YouTubeMusicCatalog(api = { api })

        val page = anonymous.library(LibrarySection.Liked, offset = 0, limit = 10)

        assertTrue(page.items.isEmpty())
        assertTrue("an anonymous session has no library to ask for", api.libraryCalls.isEmpty())
    }

    @Test fun `a save is a like on the signed-in account`() = runTest {
        accountLibrary.setSaved(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Track, "dQw4w9WgXcQ"),
            saved = true
        )
        accountLibrary.setSaved(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Track, "dQw4w9WgXcQ"),
            saved = false
        )

        assertEquals(listOf("saved dQw4w9WgXcQ=true", "saved dQw4w9WgXcQ=false"), api.writes)
    }

    @Test fun `nothing is written without an account, and the refusal names the account`() = runTest {
        val anonymous = YouTubeMusicCatalog(api = { api })

        val failure =
            runCatching {
                anonymous.setSaved(MediaKey(ServiceId.YouTubeMusic, MediaType.Track, "a"), true)
            }

        assertEquals(
            ServiceFailure.NotConnected,
            (failure.exceptionOrNull() as ServiceException).failure
        )
        assertTrue("a visitor's like would only be refused", api.writes.isEmpty())
    }

    @Test fun `an album is not a thing YouTube Music saves`() = runTest {
        val failure =
            runCatching {
                accountLibrary.setSaved(
                    MediaKey(ServiceId.YouTubeMusic, MediaType.Album, "MPREb1"),
                    true
                )
            }

        assertEquals(
            ServiceFailure.NotAllowed,
            (failure.exceptionOrNull() as ServiceException).failure
        )
        assertTrue(api.writes.isEmpty())
    }

    @Test fun `a refused cookie is forgotten once and reported as an expiry`() = runTest {
        var linked = true
        var forgotten = 0
        val expiring = YouTubeMusicCatalog(
            hasAccount = { linked },
            api = { api },
            onAccountExpired = {
                linked = false
                forgotten++
                true
            }
        )
        api.libraryPages += YouTubePage(listOf(YouTubeRow.Song(row)))
        api.failure = ServiceException(ServiceFailure.AuthenticationExpired, "refused")

        val failure = runCatching {
            expiring.library(LibrarySection.Liked, 0, 10)
        }.exceptionOrNull()

        assertEquals(ServiceFailure.AuthenticationExpired, (failure as ServiceException).failure)
        assertEquals(1, forgotten)
        // The session survives as the anonymous one, so the next read is an empty page, not a second
        // failure: the user is told once, and the app keeps working.
        api.failure = null
        assertTrue(expiring.library(LibrarySection.Liked, 0, 10).items.isEmpty())
        assertEquals(1, forgotten)
    }

    @Test fun `a failure that is not an expiry leaves the account alone`() = runTest {
        var forgotten = 0
        val guarded = YouTubeMusicCatalog(
            hasAccount = { true },
            api = { api },
            onAccountExpired = {
                forgotten++
                true
            }
        )
        api.failure = ServiceException(ServiceFailure.Network, "no route")

        ignoreFailure { guarded.library(LibrarySection.Liked, 0, 10) }

        assertEquals(0, forgotten)
    }

    @Test fun `a signed-out session says so rather than pretending the service is empty`() = runTest {
        val signedOut = YouTubeMusicCatalog { null }

        val search =
            serviceFailure { signedOut.search("roygbiv", setOf(SearchScope.Tracks), 0, 20) }
        assertEquals(ServiceFailure.NotConnected, search.failure)

        // The library answers neutrally: there is no section to page, signed in or not.
        assertTrue(signedOut.library(LibrarySection.Liked, 0, 20).items.isEmpty())
        // A key that is not a collection is refused before anything asks for a client.
        assertNull(
            signedOut.collection(
                MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCnone"),
                0,
                20
            )
        )
    }
}
