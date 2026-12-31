package io.github.manuelrtsch.sidetrack.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import io.github.manuelrtsch.sidetrack.ignoreFailure
import java.io.File

/**
 * Appends text to a file under `Download/Sidetrack/`, where someone who reports a bug can reach it
 * without adb.
 *
 * A copy is always written to the app's own external directory, which the share sheet reads through
 * FileProvider and `adb pull` can reach, so a blocked shared directory never loses a report. Android
 * 10 and later also mirror it through MediaStore into `Download/Sidetrack/` (or the per-install
 * `Sidetrack-<uid>/` sibling if an older UID's file blocks the shared one), where a file manager
 * can open it without a storage permission.
 *
 * Synchronous by contract, because the crash path cannot wait for a coroutine; the callers that
 * are not dying dispatch it to their own thread. Failures are swallowed on purpose: a diagnostic
 * that could not be written must never change the behaviour it was meant to describe.
 */
object DownloadText {
    const val DIRECTORY = "Sidetrack"

    /** Files are capped so an append log cannot grow into a support problem of its own. */
    const val MAX_BYTES = 64L * 1024L

    @Synchronized
    fun append(context: Context, fileName: String, text: String, maxBytes: Long = MAX_BYTES) {
        val app = context.applicationContext
        val fallback = File(app.getExternalFilesDir(null) ?: app.filesDir, fileName)
        // The app-private copy is what the share sheet reads through FileProvider; Downloads is
        // best effort for a human opening the folder, so a blocked MediaStore never hides a report.
        ignoreFailure { appendCapped(fallback, text, maxBytes) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            for (relative in relativeDirectories()) {
                if (runCatching {
                        appendToDownloads(app, fileName, text, maxBytes, relative)
                    }.isSuccess
                ) {
                    break
                }
            }
        }
    }

    /**
     * Replaces the file with [text]. [append] only ever grows a file, which suits a running log but
     * not a snapshot of one: sharing twice must not send the same lines twice.
     */
    @Synchronized
    fun write(context: Context, fileName: String, text: String) {
        val app = context.applicationContext
        val fallback = File(app.getExternalFilesDir(null) ?: app.filesDir, fileName)
        ignoreFailure { writeFallback(fallback, text) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            for (relative in relativeDirectories()) {
                if (runCatching { writeToDownloads(app, fileName, text, relative) }.isSuccess) break
            }
        }
    }

    /**
     * The content URI of a file this app wrote, or null when it has not written one. A share
     * sheet accepts it directly; the app-private copy is preferred so MediaStore cannot make a
     * report unshareable.
     */
    fun contentUri(context: Context, fileName: String): Uri? {
        val app = context.applicationContext
        val fallback = File(app.getExternalFilesDir(null) ?: app.filesDir, fileName)
        if (fallback.isFile) {
            runCatching {
                FileProvider.getUriForFile(app, "${app.packageName}.diagnostics", fallback)
            }.getOrNull()?.let { return it }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = app.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val found = relativeDirectories().firstNotNullOfOrNull { relative ->
            runCatching { find(resolver, collection, fileName, relative) }.getOrNull()
        }
        return found?.let { ContentUris.withAppendedId(collection, it.first) }
    }

    /**
     * Append mode is a documented request that providers may refuse; the app-folder copy written
     * by [append] still has the full text.
     *
     * The API guard lives in [append], which is a different method, so lint cannot see it from
     * here; this annotation is the same fact stated where lint reads it.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun appendToDownloads(
        context: Context,
        fileName: String,
        text: String,
        maxBytes: Long,
        relative: String
    ) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val existing = find(resolver, collection, fileName, relative)
        val uri = when {
            existing != null && existing.second < maxBytes -> ContentUris.withAppendedId(
                collection,
                existing.first
            )

            else -> create(resolver, collection, fileName, relative, replacing = existing != null)
        }
        resolver.openOutputStream(uri, "wa")?.use { it.write(text.toByteArray()) }
            ?: error("no stream for $uri")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeToDownloads(
        context: Context,
        fileName: String,
        text: String,
        relative: String
    ) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val existing = find(resolver, collection, fileName, relative)
        val uri = existing?.let { ContentUris.withAppendedId(collection, it.first) }
            ?: create(resolver, collection, fileName, relative, replacing = false)
        resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
            ?: error("no stream for $uri")
    }

    private fun writeFallback(file: File, text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun find(
        resolver: ContentResolver,
        collection: Uri,
        fileName: String,
        relative: String
    ): Pair<Long, Long>? = resolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE),
        "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
        arrayOf(fileName, relative),
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getLong(0) to cursor.getLong(1) else null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun create(
        resolver: ContentResolver,
        collection: Uri,
        fileName: String,
        relative: String,
        replacing: Boolean
    ): Uri {
        if (replacing) {
            ignoreFailure {
                resolver.delete(
                    collection,
                    "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND " +
                        "${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                    arrayOf(relative, fileName)
                )
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
        }
        return resolver.insert(collection, values) ?: error("no item for $relative$fileName")
    }

    /** The app-folder copy keeps the same bound as the Downloads one, or it is a leak instead. */
    private fun appendCapped(file: File, text: String, maxBytes: Long) {
        if (file.exists() && file.length() + text.length > maxBytes) file.delete()
        file.parentFile?.mkdirs()
        file.appendText(text)
    }

    /**
     * Fixed names in the shared directory can be blocked forever by a file left behind under an
     * older app UID: MediaStore will not insert over it and cannot rename it. The per-install
     * sibling directory is the fallback that still yields a shareable entry.
     */
    internal fun relativeDirectories(): List<String> = listOf(
        "${Environment.DIRECTORY_DOWNLOADS}/$DIRECTORY/",
        "${Environment.DIRECTORY_DOWNLOADS}/$DIRECTORY-${Process.myUid()}/"
    )
}
