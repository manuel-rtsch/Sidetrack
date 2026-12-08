package io.github.manuelrtsch.sidetrack.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Keeps the transport's own reason for a failed access-point connection where it can be read
 * without adb.
 *
 * A failed connect happens before any request is made, so nothing on the Kotlin side can describe
 * it: the reason names the host, the port or the TLS state that refused, and a device that cannot
 * run adb had no way to report it. Every failure appends one line to
 * `Download/Sidetrack/sidetrack-diagnostics.txt`, which a file manager can open and share.
 *
 * Nothing here may throw into the connection path: a failure to write is a lost diagnostic, not a
 * reason for the connect to fail differently.
 */
class ConnectDiagnostics(context: Context) {
    private val app = context.applicationContext

    /** Kept off the caller's thread: [record] runs inside the connection path. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun record(reason: String) {
        val line = "${stamp()} ${reason.replace('\n', ' ').take(MAX_REASON)}\n"
        scope.launch { DownloadText.append(app, FILE_NAME, line) }
    }

    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    companion object {
        /** The file both this and the playback recorder append to. */
        const val FILE_NAME = "sidetrack-diagnostics.txt"

        private const val MAX_REASON = 400
    }
}
