package io.github.manuelrtsch.sidetrack.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Writes the rules Sidetrack ships as its baseline profile.
 *
 * The journeys are the ones a fresh sideload stalls on: the launch that draws Home, the glide a
 * list makes when its focused row moves, and the transport on Now Playing. On a phone whose app has
 * only been verified (`[status=verify]`), the first passes through that code are JIT-compiled, so
 * the warm-up lands inside the animation.
 *
 * The build under test is `:app`'s `fixture` variant: the demo fixture, so the run needs no account
 * for content and repeats identically, and unminified, so the collected rules name source symbols.
 * R8 rewrites them into the release's obfuscated names when the release is assembled.
 *
 * Each test drives its own journey from a cold launch and checks the screen it depends on, so a
 * failure names the step that broke instead of leaving the next test to fail on the wreckage. The
 * account and the selected service are per install and survive the reinstall that precedes a run.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    /** A cold start to Home, which is the part a startup profile covers on its own. */
    @Test
    fun coldStart() = baselineProfileRule.collect(
        packageName = TARGET_PACKAGE,
        includeInStartupProfile = true
    ) {
        launchToHome()
    }

    /** The list glide: swipes move the list, the d-pad moves the focused row with one animation. */
    @Test
    fun homeGlide() = baselineProfileRule.collect(packageName = TARGET_PACKAGE) {
        launchToHome()
        repeat(4) {
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight * 3 / 4,
                device.displayWidth / 2,
                device.displayHeight / 4,
                SWIPE_STEPS
            )
            device.waitForIdle()
        }
        repeat(4) {
            device.swipe(
                device.displayWidth / 2,
                device.displayHeight / 4,
                device.displayWidth / 2,
                device.displayHeight * 3 / 4,
                SWIPE_STEPS
            )
            device.waitForIdle()
        }
        repeat(6) {
            device.pressDPadDown()
            device.waitForIdle()
        }
        repeat(6) {
            device.pressDPadUp()
            device.waitForIdle()
        }
    }

    /** Now Playing and its transport, which is where the artwork and the queue are drawn. */
    @Test
    fun nowPlayingTransport() = baselineProfileRule.collect(packageName = TARGET_PACKAGE) {
        launchToHome()
        openNowPlaying()
        repeat(3) {
            // Transport controls are icon-only and carry their name in the content description.
            device.findObject(By.desc(NEXT))?.click()
            device.waitForIdle()
        }
        repeat(4) {
            device.pressDPadDown()
            device.waitForIdle()
        }
        repeat(4) {
            device.pressDPadUp()
            device.waitForIdle()
        }
        device.pressBack()
        awaitHome()
    }

    /** A cold launch, the picker on a fresh install, and the wait for Home to draw. */
    private fun MacrobenchmarkScope.launchToHome() {
        pressHome()
        startActivityAndWait()
        selectServiceIfPickerIsShowing()
        awaitHome()
        device.waitForIdle()
    }

    /**
     * A fresh install opens on the service picker, because the selected service is remembered per
     * install. Picking Spotify is part of the run rather than a setup step, so the suite works
     * against a device it has just installed itself on. Returns quietly when a service is already
     * selected and the app opens straight on Home.
     *
     * The list holds more services than the side display shows, so Spotify can start below the fold
     * and the visible list has to be scrolled to reach it. That scroll is also the first place the
     * list's own animation code runs, which is part of what the profile is for.
     */
    private fun MacrobenchmarkScope.selectServiceIfPickerIsShowing() {
        // Home carries a scrolling list of its own, so nothing may be scrolled until the picker is
        // known to be up: scrolling Home pushes `HISTORY` out of the tree and the next wait fails.
        if (device.findObject(By.text(PICKER_HINT)) == null) return
        val deadline = System.currentTimeMillis() + PICKER_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            device.findObject(By.text(SPOTIFY))?.let {
                it.click()
                device.waitForIdle()
                return
            }
            val list = device.findObject(By.scrollable(true)) ?: return
            if (!list.scroll(Direction.DOWN, PICKER_SCROLL_FRACTION)) return
            device.waitForIdle()
        }
    }

    private fun MacrobenchmarkScope.awaitHome() {
        check(device.wait(Until.hasObject(By.text("HISTORY")), TIMEOUT_MS)) {
            "Home never drew: is the fixture build signed in?"
        }
    }

    /**
     * Home's now-playing card is the way in. Its overline follows the transport ("PAUSED",
     * "NOW PLAYING", the sleep timer's outcome), so the tile is found by shape instead of by text:
     * it is the widest clickable in the top quarter of Home, beside the narrower Queue button.
     */
    private fun MacrobenchmarkScope.openNowPlaying() {
        val topQuarter = device.displayHeight / 4
        val tile = device.findObjects(By.clickable(true))
            .filter { it.visibleBounds.height() > 0 && it.visibleBounds.top < topQuarter }
            .maxByOrNull { it.visibleBounds.width() }
        checkNotNull(tile) { "Home drew no now-playing card." }
        tile.click()
        check(device.wait(Until.hasObject(By.desc(NEXT)), TIMEOUT_MS)) {
            "Now Playing never drew its transport."
        }
    }

    private companion object {
        /** The fixture build's own identity; it installs beside the release app. */
        const val TARGET_PACKAGE = "io.github.manuelrtsch.sidetrack.fixture"
        const val PICKER_HINT = "Select an instance to get started"
        const val SPOTIFY = "Spotify"
        const val NEXT = "Next"
        const val TIMEOUT_MS = 10_000L
        const val PICKER_TIMEOUT_MS = 6_000L
        const val PICKER_SCROLL_FRACTION = 0.8f
        const val SWIPE_STEPS = 20
    }
}
