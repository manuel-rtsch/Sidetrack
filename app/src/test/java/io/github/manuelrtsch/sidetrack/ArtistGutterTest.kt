package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ActionTone
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The library's artist rows carry the same grey meatball gutter as every other row. Pressing it
 * publishes Follow/Unfollow, the row's one Membership action. Artist radio moved to the artist
 * page's Options, so the bar never needs a second slot.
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
        followed: Boolean = false,
        onFollow: () -> Unit = {},
        onOpen: () -> Unit = {}
    ) = showGutterRow { gutter, bar ->
        ArtistGutterRow(
            key,
            artist,
            gutter,
            bar,
            canFollow = canFollow,
            followed = followed,
            onFollow = onFollow,
            onClick = onOpen
        )
    }

    @Test
    fun gutterCarriesOneMeatballSquare() {
        showRow()
        openGutter()
        compose.onNodeWithContentDescription(actions).assertExists()
        compose.onNodeWithContentDescription("Follow ${artist.name}").assertDoesNotExist()
        compose.onNodeWithContentDescription("Artist radio for ${artist.name}").assertDoesNotExist()
    }

    @Test
    fun optionsOfferFollowOnly() {
        showRow()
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
    fun aFollowedArtistOffersUnfollowInGreen() {
        showRow(followed = true)
        openGutter()
        compose.onNodeWithContentDescription(actions).performClick()
        compose.runOnIdle {
            val action = barState().selection?.actions?.single()
            assertEquals("Unfollow ${artist.name}", action?.contentDescription?.resolve(resources))
            assertEquals("Unfollow", action?.label?.resolve(resources))
            assertEquals(ActionTone.Secondary, action?.tone)
        }
    }

    @Test
    fun noGutterWhenTheServiceCannotFollow() {
        showRow(canFollow = false)
        openGutter()
        compose.onNodeWithContentDescription(actions).assertDoesNotExist()
    }
}
