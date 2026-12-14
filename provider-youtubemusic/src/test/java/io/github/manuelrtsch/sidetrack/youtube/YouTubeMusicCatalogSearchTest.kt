package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.PlaylistActions
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search: what a row becomes, how the token chain pages, and what the catalog caches. */
internal class YouTubeMusicCatalogSearchTest : YouTubeMusicCatalogTestBase() {
    @Test fun `maps a song row onto a track with the links the row carried`() = runTest {
        api.searchPages += YouTubePage(listOf(YouTubeRow.Song(row)))

        val results = catalog.search("roygbiv", setOf(SearchScope.Tracks), offset = 0, limit = 20)

        val track = results.tracks.single()
        assertEquals("dQw4w9WgXcQ", track.id)
        assertEquals("ROYGBIV", track.title)
        assertEquals("Boards of Canada", track.artist)
        assertEquals("UCboards", track.artistId)
        assertEquals("MPREbroys", track.albumId)
        assertEquals(246_000L, track.durationMs)
        assertEquals("https://lh3.googleusercontent.com/cover", track.artUrl)
        assertEquals(ServiceId.YouTubeMusic, track.service)
        assertEquals(MediaKey(ServiceId.YouTubeMusic, MediaType.Track, "dQw4w9WgXcQ"), track.key)
        assertTrue(track.playable)
    }

    @Test fun `maps the other three scopes onto albums, artists and playlists`() = runTest {
        api.searchPages += YouTubePage(
            listOf(
                YouTubeRow.AlbumRow(
                    YouTubeAlbum(
                        browseId = "MPREbroys",
                        title = "Music Has the Right to Children",
                        artist = "Boards of Canada",
                        artistBrowseId = "UCboards",
                        year = 1998,
                        artUrl = "https://cover"
                    )
                )
            )
        )
        api.searchPages +=
            YouTubePage(listOf(YouTubeRow.ArtistRow(YouTubeArtist("UCboards", "Boards of Canada"))))
        api.searchPages += YouTubePage(
            listOf(
                YouTubeRow.PlaylistRow(
                    YouTubePlaylist("VLPLone", "A mix", owner = "someone", trackCount = 17)
                )
            )
        )

        val albums = catalog.search("boards", setOf(SearchScope.Albums), 0, 20).albums.single()
        val artists = catalog.search("boards", setOf(SearchScope.Artists), 0, 20).artists.single()
        val playlists = catalog.search(
            "boards",
            setOf(SearchScope.Playlists),
            0,
            20
        ).playlists.single()

        assertEquals("MPREbroys", albums.id)
        assertEquals("UCboards", albums.artistId)
        assertEquals(1998, albums.year)
        // A row is a link, not a tracklist: the rows arrive when the page is opened.
        assertTrue(albums.tracks.isEmpty())
        assertEquals(ServiceId.YouTubeMusic, albums.service)

        assertEquals("UCboards", artists.id)
        assertEquals("Boards of Canada", artists.name)

        assertEquals("VLPLone", playlists.id)
        assertEquals("A name is not a tracklist either", "A mix", playlists.name)
        assertEquals(17, playlists.trackCount)
        assertEquals(PlaylistActions.None, playlists.actions)
    }

    @Test fun `a scope that was not asked for is not requested`() = runTest {
        val albums = catalog.search("roygbiv", setOf(SearchScope.Albums), 0, 20)

        assertTrue(albums.tracks.isEmpty())
        // One request, for the scope that was asked: the other three shelves are never fetched.
        assertEquals(listOf(SearchScope.Albums), api.searchCalls.map { it.first })

        assertTrue(catalog.search("   ", setOf(SearchScope.Tracks), 0, 20).tracks.isEmpty())
        assertEquals(1, api.searchCalls.size)
    }

    @Test fun `asks for at least one page so a short limit still fills a screen`() = runTest {
        api.searchPages += YouTubePage(listOf(YouTubeRow.Song(row)))

        catalog.search("roygbiv", setOf(SearchScope.Tracks), offset = 0, limit = 1)

        assertEquals(1, api.searchCalls.size)
    }

    @Test fun `walks the continuation chain instead of pretending an offset exists`() = runTest {
        api.searchPages += YouTubePage(listOf(YouTubeRow.Song(row)), continuation = "page2")
        api.searchPages +=
            YouTubePage(listOf(YouTubeRow.Song(row.copy(videoId = "second"))), continuation = null)

        val results = catalog.search("roygbiv", setOf(SearchScope.Tracks), offset = 0, limit = 20)

        // One screen's worth, fetched by following the token: the shelf answered one row at a time.
        assertEquals(listOf("dQw4w9WgXcQ", "second"), results.tracks.map { it.id })
        assertEquals(listOf(null, "page2"), api.searchCalls.map { it.second })
    }

    @Test fun `a row a continuation repeats is not shown twice`() = runTest {
        api.searchPages += YouTubePage(listOf(YouTubeRow.Song(row)), continuation = "page2")
        api.searchPages += YouTubePage(
            listOf(YouTubeRow.Song(row), YouTubeRow.Song(row.copy(videoId = "fresh"))),
            continuation = null
        )

        val results = catalog.search("roygbiv", setOf(SearchScope.Tracks), offset = 0, limit = 20)

        assertEquals(listOf("dQw4w9WgXcQ", "fresh"), results.tracks.map { it.id })
    }

    @Test fun `a screen already fetched is not fetched again`() = runTest {
        api.searchPages += YouTubePage(listOf(YouTubeRow.Song(row)), continuation = null)

        catalog.search("roygbiv", setOf(SearchScope.Tracks), offset = 0, limit = 20)
        catalog.search("roygbiv", setOf(SearchScope.Tracks), offset = 0, limit = 20)

        assertEquals(1, api.searchCalls.size)
    }

    @Test fun `an offset past the window walks the chain forward`() = runTest {
        val size = CATALOG_PAGE_SIZE
        api.searchPages +=
            YouTubePage(
                (1..size).map {
                    YouTubeRow.Song(row.copy(videoId = "row$it"))
                },
                continuation = "page2"
            )
        api.searchPages +=
            YouTubePage(
                (size + 1..size * 2).map {
                    YouTubeRow.Song(row.copy(videoId = "row$it"))
                },
                continuation = null
            )

        val first = catalog.search("roygbiv", setOf(SearchScope.Tracks), offset = 0, limit = size)
        val second = catalog.search(
            "roygbiv",
            setOf(SearchScope.Tracks),
            offset = size,
            limit = size
        )

        assertEquals(size, first.tracks.size)
        assertEquals("row${size + 1}", second.tracks.first().id)
        assertEquals(listOf(null, "page2"), api.searchCalls.map { it.second })
    }

    @Test fun `a scope with no continuation stops asking`() = runTest {
        api.searchPages += YouTubePage(listOf(YouTubeRow.Song(row)), continuation = null)

        val page = catalog.search(
            "roygbiv",
            setOf(SearchScope.Tracks),
            offset = 0,
            limit = CATALOG_PAGE_SIZE
        )
        catalog.search(
            "roygbiv",
            setOf(SearchScope.Tracks),
            offset = CATALOG_PAGE_SIZE,
            limit = CATALOG_PAGE_SIZE
        )

        assertEquals(1, page.tracks.size)
        assertEquals(1, api.searchCalls.size)
    }

    @Test fun `a row without a duration cannot claim one`() = runTest {
        assertEquals(3_723_000L, durationOf("1:02:03"))
        assertEquals(246_000L, durationOf("4:06"))
        assertEquals(0L, durationOf(null))
        assertEquals(0L, durationOf("live"))
    }

    @Test fun `a row with no artist link still names its artist`() = runTest {
        api.searchPages += YouTubePage(listOf(YouTubeRow.Song(row.copy(artistBrowseId = null))))

        val track = catalog.search("roygbiv", setOf(SearchScope.Tracks), 0, 20).tracks.single()

        assertEquals("Boards of Canada", track.artistId)
        assertNotNull(track.artist)
    }
}
