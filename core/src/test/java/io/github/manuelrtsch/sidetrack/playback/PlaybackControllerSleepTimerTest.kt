package io.github.manuelrtsch.sidetrack.playback

import android.media.AudioManager
import io.github.manuelrtsch.sidetrack.Chapter
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The sleep timer's contract: the countdown measures listening time, holds while paused, reports
 * expiry once and lets a finished notice clear when the next item starts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PlaybackControllerSleepTimerTest : PlaybackControllerTestBase() {
    @Test fun `a running sleep timer fades at the deadline and pauses at silence`() = runTest {
        val engine = playingTrackA()
        reachTheRamp()

        assertEquals(SleepTimerState.Finished, controller.sleepTimer.value)
        assertTrue("the fade must still be running", controller.isActive)
        assertTrue("the gain must already be below unity", engine.lastVolume < 1f)
        assertEquals(0, engine.pauses)

        // The deadline was 1 s ago, so this lands exactly where the ramp reaches silence.
        advanceTimeBy(SleepFade.DEFAULT_DURATION_MS - 1_000L)
        runCurrent()
        assertEquals(0f, engine.lastVolume, 0.0001f)
        assertEquals("silence is held, not paused at once", 0, engine.pauses)

        advanceTimeBy(SleepFade.DEFAULT_SILENCE_HOLD_MS + 1)
        runCurrent()

        assertFalse(controller.isActive)
        assertEquals(0f, engine.lastVolume, 0.0001f)
        assertEquals(1, engine.pauses)
    }

    @Test fun `an automatic advance inside the ramp keeps fading and the finished notice`() = runTest {
        val engine = playingTrackA()
        reachTheRamp()

        // The next item starts while the timer is already fading; that must not cancel the pause.
        controller.setNowPlaying(track(uri = "spotify:track:b"), 0L)
        controller.start(MediaKey(ServiceId.Spotify, MediaType.Track, "b"), "spotify:track:b", 0L)
        runCurrent()

        assertEquals(SleepTimerState.Finished, controller.sleepTimer.value)
        assertTrue(controller.isActive)
        assertTrue(engine.lastVolume < 1f)

        advanceTimeBy(SleepFade.DEFAULT_DURATION_MS + SleepFade.DEFAULT_SILENCE_HOLD_MS + 1)
        runCurrent()

        assertFalse(controller.isActive)
        assertEquals(1, engine.pauses)
    }

    @Test fun `clearing a timer mid-fade restores unity and cancels the pause`() = runTest {
        val engine = playingTrackA()
        reachTheRamp()

        controller.clearSleepTimer()
        runCurrent()

        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
        assertEquals(1f, engine.lastVolume, 0.0001f)

        advanceTimeBy(SleepFade.DEFAULT_DURATION_MS + 1)
        runCurrent()
        assertEquals(0, engine.pauses)
    }

    @Test fun `pausing mid-fade restores unity and does not pause again`() = runTest {
        val engine = playingTrackA()
        reachTheRamp()

        controller.pause()
        runCurrent()

        assertFalse(controller.isActive)
        assertEquals(1f, engine.lastVolume, 0.0001f)
        assertEquals(1, engine.pauses)

        advanceTimeBy(SleepFade.DEFAULT_DURATION_MS + 1)
        runCurrent()
        assertEquals(1, engine.pauses)
    }

    @Test fun `resuming after the fade restores unity before the engine plays`() = runTest {
        val engine = playingTrackA()
        reachTheRamp()
        advanceTimeBy(SleepFade.DEFAULT_DURATION_MS + SleepFade.DEFAULT_SILENCE_HOLD_MS + 1)
        runCurrent()
        assertEquals(0f, engine.lastVolume, 0.0001f)

        assertTrue(controller.resume())
        runCurrent()

        assertEquals(1f, engine.lastVolume, 0.0001f)
        assertEquals(1, engine.resumes)
    }

    @Test fun `an end-of-track timer fades the item's last seconds without pausing`() = runTest {
        val engine = playingTrackA()
        controller.setSleepTimerEndOfTrack()

        // 16 s of a 180 s item left: outside the tail, still at unity.
        controller.updatePosition(164_000L)
        runCurrent()
        assertEquals(1f, engine.lastVolume, 0.0001f)

        // 5 s left: the ramp is timed to the item's own end.
        controller.updatePosition(175_000L)
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()
        assertTrue("the tail must be fading", engine.lastVolume < 1f)

        advanceTimeBy(4_000L)
        runCurrent()
        assertEquals(0f, engine.lastVolume, 0.0001f)
        assertEquals("the item's end pauses, not the ramp", 0, engine.pauses)
    }

    @Test fun `a short tail fades over the time that is left`() = runTest {
        val engine = playingTrackA()
        controller.setSleepTimerEndOfTrack()

        controller.updatePosition(178_000L)
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()
        assertTrue(engine.lastVolume in 0.01f..0.99f)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(0f, engine.lastVolume, 0.0001f)
    }

    @Test fun `a user pause during the end-of-track fade restores unity and does not re-arm`() = runTest {
        val engine = playingTrackA()
        controller.setSleepTimerEndOfTrack()

        controller.updatePosition(176_000L)
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()
        assertTrue(engine.lastVolume < 1f)

        controller.pause()
        runCurrent()
        assertEquals(1f, engine.lastVolume, 0.0001f)
        assertEquals(1, engine.pauses)

        assertTrue(controller.resume())
        runCurrent()
        controller.updatePosition(177_000L)
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals("a spent fade must not restart on resume", 1f, engine.lastVolume, 0.0001f)
        assertEquals(1, engine.pauses)
    }

    @Test fun `a zero-minute sleep timer clears instead of installing`() = runTest {
        controller = newController(FakeEngine(), elapsedTime = { testScheduler.currentTime })
        controller.setSleepTimer(5)

        controller.setSleepTimer(0)

        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
    }

    @Test fun `a timer armed while idle waits for playback`() = runTest {
        val engine = FakeEngine()
        controller = newController(engine, elapsedTime = { testScheduler.currentTime })
        controller.setSleepTimer(1)
        val held = controller.sleepTimer.value as SleepTimerState.Countdown
        assertEquals(60_000L, held.heldMs)

        advanceTimeBy(61_000L)
        runCurrent()

        assertEquals(held, controller.sleepTimer.value)
        assertEquals(0, engine.pauses)
    }

    @Test fun `pausing holds the countdown and resuming continues it`() = runTest {
        val engine = playingTrackA()
        controller.setSleepTimer(2)
        advanceTimeBy(61_000L)
        runCurrent()

        controller.pause()
        runCurrent()
        val held = controller.sleepTimer.value as SleepTimerState.Countdown
        assertEquals(1, held.remainingMinutes)
        assertEquals(59_000L, held.heldMs)

        advanceTimeBy(10 * 60_000L)
        runCurrent()
        assertEquals(held, controller.sleepTimer.value)

        controller.resume()
        runCurrent()
        val resumed = controller.sleepTimer.value as SleepTimerState.Countdown
        assertNull(resumed.heldMs)
        assertEquals(1, resumed.remainingMinutes)

        advanceTimeBy(61_000L)
        runCurrent()
        assertEquals(SleepTimerState.Finished, controller.sleepTimer.value)
    }

    @Test fun `sleep-timer ticks refresh the notification`() = runTest {
        var refreshes = 0
        controller = newController(
            FakeEngine(),
            context = context,
            elapsedTime = { testScheduler.currentTime },
            notifyRefresh = { _, _ -> refreshes++ }
        )
        runCurrent()
        val initial = refreshes
        focusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        controller.setNowPlaying(track(uri = "spotify:track:a"), 0L)
        controller.start(MediaKey(ServiceId.Spotify, MediaType.Track, "a"), "spotify:track:a", 0L)

        controller.setSleepTimer(2)
        runCurrent()
        advanceTimeBy(60_000L)
        runCurrent()

        assertTrue("a countdown tick must rebuild the notification", refreshes > initial + 1)
    }

    @Test fun `an end-of-track timer is consumed once`() = runTest {
        controller = newController(FakeEngine())
        controller.setSleepTimerEndOfTrack()

        assertTrue(controller.consumeEndOfTrackTimer())
        assertEquals(SleepTimerState.Finished, controller.sleepTimer.value)
        assertFalse(controller.consumeEndOfTrackTimer())
    }

    @Test fun `an end-of-chapter timer fades the chapter's last seconds and pauses at silence`() =
        runTest {
            val engine = playingChapteredBook()
            controller.setSleepTimerEndOfChapter()

            // 20 s of the chapter left: outside the tail, still at unity.
            controller.updatePosition(100_000L)
            runCurrent()
            assertEquals(1f, engine.lastVolume, 0.0001f)

            // 4 s left: the ramp is timed to the chapter's end, and the pause is the ramp's own.
            controller.updatePosition(116_000L)
            runCurrent()
            advanceTimeBy(4_001L)
            runCurrent()

            assertEquals(SleepTimerState.Finished, controller.sleepTimer.value)
            assertEquals(0f, engine.lastVolume, 0.0001f)
            assertEquals("the chapter boundary pauses itself", 1, engine.pauses)
            assertFalse(controller.isActive)
        }

    @Test fun `an end-of-chapter timer falls back to end of track on a chapterless item`() =
        runTest {
            playingChapteredBook()
            controller.setSleepTimerEndOfChapter()
            assertEquals(SleepTimerState.EndOfChapter, controller.sleepTimer.value)

            controller.setNowPlaying(track(uri = "spotify:track:b"), 0L)

            assertEquals(SleepTimerState.EndOfTrack, controller.sleepTimer.value)
        }

    @Test fun `an end-of-chapter timer stays armed across another chaptered item`() = runTest {
        playingChapteredBook()
        controller.setSleepTimerEndOfChapter()

        val nextBook =
            track(uri = "jellyfin:book2").copy(id = "book2", chapters = listOf(Chapter(0L, "One")))
        controller.setNowPlaying(nextBook, 0L)

        assertEquals(SleepTimerState.EndOfChapter, controller.sleepTimer.value)
    }

    @Test fun `an end-of-chapter timer is consumed by the track end too`() = runTest {
        controller = newController(FakeEngine())
        controller.setSleepTimerEndOfChapter()

        assertTrue(controller.consumeEndOfTrackTimer())
        assertEquals(SleepTimerState.Finished, controller.sleepTimer.value)
        assertFalse(controller.consumeEndOfTrackTimer())
    }

    @Test fun `a seek during the chapter fade restores unity and re-arms at the new position`() =
        runTest {
            val engine = playingChapteredBook()
            controller.setSleepTimerEndOfChapter()

            controller.updatePosition(116_000L)
            runCurrent()
            advanceTimeBy(1_000L)
            runCurrent()
            assertTrue("the tail must be fading", engine.lastVolume < 1f)

            // Back to the chapter's start: the spent fade cancels and the timer waits for the
            // chapter's new tail instead of pausing again a second later.
            controller.seek(61_000L)
            runCurrent()
            assertEquals(1f, engine.lastVolume, 0.0001f)
            assertEquals(0, engine.pauses)

            controller.updatePosition(118_000L)
            runCurrent()
            advanceTimeBy(2_001L)
            runCurrent()
            assertEquals(SleepTimerState.Finished, controller.sleepTimer.value)
            assertEquals(1, engine.pauses)
        }

    @Test fun `finished clears when the next track starts`() = runTest {
        controller = newController(FakeEngine())
        controller.setSleepTimerEndOfTrack()
        controller.consumeEndOfTrackTimer()

        controller.setNowPlaying(track(uri = "spotify:track:b"), 0L)

        assertEquals(SleepTimerState.Off, controller.sleepTimer.value)
    }

    @Test fun `setNowPlaying keeps the source and the engine position in step`() = runTest {
        val engine = FakeEngine()
        controller = newController(engine)

        controller.setNowPlaying(track(uri = "spotify:track:a"), 12_000L)

        assertEquals(12_000L, engine.updatedPosition)
        assertEquals("spotify:track:a", controller.currentSource?.uri)
        controller.updatePosition(13_000L)
        controller.updateState(isPlaying = true, position = 14_000L)
        assertEquals(14_000L, engine.updatedPosition)
        assertTrue(engine.updatedIsPlaying)
        assertEquals(14_000L, controller.position)
    }

    @Test fun `an explicit source is kept instead of deriving it from the item`() = runTest {
        controller = newController(FakeEngine())

        controller.setNowPlaying(
            track(uri = "spotify:track:a"),
            0L,
            PlaybackSource("stream", "https://example/a")
        )

        assertEquals("https://example/a", controller.currentSource?.uri)
        assertEquals("stream", controller.currentSource?.id)
    }

    @Test fun `a notice can be set and cleared`() = runTest {
        controller = newController(FakeEngine())

        controller.emitNotice(PlaybackNotice.Reconnecting)
        assertEquals(PlaybackNotice.Reconnecting, controller.notice.value)

        controller.emitNotice(null)
        assertNull(controller.notice.value)
    }

    /**
     * The arrange step the fade cases share: audio focus granted, a controller on the test clock,
     * and one item playing, so a timer has something to fade.
     */
    private suspend fun TestScope.playingTrackA(): FakeEngine {
        focusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        val engine = FakeEngine()
        controller =
            newController(engine, context = context, elapsedTime = { testScheduler.currentTime })
        controller.setNowPlaying(track(uri = "spotify:track:a"), 0L)
        controller.start(MediaKey(ServiceId.Spotify, MediaType.Track, "a"), "spotify:track:a", 0L)
        return engine
    }

    /** Arms a one-minute timer and runs until it expires and the fade begins. */
    private fun TestScope.reachTheRamp() {
        controller.setSleepTimer(1)
        advanceTimeBy(61_000L)
        runCurrent()
    }

    /**
     * The arrange step the chapter cases share: a book-shaped track with three one-minute chapters
     * inside a three-minute item, playing on the test clock.
     */
    private suspend fun TestScope.playingChapteredBook(): FakeEngine {
        focusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        val engine = FakeEngine()
        controller =
            newController(engine, context = context, elapsedTime = { testScheduler.currentTime })
        val book = track(uri = "jellyfin:book").copy(
            id = "book",
            chapters = listOf(
                Chapter(0L, "Part 1"),
                Chapter(60_000L, "Part 2"),
                Chapter(120_000L, "Part 3")
            )
        )
        controller.setNowPlaying(book, 0L)
        controller.start(MediaKey(ServiceId.Local, MediaType.Track, "book"), "jellyfin:book", 0L)
        return engine
    }
}
