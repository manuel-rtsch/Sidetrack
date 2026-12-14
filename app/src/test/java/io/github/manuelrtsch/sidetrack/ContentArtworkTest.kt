package io.github.manuelrtsch.sidetrack

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.core.Cover
import io.github.manuelrtsch.sidetrack.core.delete
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowContentResolver

/**
 * Device artwork is a MediaProvider read, not a download. The list and Now Playing cover used to
 * call Sidekit's thumbnail directly, which is the one loader without the `openInputStream` fallback
 * the backdrop already had; a provider that rejects `loadThumbnail` therefore left every row on the
 * album icon while the backdrop showed the same cover.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContentArtworkTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aDeviceCoverLoadsThroughTheArtworkLoader() {
        val authority = "sidetrack.test.artwork"
        val cover = File(RuntimeEnvironment.getApplication().cacheDir, "device-cover.png").apply {
            parentFile?.mkdirs()
            outputStream().use { png ->
                Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
                    .apply { eraseColor(Color.RED) }
                    .compress(Bitmap.CompressFormat.PNG, 100, png)
            }
        }
        val provider = FileProvider(cover)
        provider.attachInfo(
            RuntimeEnvironment.getApplication(),
            ProviderInfo().apply {
                this.authority =
                    authority
            }
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)

        compose.setContent {
            SidekitPreviewFrame {
                Cover(
                    artRes = 0,
                    modifier = Modifier.size(80.dp),
                    contentDescription = "Device cover",
                    artUrl = "content://$authority/albumart/1"
                )
            }
        }

        // The placeholder icon has no description of its own, so this node only exists once the
        // bitmap has been decoded and drawn.
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription(
                "Device cover"
            ).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Serves the PNG through `openFile`, the path the fallback uses when thumbnails are refused. */
    private class FileProvider(private val file: File) : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor? = null

        override fun getType(uri: Uri) = "image/png"

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?
        ) = 0

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
}
