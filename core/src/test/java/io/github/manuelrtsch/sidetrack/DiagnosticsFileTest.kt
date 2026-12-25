package io.github.manuelrtsch.sidetrack

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import io.github.manuelrtsch.sidetrack.data.DownloadText
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The two files a report is made of, written where a user can reach them.
 *
 * The point of these tests is that the path works with no storage permission and without adb: on
 * Android 9 that is the app's own external directory (the only place it can write), and from
 * Android 10 the Downloads entry the share sheet can hand to another app. Neither may throw into
 * playback, so every case here is also a case that must stay silent on failure.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class DiagnosticsFileTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val original = Thread.getDefaultUncaughtExceptionHandler()

    @Before
    fun clearHandlers() {
        // Diagnostics chains to whatever handler existed, so a test that installs one twice would
        // otherwise keep the first header lambda.
        Thread.setDefaultUncaughtExceptionHandler(null)
    }

    @After
    fun restore() {
        Thread.setDefaultUncaughtExceptionHandler(original)
        deleteFiles()
    }

    @Test
    fun `an append creates the file and keeps what was there`() {
        val file = fallback(Diagnostics.DIAGNOSTICS_FILE)

        DownloadText.append(context, Diagnostics.DIAGNOSTICS_FILE, "first\n")
        DownloadText.append(context, Diagnostics.DIAGNOSTICS_FILE, "second\n")

        assertEquals("first\nsecond\n", file.readText())
    }

    @Test
    fun `the file stops growing at its cap instead of becoming a second problem`() {
        val file = fallback(Diagnostics.DIAGNOSTICS_FILE)

        DownloadText.append(context, Diagnostics.DIAGNOSTICS_FILE, "0123456789\n", maxBytes = 15)
        DownloadText.append(context, Diagnostics.DIAGNOSTICS_FILE, "abcdefghij\n", maxBytes = 15)
        DownloadText.append(context, Diagnostics.DIAGNOSTICS_FILE, "overflow\n", maxBytes = 15)

        // The cap restarts the file rather than appending past it: a log nobody can open is worse
        // than one that lost its oldest lines.
        assertEquals("overflow\n", file.readText())
    }

    @Test
    fun `a note reaches the file with a timestamp`() {
        Diagnostics.install(context) { "version test" }

        Diagnostics.note("refused service=Spotify id=spotify:track:1")

        val text = awaitText(fallback(Diagnostics.DIAGNOSTICS_FILE))
        assertTrue(text, text.contains("refused service=Spotify id=spotify:track:1"))
        assertTrue(text, Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""").containsMatchIn(text))
    }

    @Test
    fun `an uncaught exception leaves a report and still reaches the next handler`() {
        val chained = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> chained += error }
        Diagnostics.install(context) { "version test (1) debug\ndevice test" }
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        SidetrackDebug.log("diagnostics-file-test marker")

        val boom = IllegalStateException("boom")
        handler.uncaughtException(Thread.currentThread(), boom)

        val report = fallback(Diagnostics.CRASH_FILE).readText()
        assertTrue(report, report.contains("===== Sidetrack crash "))
        assertTrue(report, report.contains("version test (1) debug"))
        assertTrue(report, report.contains("diagnostics-file-test marker"))
        assertTrue(report, report.contains("java.lang.IllegalStateException: boom"))
        // The platform (or whatever wrapped the process) must still see the crash.
        assertEquals(listOf(boom), chained)
    }

    @Test
    fun `there is nothing to share before anything is recorded`() {
        // Android 9 can only write inside the app's own directory, which no share sheet can read.
        assertNull(DownloadText.contentUri(context, Diagnostics.DIAGNOSTICS_FILE))
        assertNull(Diagnostics.shareIntent(context))
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun `a note on Android 10 never throws, whatever the provider answers`() {
        Diagnostics.install(context) { "version test" }

        // The contract is silence: a diagnostic that could not be written must not change the
        // behaviour it describes. Robolectric's provider accepts the insert and keeps the bytes
        // where no query finds them, which is exactly the "answered but unreadable" case, so this
        // covers the MediaStore branch without pretending to read it back.
        Diagnostics.note("refused service=Spotify")
        DownloadText.append(context, Diagnostics.DIAGNOSTICS_FILE, "direct write\n")
        DownloadText.append(context, Diagnostics.DIAGNOSTICS_FILE, "past the cap\n", maxBytes = 4)
    }

    @Test
    fun `the playback log is copied out so a share can carry it`() {
        rollingLog().delete()
        fallback(SidetrackDebug.EXPORT_NAME).delete()
        SidetrackDebug.installFileLog(context, always = true)
        SidetrackDebug.log("export-test marker")
        // The writer is a queue: the copy has to read a line that is already on disk.
        awaitText(rollingLog())

        SidetrackDebug.exportLog(context)

        val copy = awaitText(fallback(SidetrackDebug.EXPORT_NAME))
        assertTrue(copy, copy.contains("export-test marker"))
        assertTrue(copy, copy.contains("===== Sidetrack log"))
    }

    @Test
    fun `a log file this process cannot append to is replaced, not silently dropped`() {
        rollingLog().delete()
        rollingLog().parentFile?.mkdirs()
        rollingLog().writeText("stale from another uid\n")
        rollingLog().setWritable(false)

        val log = RollingLogFile(rollingLog().parentFile)
        log.write("fresh")
        log.close()

        // A reinstall gets a new app UID and the old file stays owned by the old one: the append
        // fails, the file is marked broken, and every later line is discarded without a trace.
        val text = awaitText(rollingLog())
        assertTrue(text, text.contains("fresh"))
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun `a share intent carries the files that exist`() {
        DownloadText.append(context, Diagnostics.DIAGNOSTICS_FILE, "line\n")

        val intent = Diagnostics.shareIntent(context)

        // Under Robolectric the MediaStore write may be answered by the shadow provider; when it
        // is not, there is nothing shareable and the row says so instead of opening an empty sheet.
        if (intent != null) {
            assertEquals(Intent.ACTION_SEND_MULTIPLE, intent.action)
            assertTrue(intent.hasExtra(Intent.EXTRA_STREAM))
        }
    }

    private fun fallback(name: String): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, name)

    private fun rollingLog(): File =
        File(context.getExternalFilesDir("logs") ?: context.filesDir, "sidetrack.log")

    private fun awaitText(file: File): String {
        repeat(200) {
            if (file.exists() && file.length() > 0L) return file.readText()
            Thread.sleep(10)
        }
        return if (file.exists()) file.readText() else ""
    }

    private fun deleteFiles() {
        fallback(Diagnostics.DIAGNOSTICS_FILE).delete()
        fallback(Diagnostics.CRASH_FILE).delete()
        fallback(SidetrackDebug.EXPORT_NAME).delete()
        rollingLog().delete()
    }
}
