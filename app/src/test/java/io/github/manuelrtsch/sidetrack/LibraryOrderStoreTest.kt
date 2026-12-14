package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.manuelrtsch.sidetrack.library.FileLibraryOrderStore
import io.github.manuelrtsch.sidetrack.library.InMemoryLibraryOrderStore
import io.github.manuelrtsch.sidetrack.library.LibraryOrderRepository
import io.github.manuelrtsch.sidetrack.library.LibraryOrderScope
import io.github.manuelrtsch.sidetrack.library.StoredLibraryOrder
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LibraryOrderStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val spotifyAlbums = StoredLibraryOrder(
        LibraryOrderScope(ServiceId.Spotify, serverAddress = null, LibraryFilter.Albums),
        listOf("spotify:album:b", "spotify:album:a")
    )
    private val jellyfinAlbums = StoredLibraryOrder(
        LibraryOrderScope(
            ServiceId.Jellyfin,
            serverAddress = "http://music.local:8096",
            LibraryFilter.Albums
        ),
        listOf("jellyfin:album:z")
    )

    @Test
    fun `orders round-trip with service, server and category isolated`() {
        val file = tempFile("library-order")
        FileLibraryOrderStore(file).write(listOf(spotifyAlbums, jellyfinAlbums))

        assertEquals(listOf(spotifyAlbums, jellyfinAlbums), FileLibraryOrderStore(file).read())
    }

    @Test
    fun `a missing file reads as no orders`() {
        assertTrue(FileLibraryOrderStore(tempFile("library-order-missing")).read().isEmpty())
    }

    @Test
    fun `a corrupt file reads as no orders`() {
        val file = tempFile("library-order-corrupt")
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5))

        assertTrue(FileLibraryOrderStore(file).read().isEmpty())
    }

    @Test
    fun `an unknown version reads as no orders`() {
        val file = tempFile("library-order-version")
        val store = FileLibraryOrderStore(file)
        store.write(listOf(spotifyAlbums))
        val bytes = file.readBytes()
        // MAGIC is the first int; the version follows it.
        bytes[7] = 99
        file.writeBytes(bytes)

        assertTrue(FileLibraryOrderStore(file).read().isEmpty())
    }

    @Test
    fun `the repository clears every order on account change`() {
        val store = InMemoryLibraryOrderStore()
        val repository = LibraryOrderRepository(
            store = store,
            service = { ServiceId.Spotify },
            serverAddress = { null }
        )
        repository.save(LibraryFilter.Albums, listOf("spotify:album:b", "spotify:album:a"))
        assertEquals(2, repository.forFilter(LibraryFilter.Albums).size)

        repository.clearAll()

        assertTrue(repository.forFilters().isEmpty())
        assertTrue(store.read().isEmpty())
    }

    private fun tempFile(name: String): File =
        File(context.cacheDir, "sidetrack-$name-${System.nanoTime()}.bin").also {
            it.delete()
        }
}
