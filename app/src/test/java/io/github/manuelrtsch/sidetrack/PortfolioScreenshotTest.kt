package io.github.manuelrtsch.sidetrack

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.CaseColour
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The four portfolio screens in every case colour.
 *
 * This is the capture source for the SP-01 render set. It is deliberately
 * separate from [StoreScreenshotTest]: store stills are Lavender-only and
 * committed as a release artefact, while these are generated on demand for the
 * render pipeline and consumed by `sidephone portfolio` in the Renders repo.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PortfolioScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = screenshotState()

    private var colour by mutableStateOf(CaseColour.Sage)
    private var screen by mutableStateOf(PortfolioScreen.Home)

    private enum class PortfolioScreen(val file: String) {
        Home("sidetrack_home"),
        Library("sidetrack_library"),
        NowPlaying("sidetrack_now_playing_backdrop"),
        Artist("sidetrack_artist"),
    }

    private fun shootAll() {
        leaveTouchMode()
        val settings = SidetrackLocalSettings(RuntimeEnvironment.getApplication())
        settings.nowPlayingBackdrop = true
        try {
            compose.setContent {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    SidekitTheme(
                        colors = colour.palette(),
                        spacing = SidekitSpacing.Compact,
                    ) {
                        SidekitCanvas {
                            when (screen) {
                                PortfolioScreen.Home -> HomeShot(state, SleepTimerState.Off)
                                PortfolioScreen.Library -> LibraryShot(state)
                                PortfolioScreen.NowPlaying -> NowPlayingUnderTest(state)
                                PortfolioScreen.Artist -> ArtistShot(state)
                            }
                        }
                    }
                }
            }

            CaseColour.entries.forEach { case ->
                colour = case
                PortfolioScreen.entries.forEach { shot ->
                    screen = shot
                    compose.waitForIdle()
                    compose.onRoot().captureRoboImage(
                        "screenshots/portfolio/${case.name.lowercase()}/${shot.file}.png"
                    )
                }
            }
        } finally {
            settings.nowPlayingBackdrop = false
        }
    }

    @Test fun everyCaseColour() = shootAll()

    @Composable
    private fun ArtistShot(state: SidetrackUiState) {
        val artist = MockSpotifyDataSource.artists.first()
        ArtistScreen(
            artist,
            runBlocking { MockSpotifyDataSource.albumsBy(artist).items },
            runBlocking { MockSpotifyDataSource.topTracks(artist).items },
            state.saved,
            state.playback,
            state.chrome,
            onBack = {},
            onPlay = {},
            onPlayPause = {},
            onTrack = {},
            onAddToQueue = {},
            onAlbum = {},
            onEnsureSavedTrack = {},
            onFollow = {},
            onRadio = {},
            onNowPlaying = {},
            onArtwork = {},
            onLoadMoreAlbums = {},
            onLoadMoreTracks = {},
            onAllSongs = {},
            albumHasMore = true,
            trackHasMore = true,
            loadingMore = false,
            onDismissNotice = {},
            onDismissNowPlaying = {}
        )
    }

    /** Keypad mode: the same flag [StoreScreenshotTest] clears for its stills. */
    private fun leaveTouchMode() {
        val view: View = compose.activity.window.decorView
        val attachInfo = field(View::class.java, "mAttachInfo").get(view)
            ?: error("The activity's decor view is not attached yet")
        val flag = listOf("mInTouchMode", "mTouchMode")
            .firstNotNullOfOrNull { name ->
                runCatching { field(attachInfo.javaClass, name) }.getOrNull()
            }
            ?: error("No touch-mode flag on ${attachInfo.javaClass.name}")
        flag.setBoolean(attachInfo, false)
        check(!view.isInTouchMode) { "The window is still in touch mode" }
    }

    private fun field(owner: Class<*>, name: String) =
        owner.getDeclaredField(name).apply { isAccessible = true }
}
