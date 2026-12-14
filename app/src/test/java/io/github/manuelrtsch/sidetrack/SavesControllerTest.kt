package io.github.manuelrtsch.sidetrack

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.core.MediaKeys
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.data.MediaLibraryWriter
import io.github.manuelrtsch.sidetrack.playlist.SavedHints
import io.github.manuelrtsch.sidetrack.playlist.SavesController
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The optimistic write is one shape now: the tile moves at once, the service is told after, and a
 * failure moves it back and says why. Both directions come from the same lambda, so a rollback
 * cannot drift from the move it undoes.
 */
@RunWith(AndroidJUnit4::class)
class SavesControllerTest {

    private val track = Track(
        id = "track",
        title = "Track",
        artist = "Artist",
        artistId = "artist",
        albumId = "album",
        artRes = 0,
        durationMs = 180_000L
    )
    private val artist = Artist(id = "artist", name = "Artist", artRes = 0, albumIds = emptyList())

    @Test
    fun `a failed save puts the track back and says why`() = runTest {
        val store = UiStateStore(SidetrackUiState(signedIn = true))
        val controller = controller(store, this, FailingWriter())

        controller.toggleSaved(track)
        // The flip is visible before the write settles, which is what makes the tile responsive.
        assertTrue(store.value.savedTrackIds.isNotEmpty())
        advanceUntilIdle()

        assertTrue(store.value.savedTrackIds.isEmpty())
        assertNotNull(store.value.notice)
    }

    @Test
    fun `a failed follow puts the artist back and says why`() = runTest {
        val store = UiStateStore(SidetrackUiState(signedIn = true))
        val controller = controller(store, this, FailingWriter())

        controller.toggleFollow(artist)
        assertTrue(store.value.followedArtistIds.isNotEmpty())
        advanceUntilIdle()

        assertTrue(store.value.followedArtistIds.isEmpty())
        assertNotNull(store.value.notice)
    }

    @Test
    fun `a successful save keeps the tile and says nothing`() = runTest {
        val store = UiStateStore(SidetrackUiState(signedIn = true))
        val controller = controller(store, this, FailingWriter(fail = false))

        controller.toggleSaved(track)
        advanceUntilIdle()

        // State is keyed by the row's own key, which is what every screen reads back.
        assertEquals(listOf(track.key.encode()), store.value.savedTrackIds.toList())
        assertEquals(null, store.value.notice)
        assertFalse(store.value.runningTasks.any { it is TaskKey.Action })
    }

    @Test
    fun `a result page's membership is read once per item and never awaited`() = runTest {
        val store = UiStateStore(SidetrackUiState(signedIn = true))
        val album = Album(
            id = "album",
            title = "Album",
            artist = "Artist",
            artistId = "artist",
            year = 2024,
            artRes = 0,
            tracks = listOf(track)
        )
        val writer = MembershipWriter(
            savedKeys = setOf(track.key.encode(), album.key.encode()),
            followedKeys = setOf(artist.key.encode())
        )
        val controller = controller(store, this, writer)

        // Fire and forget: the state fills in as the answers arrive, not before.
        controller.lookUpMembership(listOf(track, album, artist))
        assertEquals(emptySet<String>(), store.value.savedTrackIds)
        advanceUntilIdle()

        assertEquals(setOf(track.key.encode()), store.value.savedTrackIds)
        assertEquals(setOf(album.key.encode()), store.value.savedCollectionKeys)
        assertEquals(setOf(artist.key.encode()), store.value.followedArtistIds)
        assertEquals(3, writer.lookups)

        // The state already answers all three, so a second page load asks nothing.
        controller.lookUpMembership(listOf(track, album, artist))
        advanceUntilIdle()
        assertEquals(3, writer.lookups)
    }

    @Test
    fun `an item the user just saved is not asked about again`() = runTest {
        val store = UiStateStore(SidetrackUiState(signedIn = true))
        val writer =
            MembershipWriter(savedKeys = setOf(track.key.encode()), followedKeys = emptySet())
        val controller = controller(store, this, writer)

        controller.toggleSaved(track)
        advanceUntilIdle()
        val afterToggle = writer.lookups

        controller.lookUpMembership(listOf(track))
        advanceUntilIdle()

        assertEquals(
            "the optimistic write already answered for the row",
            afterToggle,
            writer.lookups
        )
    }

    private fun controller(
        store: UiStateStore,
        scope: kotlinx.coroutines.CoroutineScope,
        writer: MediaLibraryWriter
    ): SavesController {
        val mediaKeys = MediaKeys(ServiceId.Navidrome)
        return SavesController(
            store = store,
            writer = writer,
            hints = SavedHints { writer },
            mediaKeys = mediaKeys,
            online = { true },
            scope = scope,
            tasks = TaskRegistry(store, scope)
        )
    }

    private open class FailingWriter(private val fail: Boolean = true) : MediaLibraryWriter {
        override suspend fun isSaved(item: MediaKey): Boolean? = null
        override suspend fun isFollowed(artist: MediaKey): Boolean? = null
        override suspend fun setSaved(item: MediaKey, saved: Boolean) {
            if (fail) error("offline")
        }

        override suspend fun setFollowed(artist: MediaKey, followed: Boolean) {
            if (fail) error("offline")
        }

        override suspend fun addToPlaylist(playlist: MediaKey, item: MediaItem): Int? = null
        override suspend fun removeFromPlaylist(playlist: MediaKey, item: MediaItem, index: Int?) =
            Unit
        override suspend fun renamePlaylist(playlist: MediaKey, name: String): Boolean = false
        override suspend fun deletePlaylist(playlist: MediaKey): Boolean = false
        override suspend fun createPlaylist(name: String, seed: List<MediaKey>): Playlist? = null
    }

    /** Answers membership from fixed sets and counts the questions, so a lookup can be asserted. */
    private class MembershipWriter(
        private val savedKeys: Set<String>,
        private val followedKeys: Set<String>
    ) : FailingWriter(fail = false) {
        var lookups = 0

        override suspend fun isSaved(item: MediaKey): Boolean? {
            lookups += 1
            return item.encode() in savedKeys
        }

        override suspend fun isFollowed(artist: MediaKey): Boolean? {
            lookups += 1
            return artist.encode() in followedKeys
        }
    }
}
