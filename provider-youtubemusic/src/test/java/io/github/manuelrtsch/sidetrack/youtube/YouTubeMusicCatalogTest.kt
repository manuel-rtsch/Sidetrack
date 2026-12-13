package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.PlaylistActions
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The YouTube Music catalog against a faked API: what a row becomes, how the token chain pages, what
 * the catalog refuses to claim, and how a request failure reaches the UI.
 *
 * Everything here is the part that would otherwise only be observable on a phone with a network. The
 * paging tests matter most: YouTube Music pages by continuation token, so an offset is not a
 * parameter, it is a walk the catalog has to remember having done.
 */
class YouTubeMusicCatalogTest {

    private val api = FakeMusicApi()
    private val catalog = YouTubeMusicCatalog { api }

    /** The same fake, read as a session that carries an account: the library needs one. */
    private val accountLibrary = YouTubeMusicCatalog(hasAccount = { true }, api = { api })

    private val row = YouTubeTrack(
        videoId = "dQw4w9WgXcQ",
        title = "ROYGBIV",
        artist = "Boards of Canada",
        album = "Music Has the Right to Children",
        durationText = "4:06",
        artUrl = "https://lh3.googleusercontent.com/cover",
        artistBrowseId = "UCboards",
        albumBrowseId = "MPREbroys"
    )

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

    @Test fun `an album page opens with its header and its tracks`() = runTest {
        api.collectionPages += YouTubeCollectionPage(
            head = YouTubeCollectionHead(
                title = "Toto IV",
                subtitle = "Album • 1982",
                artist = "Toto",
                artistBrowseId = "UCtoto",
                artUrl = "https://toto",
                trackCount = 10
            ),
            tracks = YouTubePage(listOf(row.copy(album = "", albumBrowseId = null)))
        )

        val collection = catalog.collection(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Album, "MPREbtoto"),
            0,
            20
        )!!

        assertEquals(CollectionType.Album, collection.type)
        assertEquals("MPREbtoto", collection.id)
        assertEquals("Toto IV", collection.title)
        assertEquals("Album • 1982", collection.subtitle)
        assertEquals("UCtoto", collection.artistId)
        assertEquals(10, collection.totalItems)
        assertFalse(collection.hasMore)
        // A collection on this branch can be neither saved nor edited.
        assertFalse(collection.saveable)
        assertNull(collection.playlistActions)
        // The album id is the page's, because the row inside it does not repeat its own album.
        assertEquals("MPREbtoto", (collection.items.single() as Track).albumId)
    }

    @Test fun `a playlist page reports it is one and that it cannot be edited`() = runTest {
        api.collectionPages += YouTubeCollectionPage(
            head = YouTubeCollectionHead(title = "A mix", trackCount = 17),
            tracks = YouTubePage(listOf(row.copy(album = "", albumBrowseId = null)))
        )

        val collection = catalog.collection(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Playlist, "VLPLone"),
            0,
            20
        )!!

        assertEquals(CollectionType.Playlist, collection.type)
        assertEquals(PlaylistActions.None, collection.playlistActions)
        assertFalse(collection.saveable)
        assertEquals("", (collection.items.single() as Track).albumId)
        // The banner named no running time, so the page says nothing rather than summing one row.
        assertNull(collection.totalDurationMs)
    }

    @Test fun `a playlist banner's running time rides on the page whatever it holds`() = runTest {
        api.collectionPages += YouTubeCollectionPage(
            head = YouTubeCollectionHead(
                title = "A mix",
                trackCount = 17,
                durationText = "1 hour, 44 minutes"
            ),
            tracks = YouTubePage(listOf(row))
        )

        val collection = catalog.collection(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Playlist, "VLPLone"),
            0,
            1
        )!!

        // One row is loaded and the page still knows the whole playlist's time: nothing is summed.
        assertEquals(1, collection.items.size)
        assertEquals(6_240_000L, collection.totalDurationMs)
    }

    @Test fun `a banner's running time is read as prose`() = runTest {
        val cases = listOf(
            "1 hour, 44 minutes" to 6_240_000L,
            "45 minutes" to 2_700_000L,
            // YouTube drops the minutes when they are zero, and a short album totals in seconds.
            "2 hours" to 7_200_000L,
            "4 minutes, 50 seconds" to 290_000L
        )
        for ((text, expected) in cases) {
            val fake = FakeMusicApi()
            fake.collectionPages += YouTubeCollectionPage(
                head = YouTubeCollectionHead(title = "A mix", durationText = text),
                tracks = YouTubePage(listOf(row))
            )
            val page = YouTubeMusicCatalog { fake }
                .collection(
                    MediaKey(ServiceId.YouTubeMusic, MediaType.Playlist, "VLPLone"),
                    0,
                    20
                )!!
            assertEquals(text, expected, page.totalDurationMs)
        }
    }

    @Test fun `a collection's second page asks with the token and keeps the header`() = runTest {
        api.collectionPages += YouTubeCollectionPage(
            head = YouTubeCollectionHead(title = "Toto IV", artist = "Toto"),
            tracks = YouTubePage(listOf(row.copy(videoId = "one")), continuation = "more")
        )
        api.collectionPages += YouTubeCollectionPage(
            head = null,
            tracks = YouTubePage(listOf(row.copy(videoId = "two")), continuation = null)
        )

        val key = MediaKey(ServiceId.YouTubeMusic, MediaType.Album, "MPREbtoto")
        catalog.collection(key, 0, 1)
        val second = catalog.collection(key, 1, 1)!!

        assertEquals("two", (second.items.single() as Track).id)
        // The header only arrives with the first answer, so the catalog remembers it.
        assertEquals("Toto IV", second.title)
        assertEquals(listOf(null, "more"), api.collectionCalls.map { it.second })
    }

    @Test fun `a key that is not an album or a playlist has no collection`() = runTest {
        assertNull(
            catalog.collection(
                MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCboards"),
                0,
                20
            )
        )
        assertEquals(0, api.collectionCalls.size)
    }

    @Test fun `an artist page becomes an artist, a discography and a top list`() = runTest {
        api.artistPage = YouTubeArtistPage(
            artist = YouTubeArtist("UCboards", "Boards of Canada", "https://boards"),
            topTracks = listOf(row.copy(videoId = "a"), row.copy(videoId = "b")),
            albums = listOf(
                YouTubeAlbum("MPREb1", "Music Has the Right to Children", year = 1998),
                YouTubeAlbum("MPREb2", "Geogaddi", year = 2002)
            )
        )
        val key = MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCboards")

        val artist = catalog.artist(key)!!
        assertEquals("Boards of Canada", artist.name)
        assertEquals(listOf("MPREb1", "MPREb2"), artist.albumIds)
        assertEquals(2, artist.albumCount)

        val albums = catalog.albums(key, 0, 20)
        assertEquals(
            listOf("Music Has the Right to Children", "Geogaddi"),
            albums.items.map {
                it.title
            }
        )
        assertFalse(albums.hasMore)

        val top = catalog.topTracks(key, 0, 20)
        assertEquals(listOf("a", "b"), top.items.map { it.id })
        assertFalse(top.hasMore)

        // One page, one request: the carousels are most of the answer, so it is fetched once.
        assertEquals(1, api.artistCalls)
    }

    @Test fun `an artist's whole catalogue is the playlist the shortlist links to`() = runTest {
        val shelf = (1..CATALOG_PAGE_SIZE).map { row.copy(videoId = "songs$it") }
        api.artistPage = YouTubeArtistPage(
            artist = YouTubeArtist("UCboards", "Boards of Canada"),
            topTracks = listOf(row.copy(videoId = "a")),
            songsPlaylistId = "VLOLAK5uy_boards"
        )
        api.collectionPages +=
            YouTubeCollectionPage(null, YouTubePage(shelf, continuation = "songs-2"))
        api.collectionPages +=
            YouTubeCollectionPage(null, YouTubePage(listOf(row.copy(videoId = "last"))))
        val key = MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCboards")

        val first = catalog.artistSongs(key, offset = 0, limit = CATALOG_PAGE_SIZE)
        val second = catalog.artistSongs(key, offset = CATALOG_PAGE_SIZE, limit = CATALOG_PAGE_SIZE)

        assertEquals(CATALOG_PAGE_SIZE, first.items.size)
        assertTrue("the shelf answered a token, so there is more", first.hasMore)
        assertEquals(listOf("last"), second.items.map { it.id })
        assertFalse(second.hasMore)
        // The shortlist heading's playlist is opened like any other collection and pages on its token.
        assertEquals(
            listOf("VLOLAK5uy_boards" to null, "VLOLAK5uy_boards" to "songs-2"),
            api.collectionCalls
        )
        // The artist page itself is still fetched once, however many pages of songs follow.
        assertEquals(1, api.artistCalls)
    }

    @Test fun `an artist page without a catalogue playlist answers no songs`() = runTest {
        api.artistPage = YouTubeArtistPage(artist = YouTubeArtist("UCboards", "Boards of Canada"))

        val page = catalog.artistSongs(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCboards"),
            0,
            20
        )

        assertTrue(page.items.isEmpty())
        assertFalse("nothing links to a catalogue, so nothing is asked for", page.hasMore)
        assertTrue(api.collectionCalls.isEmpty())
    }

    @Test fun `an extraction asks for the quality the settings hold`() = runTest {
        var quality = AudioQuality.Normal
        val settingAware = YouTubeMusicCatalog(audioQuality = { quality }, api = { api })
        api.stream = stream("https://media")

        settingAware.resolvePlaybackSource(track())

        assertEquals(AudioQuality.Normal, api.resolvedQuality)
        quality = AudioQuality.VeryHigh
        settingAware.resolvePlaybackSource(track())
        assertEquals(AudioQuality.VeryHigh, api.resolvedQuality)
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

    @Test fun `a removal uses the entry id the page carried, not the video id`() = runTest {
        val playlist = "VLPLtoto"
        api.collectionPages += api.pageOf(
            row.copy(videoId = "a", setVideoId = "entry-a"),
            row.copy(videoId = "b", setVideoId = "entry-b1"),
            row.copy(videoId = "b", setVideoId = "entry-b2")
        )
        accountLibrary.collection(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Playlist, playlist),
            0,
            CATALOG_PAGE_SIZE
        )

        // Without an index a removal takes the copy an Undo of an add would have made: the last one.
        accountLibrary.playlistTransport.removeFromPlaylist(playlist, "b", index = null)

        assertEquals(listOf("removed b (entry-b2) from $playlist"), api.writes)
    }

    @Test fun `a removal by index takes that occurrence, and the page is read again afterwards`() =
        runTest {
            val playlist = "VLPLtoto"
            api.collectionPages += api.pageOf(
                row.copy(videoId = "b", setVideoId = "entry-b1"),
                row.copy(videoId = "b", setVideoId = "entry-b2")
            )
            val key = MediaKey(ServiceId.YouTubeMusic, MediaType.Playlist, playlist)
            accountLibrary.collection(key, 0, CATALOG_PAGE_SIZE)

            accountLibrary.playlistTransport.removeFromPlaylist(playlist, "b", index = 0)

            // Row zero of the two copies of `b`: the first entry, not the last one.
            assertEquals(listOf("removed b (entry-b1) from $playlist"), api.writes)
            // The write dropped the page it changed, so opening it again asks YouTube rather than
            // replaying the rows from before the edit.
            accountLibrary.collection(key, 0, CATALOG_PAGE_SIZE)
            assertEquals(2, api.collectionCalls.size)
        }

    @Test fun `an entry the page never printed is refused instead of guessed`() = runTest {
        val failure = runCatching {
            accountLibrary.playlistTransport.removeFromPlaylist(
                "VLPLtoto",
                "never-seen",
                index = null
            )
        }

        assertEquals(
            ServiceFailure.Unknown,
            (failure.exceptionOrNull() as ServiceException).failure
        )
        assertTrue(api.writes.isEmpty())
    }

    @Test fun `a created playlist is seeded and addressed like a listed one`() = runTest {
        val created = accountLibrary.createPlaylist(
            "Late night",
            listOf(MediaKey(ServiceId.YouTubeMusic, MediaType.Track, "a"))
        )!!

        assertEquals("VLPLnew", created.id)
        assertEquals("Late night", created.name)
        assertEquals(ServiceId.YouTubeMusic, created.service)
        assertEquals(listOf("created Late night", "added a to VLPLnew"), api.writes)
    }

    @Test fun `renaming and deleting a playlist go through the same transport`() = runTest {
        accountLibrary.playlistTransport.renamePlaylist("VLPLtoto", "Morning")
        accountLibrary.playlistTransport.deletePlaylist("VLPLtoto")

        assertEquals(listOf("renamed VLPLtoto=Morning", "deleted VLPLtoto"), api.writes)
    }

    @Test fun `a write the service refuses is reported as a refusal`() = runTest {
        api.failure = ServiceException(ServiceFailure.NotAllowed, "That playlist is not yours")

        val failure =
            runCatching { accountLibrary.playlistTransport.addToPlaylist("VLPLtoto", "a") }

        assertEquals(
            ServiceFailure.NotAllowed,
            (failure.exceptionOrNull() as ServiceException).failure
        )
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

        runCatching { guarded.library(LibrarySection.Liked, 0, 10) }

        assertEquals(0, forgotten)
    }

    @Test fun `an artist page that answers nothing is not an artist`() = runTest {
        assertNull(catalog.artist(MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCnone")))
    }

    @Test fun `radio is the queue around a track`() = runTest {
        api.radioPages += YouTubePage(listOf(row.copy(videoId = "a"), row.copy(videoId = "b")))

        val page = catalog.radio(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Track, "dQw4w9WgXcQ"),
            0,
            20
        )

        assertEquals(listOf("a", "b"), page.items.map { it.id })
        assertEquals(listOf(YouTubeStation("RDAMVMdQw4w9WgXcQ", "dQw4w9WgXcQ")), api.radioCalls)
    }

    @Test fun `an artist's radio is the station its page names`() = runTest {
        api.artistPage = YouTubeArtistPage(
            artist = YouTubeArtist("UCboards", "Boards of Canada"),
            radio = YouTubeStation("RDEMboards", videoId = "seed", params = "wAEB")
        )
        api.radioPages += YouTubePage(listOf(row.copy(videoId = "a")))

        val page = catalog.radio(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCboards"),
            0,
            20
        )

        assertEquals(listOf("a"), page.items.map { it.id })
        assertEquals(
            listOf(YouTubeStation("RDEMboards", videoId = "seed", params = "wAEB")),
            api.radioCalls
        )
    }

    @Test fun `an artist page with no radio button has no station`() = runTest {
        api.artistPage = YouTubeArtistPage(artist = YouTubeArtist("UCnone", "Nobody"), radio = null)

        assertTrue(
            catalog.radio(
                MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCnone"),
                0,
                20
            ).items.isEmpty()
        )
        assertTrue(api.radioCalls.isEmpty())
    }

    @Test fun `radio refuses a seed it has no station for`() = runTest {
        assertTrue(
            catalog.radio(
                MediaKey(ServiceId.YouTubeMusic, MediaType.Album, "MPREb"),
                0,
                20
            ).items.isEmpty()
        )
        assertTrue(api.radioCalls.isEmpty())
    }

    @Test fun `resolves a video id to a playable source`() = runTest {
        api.stream = stream("https://rr8---sn.googlevideo.com/videoplayback?expire=1")

        val source = catalog.resolvePlaybackSource(track())

        assertEquals("https://rr8---sn.googlevideo.com/videoplayback?expire=1", source.uri)
        assertEquals("dQw4w9WgXcQ", api.resolved)
    }

    @Test fun `a stream with no url is refused instead of handed to the player`() = runTest {
        api.stream = stream(null, note = SABR_REFUSAL)

        val failure = serviceFailure { catalog.resolvePlaybackSource(track()) }

        assertEquals(ServiceFailure.TrackUnavailable, failure.failure)
        assertEquals(SABR_REFUSAL, failure.message)
    }

    @Test fun `a request failure becomes a network failure`() = runTest {
        api.failure = java.io.IOException("connection reset")

        val search = serviceFailure { catalog.search("roygbiv", setOf(SearchScope.Tracks), 0, 20) }
        assertEquals(ServiceFailure.Network, search.failure)
        assertEquals("Couldn't search YouTube Music", search.message)

        val collection =
            serviceFailure {
                catalog.collection(MediaKey(ServiceId.YouTubeMusic, MediaType.Album, "x"), 0, 20)
            }
        assertEquals("Couldn't open this album", collection.message)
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

    private fun track() = Track(
        id = "dQw4w9WgXcQ",
        title = "ROYGBIV",
        artist = "Boards of Canada",
        artistId = "Boards of Canada",
        albumId = "",
        artRes = 0,
        durationMs = 246_000L,
        service = ServiceId.YouTubeMusic
    )

    private fun stream(url: String?, note: String = "") = YouTubeStream(
        videoId = "dQw4w9WgXcQ",
        source = url?.let { PlaybackSource(id = "dQw4w9WgXcQ", uri = it) },
        transport = if (url == null) "none" else "direct",
        mimeType = "audio/webm",
        codecs = "opus",
        bitrate = 146_000,
        clientName = "VISIONOS",
        expiresInSeconds = 21_600,
        note = note
    )

    /** The failure the UI would map to copy, or a failed assertion when nothing was thrown. */
    private suspend fun serviceFailure(block: suspend () -> Unit): ServiceException {
        try {
            block()
        } catch (e: ServiceException) {
            return e
        }
        throw AssertionError("expected a ServiceException")
    }

    /** The duration mapping is the catalog's own, so it is checked through the public read. */
    private suspend fun durationOf(text: String?): Long {
        api.searchPages.clear()
        api.searchPages += YouTubePage(listOf(YouTubeRow.Song(row.copy(durationText = text))))
        return catalog.search(
            "roygbiv+$text",
            setOf(SearchScope.Tracks),
            0,
            20
        ).tracks.single().durationMs
    }
}

/**
 * A [MusicApi] that answers with queued pages and counts what it was asked.
 *
 * Each call consumes the next queued answer, which is what makes the token chain observable: a test
 * can assert both what the catalog returned and which token it asked with.
 */
internal class FakeMusicApi : MusicApi {
    val searchPages = mutableListOf<YouTubePage<YouTubeRow>>()
    val collectionPages = mutableListOf<YouTubeCollectionPage>()
    val radioPages = mutableListOf<YouTubePage<YouTubeTrack>>()
    val libraryPages = mutableListOf<YouTubePage<YouTubeRow>>()
    var artistPage: YouTubeArtistPage? = null
    var stream: YouTubeStream? = null
    var failure: Exception? = null
    var resolved: String? = null

    val searchCalls = mutableListOf<Pair<SearchScope, String?>>()
    val collectionCalls = mutableListOf<Pair<String, String?>>()
    val radioCalls = mutableListOf<YouTubeStation>()
    val libraryCalls = mutableListOf<Pair<LibrarySection, String?>>()
    var artistCalls: Int = 0
        private set

    override suspend fun search(
        query: String,
        scope: SearchScope,
        continuation: String?
    ): YouTubePage<YouTubeRow> {
        failure?.let { throw it }
        searchCalls += scope to continuation
        return searchPages.removeFirstOrNull() ?: YouTubePage()
    }

    override suspend fun collection(
        browseId: String,
        continuation: String?
    ): YouTubeCollectionPage {
        failure?.let { throw it }
        collectionCalls += browseId to continuation
        return collectionPages.removeFirstOrNull() ?: YouTubeCollectionPage(null, YouTubePage())
    }

    override suspend fun artist(browseId: String): YouTubeArtistPage? {
        failure?.let { throw it }
        artistCalls++
        return artistPage
    }

    override suspend fun radio(
        station: YouTubeStation,
        continuation: String?
    ): YouTubePage<YouTubeTrack> {
        failure?.let { throw it }
        radioCalls += station
        return radioPages.removeFirstOrNull() ?: YouTubePage()
    }

    override suspend fun library(
        section: LibrarySection,
        continuation: String?
    ): YouTubePage<YouTubeRow> {
        failure?.let { throw it }
        libraryCalls += section to continuation
        return libraryPages.removeFirstOrNull() ?: YouTubePage()
    }

    val writes = mutableListOf<String>()

    /** One collection page carrying [tracks], for the writes that need the entry ids a page prints. */
    fun pageOf(vararg tracks: YouTubeTrack) =
        YouTubeCollectionPage(null, YouTubePage(tracks.toList()))

    override suspend fun setSaved(videoId: String, saved: Boolean) {
        failure?.let { throw it }
        writes += "saved $videoId=$saved"
    }

    override suspend fun setFollowed(channelId: String, followed: Boolean) {
        writes += "followed $channelId=$followed"
    }

    override suspend fun createPlaylist(title: String): String? {
        failure?.let { throw it }
        writes += "created $title"
        return "PLnew"
    }

    override suspend fun addToPlaylist(playlistId: String, videoId: String) {
        failure?.let { throw it }
        writes += "added $videoId to $playlistId"
    }

    override suspend fun removeFromPlaylist(
        playlistId: String,
        videoId: String,
        setVideoId: String
    ) {
        failure?.let { throw it }
        writes += "removed $videoId ($setVideoId) from $playlistId"
    }

    override suspend fun renamePlaylist(playlistId: String, title: String) {
        failure?.let { throw it }
        writes += "renamed $playlistId=$title"
    }

    override suspend fun deletePlaylist(playlistId: String) {
        failure?.let { throw it }
        writes += "deleted $playlistId"
    }

    var resolvedQuality: AudioQuality? = null

    override suspend fun resolve(videoId: String, quality: AudioQuality): YouTubeStream {
        resolved = videoId
        resolvedQuality = quality
        failure?.let { throw it }
        return stream
            ?: YouTubeStream(
                videoId,
                null,
                "none",
                null,
                null,
                null,
                "none",
                null,
                "no playable stream"
            )
    }

    override fun close() = Unit
}
