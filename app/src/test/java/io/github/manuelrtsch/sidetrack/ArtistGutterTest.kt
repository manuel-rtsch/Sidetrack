package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ActionTone
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ArtistGutterRow
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.resolve
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The artist row carries the same grey meatball gutter as every other media row, and the bar it
 * opens has the same two labelled slots: the row's own verb first (Artist radio, where the service
 * builds stations) and membership second (Follow/Unfollow). A service that can do neither leaves
 * the row without a gutter rather than with an empty bar.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(shadows = [RecordingHapticShadow::class])
class ArtistGutterTest : GutterTestBase() {

    private val artist = MockSpotifyDataSource.artists.first()
    private val actions = "Actions for ${artist.name}"

    override var key: String = artist.key.encode()

    private fun showRow(
        canFollow: Boolean = true,
        canRadio: Boolean = true,
        followed: Boolean = false,
        onFollow: () -> Unit = {
        },
        onRadio: () -> Unit = {},
        onOpen: () -> Unit = {}
    ) = showGutterRow { gutter, bar ->
        ArtistGutterRow(
            key,
            artist,
            gutter,
            bar,
            canFollow = canFollow,
            canRadio = canRadio,
            followed = followed,
            onFollow = onFollow,
            onRadio = onRadio,
            onClick = onOpen
        )
    }

    @Test
    fun gutterCarriesOneMeatballSquare() {
        showRow()
        openGutter()
        compose.onNodeWithContentDescription(actions).assertExists()
        compose.onNodeWithContentDescription("Follow ${artist.name}").assertDoesNotExist()
    }

    @Test
    fun theBarOffersRadioThenFollow() {
        // The same two slots every media row has: the item's own verb, then membership.
        showRow()
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()
        compose.runOnIdle {
            assertEquals(
                listOf("Artist radio for ${artist.name}", "Follow ${artist.name}"),
                barState().selection?.actions?.map { it.contentDescription.resolve(resources) }
            )
            assertEquals(
                listOf(ActionTone.Primary, ActionTone.Secondary),
                barState().selection?.actions?.map { it.tone }
            )
        }
    }

    @Test
    fun aServiceWithoutStationsKeepsFollowAlone() {
        showRow(canRadio = false)
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()
        compose.runOnIdle {
            assertEquals(
                listOf("Follow ${artist.name}"),
                barState().selection?.actions?.map { it.contentDescription.resolve(resources) }
            )
        }
    }

    @Test
    fun radioBuildsAStationWithoutOpeningTheArtist() {
        var stations = 0
        var opens = 0
        showRow(onRadio = { stations++ }, onOpen = { opens++ })
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()
        compose.runOnIdle {
            barState().selection?.actions?.first { it.key == "artistRadio" }?.onClick?.invoke()
        }
        assertEquals(1, stations)
        assertEquals(0, opens)
    }

    @Test
    fun followTogglesWithoutOpeningTheArtist() {
        var follows = 0
        var opens = 0
        showRow(onFollow = { follows++ }, onOpen = { opens++ })
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()
        compose.runOnIdle {
            barState().selection?.actions?.first { it.key == "follow" }?.onClick?.invoke()
        }
        assertEquals(1, follows)
        assertEquals(0, opens)
    }

    @Test
    fun aFollowedArtistOffersUnfollowInRedAndBack() {
        var follows = 0
        showRow(followed = true, onFollow = { follows++ })
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()

        val action = compose.runOnIdle {
            requireNotNull(barState().selection?.actions?.lastOrNull { it.key == "follow" })
        }
        assertEquals("Unfollow", action.label.resolve(resources))
        assertEquals("Unfollow ${artist.name}", action.contentDescription.resolve(resources))
        // Unfollow takes the artist out of the library and off the Followed artists list, so it is
        // the removal, exactly as Unsave is for a collection.
        assertEquals(ActionTone.Destructive, action.tone)

        compose.runOnIdle { action.onClick() }
        compose.runOnIdle {
            val restore = requireNotNull(barState().restore)
            assertEquals("Restore artist", restore.label.resolve(resources))
            assertEquals(
                "Restore ${artist.name} to your library",
                restore.description.resolve(resources)
            )
            assertEquals(1, follows)
        }
    }

    @Test
    fun noGutterWhenTheServiceCanNeitherFollowNorBuildAStation() {
        showRow(canFollow = false, canRadio = false)
        openGutter()
        compose.onNodeWithContentDescription(actions).assertDoesNotExist()
    }
}
