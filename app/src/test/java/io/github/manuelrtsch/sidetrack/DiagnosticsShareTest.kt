package io.github.manuelrtsch.sidetrack

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.github.manuelrtsch.sidetrack.data.DownloadText
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class DiagnosticsShareTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `a share reads the app-private copies through the provider`() {
        DownloadText.append(context, Diagnostics.DIAGNOSTICS_FILE, "line\n")

        val uri = DownloadText.contentUri(context, Diagnostics.DIAGNOSTICS_FILE)
        assertNotNull(uri)
        assertEquals("${context.packageName}.diagnostics", uri!!.authority)

        val logs = context.getExternalFilesDir("logs") ?: File(context.filesDir, "logs")
        val rolling = File(logs, "sidetrack.log")
        rolling.delete()
        SidetrackDebug.installFileLog(context, always = true)
        SidetrackDebug.log("share-test marker")
        repeat(200) {
            if (rolling.length() > 0L) return@repeat
            Thread.sleep(10)
        }
        val exported = SidetrackDebug.exportLog(context)
        assertNotNull(exported)
        assertEquals("${context.packageName}.diagnostics", exported!!.authority)
        assertTrue(Diagnostics.shareIntent(context)!!.hasExtra(Intent.EXTRA_STREAM))

        File(context.getExternalFilesDir(null) ?: context.filesDir, Diagnostics.DIAGNOSTICS_FILE)
            .delete()
        File(context.getExternalFilesDir(null) ?: context.filesDir, SidetrackDebug.EXPORT_NAME)
            .delete()
        rolling.delete()
    }
}
