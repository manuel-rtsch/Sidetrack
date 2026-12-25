package io.github.manuelrtsch.sidetrack.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import io.github.manuelrtsch.sidetrack.ignoreFailure
import java.io.File

/**
 * Appends text to a file under `Download/Sidetrack/`, where someone who reports a bug can reach it
 * without adb.
 *
 * Android 10 and later write through MediaStore, so the file needs no storage permission and opens
 * in any file manager. Below that (and whenever the provider refuses) the app's own external
 * directory is the fallback: a file manager cannot browse it, but `adb pull` and a file picker can.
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
        // MediaStore.Downloads is Android 10+, and so is writing there without a storage grant.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { appendToDownloads(app, fileName, text, maxBytes) }
                .onFailure { ignoreFailure { appendCapped(fallback, text, maxBytes) } }
        } else {
            ignoreFailure { appendCapped(fallback, text, maxBytes) }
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { writeToDownloads(app, fileName, text) }
                .onFailure { ignoreFailure { writeFallback(fallback, text) } }
        } else {
            ignoreFailure { writeFallback(fallback, text) }
        }
    }

    /**
     * The content URI of a file this app wrote, or null when it has not written one. A share
     * sheet accepts it directly, which is why the Downloads copy exists at all.
     */
    fun contentUri(context: Context, fileName: String): Uri? {
        // Below Android 10 the only copy is in the app's own directory, and a `file://` URI cannot
        // be sent to another app. Those users are told the path instead of being handed an
        // intent that throws.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.applicationContext.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return runCatching { find(resolver, collection, fileName, relative(fileName)) }
            .getOrNull()?.let { ContentUris.withAppendedId(collection, it.first) }
    }

    /**
     * Append mode is a documented request that providers may refuse; the caller then keeps the
     * app-folder copy instead.
     *
     * The API guard lives in [append], which is a different method, so lint cannot see it from
     * here; this annotation is the same fact stated where lint reads it.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun appendToDownloads(
        context: Context,
        fileName: String,
        text: String,
        maxBytes: Long
    ) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relative = relative(fileName)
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
    private fun writeToDownloads(context: Context, fileName: String, text: String) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relative = relative(fileName)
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

    private fun relative(fileName: String) = "${Environment.DIRECTORY_DOWNLOADS}/$DIRECTORY/"
}
