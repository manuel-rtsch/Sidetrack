package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ActionTone
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.CollectionRowUi
import io.github.manuelrtsch.sidetrack.core.PlaylistGutterRow
import io.github.manuelrtsch.sidetrack.core.ShowGutterRow
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.resolve
import io.github.manuelrtsch.sidetrack.core.saved
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Playlists and shows use the same meatball gutter as tracks, albums and artists: the list's verb
 * first (Queue, or the show's latest episode), then membership (Save/Unsave), which turns red with
 * a Restore offer once the item is in the library.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(shadows = [RecordingHapticShadow::class])
class PlaylistShowGutterTest : GutterTestBase() {

    private val playlist = MockSpotifyDataSource.playlists.first()
    private val show = MockSpotifyDataSource.shows.first()

    override var key: String = playlist.key.encode()

    private fun showPlaylist(
        saved: Boolean = false,
        onSave: () -> Unit = {
        },
        onQueue: () -> Unit = {}
    ) = showGutterRow { gutter, bar ->
        PlaylistGutterRow(
            key,
            playlist,
            gutter,
            bar,
            CollectionRowUi(
                saved = saved,
                onSave = onSave,
                onAddToQueue = onQueue,
                onClick = {}
            )
        )
    }

    private fun showShow(
        saved: Boolean = false,
        onSave: () -> Unit = {
        },
        onQueueLatest: () -> Unit = {}
    ) = showGutterRow { gutter, bar ->
        ShowGutterRow(
            key,
            show,
            gutter,
            bar,
            CollectionRowUi(
                saved = saved,
                onSave = onSave,
                onAddToQueue = onQueueLatest,
                onClick = {}
            )
        )
    }

    @Test
    fun playlistOffersQueueThenSave() {
        showPlaylist()
        openGutter()
        compose.onNodeWithContentDescription("Actions for ${playlist.name}").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    "Add ${playlist.name} to the queue",
                    "Save ${playlist.name} to your library"
                ),
                barState().selection?.actions?.map { it.contentDescription.resolve(resources) }
            )
        }
    }

    @Test
    fun showOffersQueueThenSave() {
        key = show.key.encode()
        showShow()
        openGutter()
        compose.onNodeWithContentDescription("Actions for ${show.name}").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    "Add latest episode of ${show.name} to the queue",
                    "Save ${show.name} to your library"
                ),
                barState().selection?.actions?.map { it.contentDescription.resolve(resources) }
            )
            // A show queues its latest episode, and still says `Queue` like every other row: what
            // the entry appends is in the description, not in a second verb.
            assertEquals(
                listOf("Queue", "Save"),
                barState().selection?.actions?.map { it.label.resolve(resources) }
            )
        }
    }

    @Test
    fun unsavingAPlaylistOffersItBack() {
        var saves = 0
        showPlaylist(saved = true, onSave = { saves++ })
        openGutter()

        unsaveAndExpectRestore(
            trigger = "Actions for ${playlist.name}",
            restoreLabel = "Restore playlist",
            restoreDescription = "Restore ${playlist.name} to your library"
        ) { saves }
    }

    @Test
    fun playlistSaveDoesNotOpenThePlaylist() {
        var saves = 0
        showPlaylist(onSave = { saves++ })
        openGutter()
        compose.onNodeWithContentDescription("Actions for ${playlist.name}").performClick()
        compose.runOnIdle {
            barState().selection?.actions?.first { it.key == "save" }?.onClick?.invoke()
        }
        assertEquals(1, saves)
    }

    @Test
    fun showLatestActionQueues() {
        key = show.key.encode()
        var queued = 0
        showShow(onQueueLatest = { queued++ })
        openGutter()
        compose.onNodeWithContentDescription("Actions for ${show.name}").performClick()
        compose.runOnIdle {
            // The show queues its latest episode, but it is the same entry as any other add-to-queue.
            barState().selection?.actions?.first { it.key == "addToQueue" }?.onClick?.invoke()
        }
        assertEquals(1, queued)
    }
}
