package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.FilePlaylistFiles
import io.github.manuelrtsch.sidetrack.data.LocalPlaylistFiles
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The Android 9 playlist store: plain files in a folder.
 *
 * Every case runs against a temporary directory instead of the music folder, which is the only
 * thing the platform-specific default parameter would add — the format, the ids and the collision
 * rules are the same files a newer platform writes through MediaStore.
 */
class FilePlaylistFilesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun files(root: File = folder.newFolder("Music/Sidetrack")) = FilePlaylistFiles(root)

    @Test
    fun `create writes a file that lists back`() {
        val store = files()
        val created = store.create("Road Trip", listOf("/music/a.mp3", "/music/b.flac"))

        assertEquals("Road Trip", created.name)
        assertEquals(listOf("/music/a.mp3", "/music/b.flac"), created.entries)
        assertEquals(listOf(created), store.list())
        assertTrue(File(folder.root, "Music/Sidetrack/Road Trip.m3u8").isFile)
    }

    @Test
    fun `create makes the folder when it is missing`() {
        val root = File(folder.root, "Music/Sidetrack")
        assertFalse(root.exists())

        files(root).create("Mix", emptyList())

        assertTrue(root.isDirectory)
    }

    @Test
    fun `save rewrites the entries and keeps the id`() {
        val store = files()
        val created = store.create("Mix", listOf("/music/a.mp3"))

        store.save(created.id, listOf("/music/c.mp3"))

        assertEquals(listOf("/music/c.mp3"), store.list().single().entries)
        assertEquals(created.id, store.list().single().id)
    }

    @Test
    fun `rename changes the file and the name`() {
        val store = files()
        val created = store.create("Mix", listOf("/music/a.mp3"))

        store.rename(created.id, "Evening")

        val listed = store.list().single()
        assertEquals(created.id, listed.id)
        assertEquals("Evening", listed.name)
        assertTrue(File(folder.root, "Music/Sidetrack/Evening.m3u8").isFile)
    }

    @Test
    fun `rename onto another playlist is refused`() {
        val store = files()
        store.create("Morning", emptyList())
        val created = store.create("Mix", emptyList())

        val failure = runCatching { store.rename(created.id, "Morning") }.exceptionOrNull()

        assertEquals(ServiceFailure.Unavailable, (failure as ServiceException).failure)
        assertEquals(setOf("Morning", "Mix"), store.list().map { it.name }.toSet())
    }

    @Test
    fun `delete removes the file`() {
        val store = files()
        val created = store.create("Mix", emptyList())

        store.delete(created.id)

        assertEquals(emptyList<Any>(), store.list())
        assertFalse(File(folder.root, "Music/Sidetrack/Mix.m3u8").exists())
    }

    @Test
    fun `a playlist that is gone reports as unavailable`() {
        val store = files()

        val failure = runCatching { store.delete("missing") }.exceptionOrNull()

        assertEquals(ServiceFailure.TrackUnavailable, (failure as ServiceException).failure)
    }

    @Test
    fun `a file another app wrote is listed by its name`() {
        val root = folder.newFolder("Music/Sidetrack")
        File(root, "Other.m3u8").writeText("#EXTM3U\n/music/z.mp3\n")
        val store = files(root)

        val listed = store.list().single()

        assertEquals("name:Other.m3u8", listed.id)
        assertEquals("Other", listed.name)
        assertEquals(listOf("/music/z.mp3"), listed.entries)
    }

    @Test
    fun `only playlists in the folder are read, and an empty one is still a playlist`() {
        val root = folder.newFolder("Music/Sidetrack")
        File(root, "Empty.m3u8").writeText("")
        File(root, "notes.txt").writeText("not a playlist")
        File(root, "nested").mkdirs()
        val store = files(root)

        val listed = store.list().single()

        assertEquals("Empty", listed.name)
        assertEquals(emptyList<String>(), listed.entries)
    }

    @Test
    fun `a missing folder reads as no playlists`() {
        val store = files(File(folder.root, "nowhere"))

        assertEquals(emptyList<Any>(), store.list())
    }

    @Test
    fun `the implementation is also reachable through the interface`() {
        val store: LocalPlaylistFiles = files()

        assertEquals("Mix", store.create("Mix", emptyList()).name)
    }
}
