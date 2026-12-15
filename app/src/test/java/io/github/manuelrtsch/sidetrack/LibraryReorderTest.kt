package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.LibraryUiState
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.mediaRowKey
import io.github.manuelrtsch.sidetrack.library.LibraryPage
import io.github.manuelrtsch.sidetrack.library.LibraryScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Library's reorder mode, driven the way the user enters it: the page's Options menu.
 *
 * These pin the parts the state tests cannot see — that Order is only offered when a list can
 * actually move, that Done saves the keypad's draft, that Cancel touches nothing, and that Reset is
 * a draft edit committed by Done.
 */
@RunWith(AndroidJUnit4::class)
class LibraryReorderTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private val sidekitChrome = ChromeState()
    private val albums = runBlocking {
        MockSpotifyDataSource.library(LibraryFilter.Albums, 0, 100).items
    }
    private val keys = albums.map(::mediaRowKey)
    private val titles = albums.map { (it as Album).title }

    private var savedKeys: List<String>? = null
    private var resets = 0
    private var library by mutableStateOf(LibraryUiState())

    private fun show(
        filter: LibraryFilter = LibraryFilter.Albums,
        items: List<Any> = albums,
        orders: Map<LibraryFilter, List<String>> = emptyMap(),
        hasMore: Boolean = false,
        canCreatePlaylist: Boolean = false
    ) {
        savedKeys = null
        resets = 0
        library = LibraryUiState(
            libraryPages = mapOf(
                filter to LibraryPage(
                    items = items,
                    hasMore = hasMore,
                    fetchedAt = 1L
                )
            ),
            libraryOrders = orders,
            filter = filter
        )
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas(chrome = sidekitChrome) {
                    LibraryScreen(
                        library,
                        SavedUiState(),
                        PlaybackUiState(),
                        ChromeUiState(),
                        onBack = {},
                        onSearch = {},
                        onFilter = { library = library.copy(filter = it) },
                        onAddToQueue = {},
                        onEnsureSavedTrack = {},
                        onLoadMore = {},
                        onNowPlaying = {},
                        onRetry = {},
                        onCreatePlaylist = {},
                        canCreatePlaylist = canCreatePlaylist,
                        onDismissNotice = {},
                        onDismissNowPlaying = {},
                        onSaveOrder = { next ->
                            savedKeys = next
                            library = library.copy(libraryOrders = mapOf(library.filter to next))
                        },
                        onResetOrder = {
                            resets += 1
                            library = library.copy(libraryOrders = emptyMap())
                        }
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun openOptions() {
        compose.runOnIdle { sidekitChrome.toggleOptions() }
        compose.waitForIdle()
    }

    private fun enterReorderMode() {
        openOptions()
        compose.onNodeWithText("Order").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun top(title: String) =
        compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun orderIsOfferedOnlyWhenTheListCanMove() {
        show(items = albums.take(1))
        openOptions()
        compose.onNodeWithText("Order").assertDoesNotExist()
    }

    @Test
    fun otherCategoriesKeepOrderAndNowPlaying() {
        show()
        openOptions()
        compose.onNodeWithText("Order").assertIsDisplayed()
        compose.onNodeWithText("Now Playing").assertIsDisplayed()
    }

    @Test
    fun playlistsTradeNowPlayingForTheTwoSlotRule() {
        val playlists = runBlocking {
            MockSpotifyDataSource.library(LibraryFilter.Playlists, 0, 100).items
        }
        show(filter = LibraryFilter.Playlists, items = playlists.take(2), canCreatePlaylist = true)
        openOptions()
        compose.onNodeWithText("New playlist").assertIsDisplayed()
        compose.onNodeWithText("Order").assertIsDisplayed()
        compose.onNodeWithText("Now Playing").assertDoesNotExist()
    }

    @Test
    fun enteringTheModeNamesItInTheTitleAndFocusesTheFirstRow() {
        show()
        enterReorderMode()

        compose.onNodeWithText("Order Albums").assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText(titles.first()).assertIsFocused()
    }

    @Test
    fun theCategoryButtonsAreNotShownWhileOrdering() {
        show()
        enterReorderMode()

        compose.onNodeWithText("Liked Songs").assertDoesNotExist()
        compose.onNodeWithText("Playlists").assertDoesNotExist()
        compose.onNodeWithText("Followed artists").assertDoesNotExist()
    }

    @Test
    fun theLikedSongsListIsOrderedUnderTheShortSongName() {
        val songs = runBlocking {
            MockSpotifyDataSource.library(LibraryFilter.LikedSongs, 0, 100).items
        }
        show(filter = LibraryFilter.LikedSongs, items = songs)

        enterReorderMode()

        compose.onNodeWithText("Order Songs").assertIsDisplayed()
    }

    @Test
    fun theArtistListIsOrderedUnderThePlainArtistName() {
        val artists = runBlocking {
            MockSpotifyDataSource.library(LibraryFilter.Artists, 0, 100).items
        }
        show(filter = LibraryFilter.Artists, items = artists)

        enterReorderMode()

        compose.onNodeWithText("Order Artists").assertIsDisplayed()
    }

    @Test
    fun beforeAPickUpTheDpadWalksTheRowsInsteadOfMovingThem() {
        show()
        enterReorderMode()

        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()

        compose.onNodeWithText(titles[1]).assertIsFocused()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        assertNull("walking the rows is not an edit", savedKeys)
    }

    @Test
    fun enterPicksTheRowUpAndEnterAgainPlacesIt() {
        show()
        enterReorderMode()

        // The first Enter lifts the focused row; Down then moves the lift, and the second Enter
        // puts it down where it stands instead of ending the mode.
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()

        // Still in the mode: Done is what commits the draft.
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        val expected = keys.toMutableList().apply { add(1, removeAt(0)) }
        assertEquals(expected, savedKeys)
    }

    @Test
    fun clickingARowPicksItUpAndTheArrowsMoveIt() {
        show()
        enterReorderMode()

        compose.onNodeWithText(titles[1]).performClick()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        val expected = keys.toMutableList().apply { add(0, removeAt(1)) }
        assertEquals(expected, savedKeys)
    }

    @Test
    fun cancelRestoresTheSavedOrderWithoutWriting() {
        val saved = keys.reversed()
        show(orders = mapOf(LibraryFilter.Albums to saved))
        val first = titles.last()
        val second = titles[titles.lastIndex - 1]

        enterReorderMode()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        assertNull("Cancel writes nothing", savedKeys)
        assertTrue("the saved order is back", top(first) < top(second))
    }

    @Test
    fun resetDraftsProviderOrderAndDoneClearsTheMask() {
        show(orders = mapOf(LibraryFilter.Albums to keys.reversed()))
        enterReorderMode()

        openOptions()
        compose.onNodeWithText("Reset order").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        // The draft is already the provider order; the reset is not committed until Done. The
        // lifted row moved to its provider slot, so scroll back to the head to read the order.
        assertEquals(0, resets)
        compose.onAllNodes(hasScrollAction())[0].performScrollToIndex(1)
        compose.waitForIdle()
        assertTrue(top(titles.first()) < top(titles[1]))

        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        assertEquals(1, resets)
        assertNull("a reset clears rather than saving provider order as a mask", savedKeys)
    }

    @Test
    fun holdingDownWalksTheLiftedRowIntoView() {
        // Ten liked songs in a viewport of five: a lift picked up near the bottom edge has to walk
        // the list after it. The head row would not prove it - a lazy list pins the item it draws
        // at the top, so a lift there drags the list along without being asked.
        val songs = runBlocking {
            MockSpotifyDataSource.library(LibraryFilter.LikedSongs, 0, 100).items
        }
        val labels = songs.map { (it as Track).title }
        show(filter = LibraryFilter.LikedSongs, items = songs)
        enterReorderMode()

        compose.onNodeWithText(labels[4]).performClick()
        compose.waitForIdle()
        repeat(3) {
            compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(500)
            compose.waitForIdle()
        }

        val viewport = compose.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val lifted = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "the list follows the lifted row: ${lifted.top}..${lifted.bottom} is outside " +
                "${viewport.top}..${viewport.bottom}",
            lifted.top >= viewport.top && lifted.bottom <= viewport.bottom
        )
    }

    @Test
    fun loadMoreWaitsUntilTheModeEnds() {
        show(items = albums.take(2), hasMore = true)
        compose.onNodeWithText("More albums").assertIsDisplayed()

        enterReorderMode()
        compose.onNodeWithText("More albums").assertDoesNotExist()

        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("More albums").assertIsDisplayed()
    }
}
