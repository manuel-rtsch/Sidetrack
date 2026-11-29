package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ActionTone
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Album rows share the grey meatball gutter. The bar offers Membership first (Save/Unsave) and the
 * list's Local verb second (Add to queue), both labelled.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(shadows = [RecordingHapticShadow::class])
class AlbumGutterTest : GutterTestBase() {
    private val album = MockSpotifyDataSource.albums.first()
    private val actions = "Actions for ${album.title}"

    override var key: String = album.key.encode()

    private fun showRow(
        saved: Boolean = false,
        onSave: () -> Unit = {},
        onQueue: () -> Unit = {}
    ) = showGutterRow { gutter, bar ->
        AlbumGutterRow(key, album, gutter, bar, saved = saved, onSave = onSave, onAddToQueue = onQueue, onClick = {})
    }

    @Test
    fun optionsOfferSaveThenQueue() {
        showRow()
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    "Save ${album.title} to your library",
                    "Add ${album.title} to queue"
                ),
                barState().selection?.actions?.map { it.contentDescription }
            )
        }
    }

    @Test
    fun saveTogglesTheAlbumWithoutOpeningIt() {
        var saves = 0
        showRow(onSave = { saves++ })
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()
        compose.runOnIdle {
            barState().selection?.actions?.first { it.key == "save" }?.onClick?.invoke()
        }
        assertEquals(1, saves)
    }

    @Test
    fun aSavedAlbumOffersUnsaveInGreen() {
        showRow(saved = true)
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()
        compose.runOnIdle {
            val action = barState().selection?.actions?.first()
            assertEquals("Unsave", action?.label)
            assertEquals(ActionTone.Secondary, action?.tone)
        }
    }

    @Test
    fun queueActionQueuesTheAlbum() {
        var queued = 0
        showRow(onQueue = { queued++ })
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()
        compose.runOnIdle {
            barState().selection?.actions?.first { it.key == "addToQueue" }?.onClick?.invoke()
        }
        assertEquals(1, queued)
    }
}
