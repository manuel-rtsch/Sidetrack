package io.github.manuelrtsch.sidetrack.data

import android.os.Environment
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.ignoreFailure
import java.io.File
import java.util.UUID

/**
 * The same `.m3u8` playlists as [MediaStorePlaylistFiles], written as plain files.
 *
 * Scoped storage arrived with Android 10, and with it the only way into the shared music folder:
 * a MediaStore row whose location the platform chooses. Before that an app names the path itself
 * and MediaStore is merely an index over the filesystem, so this implementation works on
 * `Environment.getExternalStorageDirectory()/Music/Sidetrack` directly — what every player of that
 * era did — and needs `WRITE_EXTERNAL_STORAGE`, which is why the device library's sign-in asks for
 * it below Android 10 (see [io.github.manuelrtsch.sidetrack.auth.LocalAuth]).
 *
 * The format is [LocalPlaylistFormat]'s either way, so a playlist written on Android 9 is the same
 * file a newer platform reads: an upgrade changes which implementation adopts the folder, not what
 * is in it. [root] is injectable so the file handling can be tested against a temporary folder.
 */
class FilePlaylistFiles(
    private val root: File =
        File(Environment.getExternalStorageDirectory(), LocalPlaylistFormat.FOLDER)
) : LocalPlaylistFiles {

    override fun list(): List<LocalPlaylistFile> = entries().map { it.second }

    override fun create(name: String, entries: List<String>): LocalPlaylistFile {
        val id = UUID.randomUUID().toString()
        val file = File(root, LocalPlaylistFormat.fileNameFor(name))
        ignoreFailure { root.mkdirs() }
        write(file, id, entries)
        return LocalPlaylistFile(id, name.trim(), entries)
    }

    override fun save(id: String, entries: List<String>) {
        write(fileWith(id), id, entries)
    }

    override fun rename(id: String, name: String) {
        val file = fileWith(id)
        val target = File(root, LocalPlaylistFormat.fileNameFor(name))
        // Renaming onto another playlist's name would silently merge the two, so it is refused.
        if (target.exists() && target.name != file.name) {
            throw ServiceException(
                ServiceFailure.Unavailable,
                "A playlist with that name already exists"
            )
        }
        if (!file.renameTo(target)) {
            throw ServiceException(
                ServiceFailure.Unavailable,
                "The device did not rename the playlist file"
            )
        }
    }

    override fun delete(id: String) {
        if (!fileWith(id).delete()) {
            throw ServiceException(
                ServiceFailure.Unavailable,
                "The device did not delete the playlist file"
            )
        }
    }

    /** The file that carries [id]; a playlist that no longer has one has been removed underneath us. */
    private fun fileWith(id: String): File = entries().firstOrNull { it.second.id == id }?.first
        ?: throw ServiceException(ServiceFailure.TrackUnavailable, "This playlist file is gone")

    /** Every readable `.m3u8` directly in the folder, in the order a person would read the list. */
    private fun entries(): List<Pair<File, LocalPlaylistFile>> = runCatching {
        root.listFiles { file ->
            file.isFile && file.name.endsWith(LocalPlaylistFormat.EXTENSION, ignoreCase = true) &&
                file.canRead()
        }?.sortedBy { it.name.lowercase() }
            .orEmpty()
            .mapNotNull { file -> read(file)?.let { file to it } }
    }.onFailure {
        SidetrackDebug.log("local-playlists listing failed: ${it.message}")
    }.getOrDefault(emptyList())

    /** Reads one file, or null when it vanished or cannot be parsed. */
    private fun read(file: File): LocalPlaylistFile? = runCatching {
        val (id, entries) = LocalPlaylistFormat.decode(
            file.readText(),
            fallbackId = "name:${file.name}"
        )
        LocalPlaylistFile(id = id, name = LocalPlaylistFormat.nameFor(file.name), entries = entries)
    }.onFailure {
        SidetrackDebug.log("local-playlists read failed for ${file.name}: ${it.message}")
    }.getOrNull()

    private fun write(file: File, id: String, entries: List<String>) {
        runCatching {
            ignoreFailure { root.mkdirs() }
            file.writeText(LocalPlaylistFormat.encode(id, entries))
        }
            .getOrElse {
                throw ServiceException(
                    ServiceFailure.Unavailable,
                    "The device did not write the playlist file"
                )
            }
    }
}
