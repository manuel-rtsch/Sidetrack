package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Playlist writes: what the transport sends, what it refuses, and what it records. */
internal class YouTubeMusicCatalogTransportTest : YouTubeMusicCatalogTestBase() {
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
}
