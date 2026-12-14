package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ContextPlayTile
import io.github.manuelrtsch.sidetrack.core.LibraryRow
import io.github.manuelrtsch.sidetrack.core.MediaRow
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.ROW_CHIP_TAG
import io.github.manuelrtsch.sidetrack.playback.ROW_PROGRESS_FILL_TAG
import io.github.manuelrtsch.sidetrack.playback.ROW_PROGRESS_TAG
import io.github.manuelrtsch.sidetrack.playback.RowAudio
import io.github.manuelrtsch.sidetrack.playback.Transport
import io.github.manuelrtsch.sidetrack.ui.rowSubtext
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The playback markers a list row can carry, one per row: an item row draws the line it has got to
 * and a collection row wears the chip; both say "Playing" or "Paused" to a screen reader.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaybackRowMarkersTest {
    @get:Rule val compose = createComposeRule()

    private val track = MockSpotifyDataSource.track("ns1")!!

    private fun rowWith(value: String) =
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value))

    private fun noStateDescription(value: String) = compose.onNode(
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)
    ).assertDoesNotExist()

    private fun playback(
        current: MediaItem? = track,
        transport: Transport = Transport.Playing,
        origin: MediaKey? = null
    ) = PlaybackUiState(current = current, transport = transport, origin = origin)

    private fun showRow(state: PlaybackUiState, index: Int? = null, showArt: Boolean = true) {
        compose.setContent {
            SidekitPreviewFrame {
                MediaRow(
                    track,
                    index = index,
                    showArt = showArt,
                    audio = state.audioFor(track),
                    onClick = {}
                )
            }
        }
        compose.waitForIdle()
    }

    /** Renders a library collection row; the marker the chip wears is asserted by the caller. */
    private fun libraryCollectionRow() {
        compose.setContent {
            SidekitPreviewFrame {
                LibraryRow(
                    artRes = 0,
                    title = "Night Signals",
                    subtext = rowSubtext("Aurora Vale · 2024"),
                    audio = playback().audioFor(
                        Album(
                            id = track.albumId,
                            title = "Night Signals",
                            artist = track.artist,
                            artistId = track.artistId,
                            year = 2024,
                            artRes = 0,
                            tracks = listOf(track)
                        )
                    ),
                    onClick = {}
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the row that is playing says so to a screen reader`() {
        showRow(playback())

        rowWith("Playing").assertIsDisplayed()
        compose.onNodeWithText("Afterglow").assertExists()
    }

    @Test
    fun `a paused queue still marks its row, and says it is paused`() {
        showRow(playback(transport = Transport.Paused))

        rowWith("Paused").assertIsDisplayed()
    }

    @Test
    fun `a row that is not the current item says nothing about playback`() {
        showRow(playback(current = MockSpotifyDataSource.track("ns2")!!))

        noStateDescription("Playing")
        noStateDescription("Paused")
    }

    @Test
    fun `an item row is marked by its line and never by a chip`() {
        showRow(playback(), index = 2, showArt = false)

        // A page without artwork keeps its numbers: the row's mark is the line, not a swap.
        compose.onNodeWithText("3").assertExists()
        compose.onNodeWithTag(ROW_CHIP_TAG, useUnmergedTree = true).assertDoesNotExist()
        rowWith("Playing").assertIsDisplayed()
    }

    @Test
    fun `a collection row wears the chip and draws no line`() {
        libraryCollectionRow()

        compose.onNodeWithTag(ROW_CHIP_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(ROW_PROGRESS_TAG, useUnmergedTree = true).assertDoesNotExist()
        rowWith("Playing").assertIsDisplayed()
    }

    @Test
    fun `an album is marked while one of its tracks is playing`() {
        val album = Album(
            id = track.albumId,
            title = "Night Signals",
            artist = track.artist,
            artistId = track.artistId,
            year = 2024,
            artRes = 0,
            tracks = listOf(track)
        )
        val other = album.copy(id = "another-album")

        assertEquals(RowAudio(true, playback().position), playback().audioFor(album))
        assertNull(playback().audioFor(other))
    }

    @Test
    fun `an album with no id is never marked`() {
        val tracks = listOf(track.copy(albumId = ""))
        val album = Album(
            id = "",
            title = "Unknown album",
            artist = track.artist,
            artistId = track.artistId,
            year = 0,
            artRes = 0,
            tracks = tracks
        )

        assertNull(playback(current = tracks.first()).audioFor(album))
    }

    @Test
    fun `a playlist is marked only while the queue came from it`() {
        val playlist = Playlist(
            id = "pl-1",
            name = "Late shift",
            owner = "Aurora Vale",
            ownerId = "aurora",
            artRes = 0,
            tracks = listOf(track)
        )
        val state = playback(origin = playlist.key)

        assertEquals(RowAudio(true, state.position), state.audioFor(playlist))
        assertNull(state.copy(origin = null).audioFor(playlist))
        assertNull(
            state.copy(
                origin = MediaKey(playlist.service, MediaType.Playlist, "pl-2")
            ).audioFor(playlist)
        )
    }

    @Test
    fun `an episode marks its show, and an artist is marked by the track's artist id`() {
        val episode = Episode(
            id = "ep-1",
            title = "The long way round",
            show = "Static Coast",
            showId = "show-1",
            published = "2024-05-01",
            artRes = 0,
            durationMs = 1_800_000
        )
        val show = Show(
            id = "show-1",
            name = "Static Coast",
            publisher = "Sidetrack",
            artRes = 0,
            episodes = listOf(episode)
        )
        val artist =
            Artist(
                id = track.artistId,
                name = track.artist,
                artRes = 0,
                albumIds = listOf(track.albumId)
            )

        val episodeState = playback(current = episode)
        assertEquals(RowAudio(true, episodeState.position), episodeState.audioFor(show))
        assertNull(episodeState.audioFor(artist))

        val trackState = playback()
        assertEquals(RowAudio(true, trackState.position), trackState.audioFor(artist))
    }

    @Test
    fun `an unrelated state change hands the row an equal marker, so the row can skip`() {
        val before = playback(origin = MediaKey(ServiceId.Spotify, MediaType.Playlist, "pl-1"))
        val after = before.copy(
            upcoming = listOf(track),
            history = listOf(track),
            recent = emptyList()
        )

        assertEquals(before.audioFor(track), after.audioFor(track))
    }

    @Test
    fun `the marker follows the transport rather than the item alone`() {
        val flow = MutableStateFlow(0L)
        val playing =
            PlaybackUiState(current = track, transport = Transport.Playing, position = flow)
        val paused = playing.copy(transport = Transport.Paused)

        assertEquals(RowAudio(true, flow), playing.audioFor(track))
        assertEquals(RowAudio(false, flow), paused.audioFor(track))
    }

    @Test
    fun `the line starts empty and fills as soon as the clock moves`() {
        val flow = MutableStateFlow(0L)
        compose.setContent {
            SidekitPreviewFrame {
                MediaRow(track, audio = RowAudio(playing = true, position = flow), onClick = {})
            }
        }
        compose.waitForIdle()
        // The row is marked from its first frame, before there is anything to fill.
        compose.onNodeWithTag(ROW_PROGRESS_TAG, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(ROW_PROGRESS_FILL_TAG, useUnmergedTree = true).assertDoesNotExist()

        flow.value = 60_000L
        compose.waitForIdle()

        // The line heard the tick on its own: the row it hangs under was never recomposed.
        compose.onNodeWithTag(ROW_PROGRESS_FILL_TAG, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `the page play tile pauses only for the page the queue was started from`() {
        val album = MediaKey(ServiceId.Spotify, MediaType.Album, "album-1")
        compose.setContent {
            SidekitPreviewFrame {
                ContextPlayTile(
                    page = album,
                    origin = album,
                    transport = Transport.Playing,
                    onPlay = {},
                    onPlayPause = {}
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Pause").assertExists()
    }

    @Test
    fun `the page play tile plays when the queue came from somewhere else`() {
        val album = MediaKey(ServiceId.Spotify, MediaType.Album, "album-1")
        compose.setContent {
            SidekitPreviewFrame {
                ContextPlayTile(
                    page = album,
                    origin = MediaKey(ServiceId.Spotify, MediaType.Playlist, "pl-1"),
                    transport = Transport.Playing,
                    onPlay = {},
                    onPlayPause = {}
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Play").assertExists()
    }
}
