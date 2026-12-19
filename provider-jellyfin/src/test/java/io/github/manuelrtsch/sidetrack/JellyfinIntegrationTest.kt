package io.github.manuelrtsch.sidetrack

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.github.manuelrtsch.sidetrack.auth.SdkJellyfinAuthenticator
import io.github.manuelrtsch.sidetrack.auth.normalizeJellyfinServerUrl
import io.github.manuelrtsch.sidetrack.data.JellyfinKind
import io.github.manuelrtsch.sidetrack.data.SdkJellyfinApi
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Opt-in smoke test against a real Jellyfin server with a music library.
 *
 * `JELLYFIN_TEST_URL=http://127.0.0.1:8096 JELLYFIN_TEST_USER=... JELLYFIN_TEST_PASSWORD=...`
 *
 * Skips without those variables, so CI and normal local runs stay offline.
 */
@RunWith(RobolectricTestRunner::class)
class JellyfinIntegrationTest {
    private val baseUrl = System.getenv("JELLYFIN_TEST_URL").orEmpty()
    private val username = System.getenv("JELLYFIN_TEST_USER").orEmpty()
    private val password = System.getenv("JELLYFIN_TEST_PASSWORD").orEmpty()

    /**
     * The SDK builds its `DeviceInfo` from `Settings.Global.DEVICE_NAME` and
     * `Settings.Secure.ANDROID_ID`, and it requires the id; Robolectric leaves the id null, so
     * `createJellyfin` threw a `NullPointerException` before any request was made and this suite
     * could never run — even with the env vars set. Stating both here is what makes the only
     * end-to-end verification of this adapter (D14) actually executable.
     */
    @Before fun stateADevice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putString(
            context.contentResolver,
            Settings.Global.DEVICE_NAME,
            "Sidetrack Test Phone"
        )
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID,
            "sidetrack-test-device"
        )
    }

    private fun requireServer() {
        assumeTrue(
            "Set JELLYFIN_TEST_URL/USER/PASSWORD to run this test",
            baseUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
        )
    }

    private suspend fun api(): SdkJellyfinApi {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val credentials = SdkJellyfinAuthenticator(context).signIn(
            normalizeJellyfinServerUrl(baseUrl),
            username,
            password
        )
        return SdkJellyfinApi(context, credentials)
    }

    @Test fun `reads albums tracks and search from a real server`() = runTest {
        requireServer()
        val api = api()

        val albums = api.albums(0, 5)
        assumeTrue(
            "The account has no album in its favourite/library view",
            albums.items.isNotEmpty()
        )
        val album = albums.items.first()
        assertTrue(album.name.isNotBlank())

        val tracks = api.albumTracks(album.id, 0, 10)
        assertTrue(tracks.items.isNotEmpty())
        val track = tracks.items.first()
        assertTrue(track.name.isNotBlank())
        assertTrue((track.runTimeTicks ?: 0L) > 0L)

        // The query decides the ranking, so it has to match the kind being asserted. Asking for a
        // track title and demanding an `Audio` hint asks the server to do what the search is for;
        // asking with an album's name and demanding `Audio` asked it to rank a track above the
        // album that owns that exact name, which a healthy library does not do — that assertion
        // failed against the reference server, not because the adapter was wrong. Both kinds are
        // still pinned, because `JellyfinCatalog.search` fills `tracks` and `albums` by kind and a
        // wrong mapping empties a whole section.
        val byTrack = api.search(track.name, setOf(SearchScope.Tracks), 0, 5)
        assertTrue(
            "Searching the track title '${track.name}' returned no hint",
            byTrack.hints.isNotEmpty()
        )
        assertTrue(byTrack.hints.all { it.kind == JellyfinKind.Audio })

        val byAlbum = api.search(album.name, setOf(SearchScope.Albums), 0, 5)
        assertTrue(
            "Searching the album name '${album.name}' returned no hint",
            byAlbum.hints.isNotEmpty()
        )
        assertTrue(byAlbum.hints.all { it.kind == JellyfinKind.Album })
    }

    /** A books library's `AudioBook` items are the tracks the Audiobooks category reads. */
    @Test fun `reads an audiobook from a books library as a track`() = runTest {
        requireServer()
        val api = api()
        val book = api.audiobooks(0, 1).items.firstOrNull()
        assumeTrue("The account has no audiobook in its library view", book != null)

        assertEquals(JellyfinKind.Audio, book!!.kind)
        assertTrue((book.runTimeTicks ?: 0L) > 0L)

        val detail = api.item(book.id)
        assertNotNull(detail)
        val found = api.search(book.name, setOf(SearchScope.Tracks), 0, 10)
        assertTrue(
            "Searching the audiobook title '${book.name}' returned no hint in the Tracks scope",
            found.hints.any { it.kind == JellyfinKind.Audio }
        )
    }

    /**
     * Chapters are item metadata, not stream metadata: the list only carries them because the
     * query asks for `fields=Chapters`, and the item detail answers them without being asked
     * (both measured on 12.4). A library without a chaptered audiobook skips this case.
     */
    @Test fun `an audiobook carries its chapters from the list and the item detail`() = runTest {
        requireServer()
        val api = api()
        val listed = api.audiobooks(0, 10).items.firstOrNull()
        assumeTrue("The account has no audiobook in its library view", listed != null)

        val detail = api.item(listed!!.id)
        assertNotNull(detail)
        // A book without chapters on the server (a plain audio file, say) is not this case.
        assumeTrue("The account's audiobook has no chapters", detail!!.chapters.isNotEmpty())

        // The list row already carries them: that is what lets a queued book step chapters, and
        // the detail must agree rather than answer a different set.
        assertTrue(listed.chapters.isNotEmpty())
        assertEquals(detail.chapters, listed.chapters)
        // The mapping sorts by start, so the list is ordered and the first chapter is the earliest.
        assertEquals(listed.chapters.minOf { it.startMs }, listed.chapters.first().startMs)
    }

    @Test fun `resolves a stream URL that answers with audio bytes and the auth header`() = runTest {
        requireServer()
        val api = api()
        val albums = api.albums(0, 5)
        assumeTrue(albums.items.isNotEmpty())
        val tracks = api.albumTracks(albums.items.first().id, 0, 1)
        assumeTrue(tracks.items.isNotEmpty())
        val track = tracks.items.first()

        val info = api.playback(track.id, maxStreamingBitrate = 320)
        assertTrue(info.url.startsWith("http"))

        val connection = URL(info.url).openConnection() as HttpURLConnection
        info.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        try {
            assertEquals(HttpURLConnection.HTTP_OK, connection.responseCode)
            val bytes = connection.inputStream.use { it.readBytes() }
            assertTrue("Expected audio, got ${bytes.size} bytes", bytes.size > 1_000)
        } finally {
            connection.disconnect()
        }

        val artUrl = api.imageUrl(track.artItemId, track.imageTag)
        assertFalse(artUrl.isBlank())
    }
}
