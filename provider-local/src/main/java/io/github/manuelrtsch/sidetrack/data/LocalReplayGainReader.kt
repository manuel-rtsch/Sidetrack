package io.github.manuelrtsch.sidetrack.data

import android.content.Context
import android.net.Uri
import io.github.manuelrtsch.sidetrack.playback.ReplayGain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads a local media file's ReplayGain tags through the content resolver.
 *
 * The file lives in the media database, so the URI is a `content://` one and the reader must go
 * through the same grant the library already holds. Every failure is a track without tags: a
 * missing file, a revoked grant or an unreadable container all fall back to unity gain rather than
 * stopping playback.
 */
class LocalReplayGainReader(context: Context) {
    private val resolver = context.applicationContext.contentResolver

    suspend fun read(uri: String): ReplayGain? = withContext(Dispatchers.IO) {
        runCatching {
            resolver.openInputStream(Uri.parse(uri))?.use { ReplayGainTags.parse(it) }
        }.getOrNull()
    }
}
