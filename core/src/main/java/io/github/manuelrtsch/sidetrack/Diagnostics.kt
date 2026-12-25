package io.github.manuelrtsch.sidetrack

import android.content.Context
import android.content.Intent
import io.github.manuelrtsch.sidetrack.data.DownloadText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * What a user can send when playback misbehaves, without adb and without a cable.
 *
 * Three files, all under `Download/Sidetrack/`:
 *
 * - `sidetrack-log.txt` is a copy of the rolling playback log ([SidetrackDebug]'s file), taken when
 *   the report is shared. It is what says whether a stall came from the player, the network or a
 *   command that was never honoured.
 *
 * - `sidetrack-diagnostics.txt` collects what the app already knew was worth keeping: each failed
 *   access-point connect, the account plan, and every refused track with its service and URI. It
 *   is appended to while the app runs, so the state *before* a failure is in it.
 * - `sidetrack-crash.txt` is written by the uncaught-exception handler: build, device, the last
 *   playback lines and the stack trace. A process that dies of an exception cannot be asked
 *   anything afterwards, so this is the only record that survives it.
 *
 * Both are small, plain text and capped, and neither may throw into the path that is failing: a
 * diagnostic that could not be written must not change the behaviour it exists to describe.
 *
 * A native abort (a librespot panic is a `SIGABRT`) never reaches a Java handler. Those reports
 * still need logcat; the last lines recorded here are what makes reconstructing one possible.
 */
object Diagnostics {
    const val DIAGNOSTICS_FILE = "sidetrack-diagnostics.txt"
    const val CRASH_FILE = "sidetrack-crash.txt"

    /** How many of the most recent log lines a crash report carries. */
    const val CRASH_LOG_LINES = 120

    private const val MAX_BYTES = 64L * 1024L

    @Volatile
    private var app: Context? = null

    /** One worker for every append, so two writers cannot interleave inside one file. */
    private var queue: ThreadPoolExecutor? = null

    /**
     * Enables the files and installs the crash handler. [header] describes the build and the device
     * at crash time; it is a lambda because the values are cheap to read then and useless before.
     *
     * Safe to call more than once (a test process, a recreated Application): the previous handler
     * is chained to, never replaced.
     */
    fun install(context: Context, header: () -> String) {
        app = context.applicationContext
        synchronized(this) {
            if (queue == null) {
                queue = ThreadPoolExecutor(
                    1,
                    1,
                    0L,
                    TimeUnit.MILLISECONDS,
                    ArrayBlockingQueue(256),
                    { runnable ->
                        Thread(runnable, "sidetrack-diagnostics").apply { isDaemon = true }
                    },
                    ThreadPoolExecutor.DiscardOldestPolicy()
                )
            }
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is CrashHandler) return
        Thread.setDefaultUncaughtExceptionHandler(CrashHandler(header, previous))
    }

    /** Records one line for a later report. Cheap, off-thread, silent when not installed. */
    fun note(line: String) {
        val context = app ?: return
        val worker = queue ?: return
        val text = "${stamp()} ${line.replace('\n', ' ')}\n"
        ignoreFailure {
            worker.execute { DownloadText.append(context, DIAGNOSTICS_FILE, text, MAX_BYTES) }
        }
    }

    /**
     * A share sheet for whatever exists, the playback log first: it is the only file that shows what
     * the player was told and what it did, and the user reporting a bug cannot run `adb pull` to get
     * it. Without it a report carries a connect failure and a stack trace but not the stall.
     */
    fun shareIntent(context: Context): Intent? {
        val log = SidetrackDebug.exportLog(context)
        val diagnostics = DownloadText.contentUri(context, DIAGNOSTICS_FILE)
        val crash = DownloadText.contentUri(context, CRASH_FILE)
        val files = listOfNotNull(log, diagnostics, crash)
        if (files.isEmpty()) return null
        return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** The report body: what a reader needs to place the trace before they read it. */
    fun crashReport(header: String, trace: String, recentLines: List<String>): String =
        buildString {
            appendLine("===== Sidetrack crash ${stamp()} =====")
            appendLine(header.trimEnd())
            if (recentLines.isNotEmpty()) {
                appendLine("----- last ${recentLines.size} lines -----")
                recentLines.forEach(::appendLine)
            }
            appendLine("----- stack trace -----")
            appendLine(trace.trimEnd())
            appendLine()
        }

    private fun recordCrash(header: () -> String, error: Throwable) {
        val context = app ?: return
        // Synchronous on purpose: the process is dying, and a queued write would die with it.
        val report = runCatching {
            crashReport(
                header = header(),
                trace = error.stackTraceToString(),
                recentLines = SidetrackDebug.recentLines().takeLast(CRASH_LOG_LINES)
            )
        }.getOrNull() ?: return
        ignoreFailure { DownloadText.append(context, CRASH_FILE, report, MAX_BYTES) }
    }

    private class CrashHandler(
        private val header: () -> String,
        private val previous: Thread.UncaughtExceptionHandler?
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, error: Throwable) {
            // Nothing may escape here: a failure to record must not stop the rethrow that lets the
            // platform log the crash and restart the app.
            ignoreFailure { recordCrash(header, error) }
            previous?.uncaughtException(thread, error)
                ?: ignoreFailure { android.os.Process.killProcess(android.os.Process.myPid()) }
        }
    }

    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
}
