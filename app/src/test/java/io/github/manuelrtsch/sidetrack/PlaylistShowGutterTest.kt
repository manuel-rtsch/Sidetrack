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
 * Playlists and shows use the same meatball gutter as tracks, albums and artists: Membership first
 * (Save/Unsave), then the list's Local verb (the playlist, or the show's latest episode).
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
        onSave: () -> Unit = {},
        onQueue: () -> Unit = {}
    ) = showGutterRow { gutter, bar ->
        PlaylistGutterRow(key, playlist, gutter, bar, saved = saved, onSave = onSave, onAddToQueue = onQueue, onClick = {})
    }

    private fun showShow(
        saved: Boolean = false,
        onSave: () -> Unit = {},
        onQueueLatest: () -> Unit = {}
    ) = showGutterRow { gutter, bar ->
        ShowGutterRow(key, show, gutter, bar, saved = saved, onSave = onSave, onAddLatestToQueue = onQueueLatest, onClick = {})
    }

    @Test
    fun playlistOffersSaveThenQueue() {
        showPlaylist()
        openGutter()
        compose.onNodeWithContentDescription("Actions for ${playlist.name}").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    "Save ${playlist.name} to your library",
                    "Add ${playlist.name} to queue"
                ),
                barState().selection?.actions?.map { it.contentDescription }
            )
        }
    }

    @Test
    fun showOffersSaveThenLatestEpisode() {
        key = show.key.encode()
        showShow()
        openGutter()
        compose.onNodeWithContentDescription("Actions for ${show.name}").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    "Save ${show.name} to your library",
                    "Add latest episode of ${show.name} to queue"
                ),
                barState().selection?.actions?.map { it.contentDescription }
            )
        }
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
