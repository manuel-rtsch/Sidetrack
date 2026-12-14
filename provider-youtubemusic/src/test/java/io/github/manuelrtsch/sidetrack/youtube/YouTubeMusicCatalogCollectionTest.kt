package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.PlaylistActions
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Collection pages: album and playlist headers, banner prose, and the token that pages them. */
internal class YouTubeMusicCatalogCollectionTest : YouTubeMusicCatalogTestBase() {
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
}
