package io.github.manuelrtsch.sidetrack

import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.manuelrtsch.sidetrack.data.DownloadText
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Live-debug logging for the Sidetrack playback path.
 *
 * Enable on device with:
 *   adb shell setprop log.tag.SidetrackDebug DEBUG
 *
 * The tag is checked at every call, so the property can be toggled without reinstalling.
 *
 * Logcat alone is not durable enough for playback bugs: logd keeps only a few minutes of this
 * app's lines on a busy device, so a stall is usually gone by the time anyone dumps the buffer.
 * [installFileLog] mirrors the same lines into a small rolling file under the app's external
 * files directory, where `adb pull` (or a debug build's `run-as`) can still reach them hours
 * later. [exportLog] copies the end of that file where the About screen's share sheet can carry
 * it, because the user who hit the bug cannot run adb. Writes are queued on one daemon thread, so
 * the audio drain never waits for the disk.
 *
 * Shared across modules, hence public.
 */
object SidetrackDebug {
    const val TAG = "SidetrackDebug"

    /** Debug and dev builds keep the file on unconditionally; release follows the log tag. */
    @Volatile
    private var always = false

    @Volatile
    private var file: RollingLogFile? = null

    /** The file [file] writes, kept so an export reads the same path it was installed at. */
    @Volatile
    private var logFile: File? = null

    val enabled: Boolean get() = always || Log.isLoggable(TAG, Log.DEBUG)

    /**
     * The last [RECENT_LINES] lines, kept whether or not the file is on, so a crash report written
     * by a release build still carries the playback that led to it.
     *
     * Only lines whose text was already built are kept: the lazy variant exists to not allocate
     * while a tag is off, so it is skipped rather than remembered as an empty entry.
     */
    private val recent = java.util.concurrent.ConcurrentLinkedDeque<String>()

    /**
     * The recent lines, oldest first. It is a snapshot: the log keeps running while a report is
     * written.
     */
    fun recentLines(): List<String> = recent.toList()

    private fun remember(line: String) {
        recent.addLast(line)
        while (recent.size > RECENT_LINES) recent.pollFirst()
    }

    /**
     * Starts mirroring [log] into `<external files>/logs/sidetrack.log`.
     *
     * Safe to call more than once; the previous writer is closed. [always] keeps the file going
     * without the log tag, which is what debug and dev builds want for a field capture.
     */
    fun installFileLog(context: Context, always: Boolean = false) {
        this.always = always
        val directory = context.getExternalFilesDir("logs") ?: File(context.filesDir, "logs")
        val previous = synchronized(this) {
            val old = file
            file = RollingLogFile(directory)
            logFile = File(directory, RollingLogFile.NAME)
            old
        }
        previous?.close()
        log("diagnostic file: ${File(directory, RollingLogFile.NAME)}")
    }

    /**
     * Copies the end of the rolling file to `Download/Sidetrack/sidetrack-log.txt` and returns what
     * a share sheet can carry, or null when nothing was logged yet.
     *
     * This is why [installFileLog] exists: a user reporting a playback bug cannot run `adb pull`,
     * and the log is the only record of what the player was told and what it did with it. Reads the
     * file synchronously, which is safe because this runs when the About screen opens, not on a
     * playback path.
     */
    fun exportLog(context: Context): Uri? {
        val source = logFile ?: return null
        val text = runCatching { source.readText() }.getOrNull() ?: return null
        // A tail starts mid-line, and a half timestamp reads as corruption: drop that line. A file
        // that fits is exported whole, banner included.
        val body = if (text.length <= EXPORT_BYTES) {
            text
        } else {
            text.takeLast(EXPORT_BYTES).substringAfter('\n', "")
        }
        if (body.isBlank()) return null
        val header = "===== Sidetrack log, last ${body.length} of ${source.length()} bytes =====\n"
        val written = runCatching {
            DownloadText.write(context, EXPORT_NAME, header + body)
            DownloadText.contentUri(context, EXPORT_NAME)
        }.getOrNull()
        return written
    }

    fun log(message: String) {
        remember(message)
        if (!enabled) return
        Log.d(TAG, message)
        file?.write(message)
    }

    /**
     * Lazy variant for hot paths: the message is only built when the tag is enabled, so a
     * disabled debug build does not allocate a string on every publish or audio read.
     */
    inline fun log(message: () -> String) {
        if (!enabled) return
        val text = message()
        Log.d(TAG, text)
        writeResolved(text)
    }

    /** Inline [log] can only call published members; the file itself stays private. */
    @PublishedApi
    internal fun writeResolved(message: String) {
        file?.write(message)
    }

    fun log(message: String, error: Throwable) {
        remember("$message: ${error.message ?: error.javaClass.simpleName}")
        if (!enabled) return
        Log.d(TAG, message, error)
        file?.write("$message\n${Log.getStackTraceString(error)}")
    }

    /** How many lines [recentLines] keeps: enough to hold one track's worth of events. */
    const val RECENT_LINES = 240

    /** The name [exportLog] writes under `Download/Sidetrack/`. */
    const val EXPORT_NAME = "sidetrack-log.txt"

    /**
     * How much of the log a share carries. The file holds 1.5 MB (~an hour of playback); the last
     * third of it is the part a report is about, and a smaller attachment is more likely to be
     * sent.
     */
    const val EXPORT_BYTES = 512 * 1024
}

/**
 * A bounded, rotating text log.
 *
 * One worker owns the writer, so callers (including the audio drain) only enqueue a line. When
 * the queue is full the newest line wins; losing a debug line is always better than blocking
 * playback. The file is capped at [maxBytes] and keeps [backups] older files, enough for an
 * hour or two of playback at the current verbosity.
 */
internal class RollingLogFile(
    private val directory: File,
    private val maxBytes: Long = 1_500_000L,
    private val backups: Int = 2
) {
    private val executor = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(2048),
        { runnable -> Thread(runnable, "sidetrack-log").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardOldestPolicy()
    )

    private var writer: BufferedWriter? = null
    private var written = 0L
    private var broken = false
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    fun write(message: String) {
        if (broken) return
        val line = "${LocalDateTime.now().format(stamp)} $message"
        ignoreFailure { executor.execute { append(line) } }
    }

    fun close() {
        ignoreFailure {
            executor.execute {
                ignoreFailure { writer?.close() }
                writer = null
            }
        }
        executor.shutdown()
    }

    private fun append(line: String) {
        if (broken) return
        runCatching {
            directory.mkdirs()
            if (written + line.length + 1 > maxBytes) rotate()
            val out = writer ?: open()
            out.append(line).append('\n')
            // Flush every line: a crash or a killed process is exactly when the log matters.
            out.flush()
            written += line.length + 1
        }.onFailure {
            broken = true
            ignoreFailure { writer?.close() }
            writer = null
        }
    }

    private fun open(): BufferedWriter {
        val target = File(directory, NAME)
        // A reinstall gets a new app UID while the external file keeps the old owner. The append then
        // fails for good and [append] marks this file broken, which is silent on purpose — meaning the
        // field capture the log exists for writes nothing at all. The file is ours by name and the
        // directory is ours, so replacing it costs only the lines the previous install left behind.
        if (target.exists() && !target.canWrite()) target.delete()
        val out = BufferedWriter(FileWriter(target, true))
        writer = out
        written = target.length()
        return out
    }

    private fun rotate() {
        ignoreFailure { writer?.close() }
        writer = null
        File(directory, "$NAME.$backups").delete()
        for (index in backups - 1 downTo 1) {
            val from = File(directory, "$NAME.$index")
            if (from.exists()) from.renameTo(File(directory, "$NAME.${index + 1}"))
        }
        val current = File(directory, NAME)
        if (current.exists()) current.renameTo(File(directory, "$NAME.1"))
        written = 0L
    }

    companion object {
        const val NAME = "sidetrack.log"
    }
}
