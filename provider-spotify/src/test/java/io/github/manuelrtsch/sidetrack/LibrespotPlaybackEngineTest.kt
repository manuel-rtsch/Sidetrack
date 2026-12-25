package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.SpotifyFailure
import io.github.manuelrtsch.sidetrack.data.SpotifyGateway
import io.github.manuelrtsch.sidetrack.data.SpotifyGatewayException
import io.github.manuelrtsch.sidetrack.playback.LibrespotPlaybackEngine
import io.github.manuelrtsch.sidetrack.playback.PlaybackEvent
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LibrespotPlaybackEngineTest {
    @Test fun `start loads the source and marks the engine playing`() = runTest {
        val gateway = FakeGateway()
        val engine = engine(gateway)

        engine.start(PlaybackSource("a", "spotify:track:a"), 12_000L)

        assertEquals("spotify:track:a", gateway.loadedUri)
        assertEquals(12_000L, gateway.loadedPosition)
        assertTrue(gateway.autoplay)
        assertTrue(engine.state.value.isPlaying)
        assertEquals(12_000L, engine.state.value.positionMs)
        assertEquals("spotify:track:a", engine.state.value.source?.uri)
    }

    @Test fun `a failed load clears the playing state and rethrows`() = runTest {
        val gateway = FakeGateway(failLoad = true)
        val engine = engine(gateway)

        val error = runCatching {
            engine.start(PlaybackSource("a", "spotify:track:a"), 0L)
        }.exceptionOrNull()

        assertTrue(error is SpotifyGatewayException)
        assertFalse(engine.state.value.isPlaying)
    }

    @Test fun `resume realigns the player when the audio buffer was lost`() = runTest {
        val gateway = FakeGateway()
        val engine = engine(gateway)

        val started = engine.resume(42_000L)

        assertTrue(started)
        assertEquals(42_000L, gateway.seekedTo)
        assertEquals(1, gateway.plays)
        assertTrue(engine.state.value.isPlaying)
    }

    @Test fun `pause and stop reach the gateway`() = runTest {
        val gateway = FakeGateway()
        val engine = engine(gateway)

        engine.pause()
        assertTrue(gateway.paused)
        assertFalse(engine.state.value.isPlaying)

        engine.stop()
        assertTrue(gateway.stopped)
        assertFalse(engine.state.value.isPlaying)
    }

    @Test fun `the sleep fade volume reaches the gateway`() = runTest {
        val gateway = FakeGateway()

        engine(gateway).setVolume(0.25f)

        assertEquals(0.25f, gateway.lastVolume, 0.0001f)
    }

    @Test fun `seek updates the engine position and the gateway`() = runTest {
        val gateway = FakeGateway()
        val engine = engine(gateway)

        engine.seek(90_000L)

        assertEquals(90_000L, gateway.seekedTo)
        assertEquals(90_000L, engine.state.value.positionMs)
    }

    @Test fun `reconfigure reloads the current source at the same position`() = runTest {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        val source = PlaybackSource("a", "spotify:track:a")

        val rebuilt = engine.reconfigure(source, 30_000L, wasPlaying = true)

        assertTrue(rebuilt)
        assertTrue(gateway.recreated)
        assertEquals("spotify:track:a", gateway.loadedUri)
        assertEquals(30_000L, gateway.loadedPosition)
        assertTrue(gateway.autoplay)
        assertTrue(engine.state.value.isPlaying)
    }

    @Test fun `a resume during a silent rebuild load asks for autoplay instead of a queued play`() =
        runTest {
            // Field log 2026-11-22: pause → setting change → silent rebuild load → resume 3 s later.
            // librespot finished the silent load first (emitting `paused`) and only then processed the
            // queued play, so the user waited 8.5 s for audio and the lock screen showed paused.
            val gateway = FakeGateway()
            val engine = engine(gateway)
            val source = PlaybackSource("a", "spotify:track:a")
            engine.reconfigure(source, 5_000L, wasPlaying = false)
            assertFalse(gateway.autoplay)
            assertEquals(1, gateway.loads)

            val started = engine.resume(5_000L)

            assertTrue(started)
            assertEquals("the item is fetched again with autoplay", 2, gateway.loads)
            assertTrue(gateway.autoplay)
            assertEquals("spotify:track:a", gateway.loadedUri)
            assertEquals(5_000L, gateway.loadedPosition)
            assertNull("a superseded load needs no seek", gateway.seekedTo)
            assertEquals("and no queued play behind the fetch", 0, gateway.plays)
        }

    @Test fun `once the silent load reports, a resume is a normal seek and play`() = runTest {
        val gateway = FakeGateway()
        var event: String? = null
        val engine = LibrespotPlaybackEngine(
            gateway = gateway,
            audio = null,
            eventSource = { event }
        )
        val source = PlaybackSource("a", "spotify:track:a")
        engine.reconfigure(source, 5_000L, wasPlaying = false)
        event = """{"type":"paused","uri":"spotify:track:a","positionMs":5000}"""
        assertTrue(engine.pollEvent() is PlaybackEvent.Paused)

        engine.resume(5_000L)

        assertEquals("no reload once the player has settled", 1, gateway.loads)
        assertEquals(5_000L, gateway.seekedTo)
        assertEquals(1, gateway.plays)
    }

    @Test fun `reconfigure without a player reports that nothing was rebuilt`() = runTest {
        val gateway = FakeGateway(recreate = false)
        val engine = engine(gateway)

        val rebuilt = engine.reconfigure(PlaybackSource("a", "spotify:track:a"), 0L, false)

        assertFalse(rebuilt)
        assertNull(gateway.loadedUri)
    }

    @Test fun `a reconfigure during playback is deferred until the next start`() = runTest {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        val first = PlaybackSource("a", "spotify:track:a")
        val second = PlaybackSource("b", "spotify:track:b")
        engine.start(first, 0L)
        val loadsAfterStart = gateway.loads

        val rebuilt = engine.reconfigure(first, 0L, wasPlaying = true)

        // A rebuild stops the sink and fetches the item again, which is audible mid-track.
        assertFalse(rebuilt)
        assertEquals(0, gateway.recreates)
        assertEquals(loadsAfterStart, gateway.loads)
        assertTrue(engine.state.value.isPlaying)

        engine.start(second, 0L)

        // The player is rebuilt without a reload of the old item; the new start's load feeds it.
        assertEquals(1, gateway.recreates)
        assertEquals(loadsAfterStart + 1, gateway.loads)
        assertEquals("spotify:track:b", gateway.loadedUri)
    }

    @Test fun `a deferred reconfigure applies on pause`() = runTest {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        val source = PlaybackSource("a", "spotify:track:a")
        engine.start(source, 12_000L)

        engine.reconfigure(source, 12_000L, wasPlaying = true)
        engine.pause()

        assertEquals(1, gateway.recreates)
        assertEquals(2, gateway.loads)
        assertEquals(12_000L, gateway.loadedPosition)
        // The pause is already silent, so the reload must not start audio behind the user's back.
        assertFalse(gateway.autoplay)
        assertFalse(engine.state.value.isPlaying)
    }

    @Test fun `a deferred rebuild that fails on pause is swallowed`() = runTest {
        val gateway = FakeGateway(failRecreate = true)
        val engine = engine(gateway)
        val source = PlaybackSource("a", "spotify:track:a")
        engine.start(source, 0L)
        engine.reconfigure(source, 0L, wasPlaying = true)

        engine.pause()

        assertTrue(gateway.paused)
        assertFalse(engine.state.value.isPlaying)
        assertFalse(engine.state.value.isBuffering)
    }

    @Test fun `a deferred rebuild that fails on the next start does not block the new item`() = runTest {
        val gateway = FakeGateway(failRecreate = true)
        val engine = engine(gateway)
        engine.start(PlaybackSource("a", "spotify:track:a"), 0L)
        engine.reconfigure(PlaybackSource("a", "spotify:track:a"), 0L, wasPlaying = true)

        engine.start(PlaybackSource("b", "spotify:track:b"), 0L)

        assertEquals("spotify:track:b", gateway.loadedUri)
        assertTrue(engine.state.value.isPlaying)
    }

    @Test fun `a start that was invalidated while loading does not begin playback`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val gateway = FakeGateway(loadGate = gate)
        val engine = engine(gateway)
        val job = launch { engine.start(PlaybackSource("a", "spotify:track:a"), 0L) }
        runCurrent()

        engine.invalidateCommands()
        gate.complete(Unit)
        job.join()

        assertFalse(engine.state.value.isPlaying)
        assertEquals("spotify:track:a", gateway.loadedUri)
    }

    @Test fun `disconnect stops the player before dropping the session`() = runTest {
        val gateway = FakeGateway()
        val engine = engine(gateway)
        engine.start(PlaybackSource("a", "spotify:track:a"), 0L)

        engine.disconnect()

        assertTrue(gateway.stopped)
        assertTrue(gateway.disconnected)
        assertFalse(engine.state.value.isPlaying)
    }

    @Test fun `pollEvent parses the native protocol into typed events`() = runTest {
        val engine = engine(FakeGateway(), event = """{"type":"position","positionMs":1234}""")

        assertEquals(PlaybackEvent.Position(1_234L), engine.pollEvent())
    }

    @Test fun `pollEvent returns null when the native queue is empty`() = runTest {
        val engine = engine(FakeGateway(), event = null)

        assertNull(engine.pollEvent())
    }

    @Test fun `updateState and updatePosition keep the engine state in step`() {
        val engine = engine(FakeGateway())

        engine.updateState(true, 5_000L)
        assertTrue(engine.state.value.isPlaying)
        assertEquals(5_000L, engine.state.value.positionMs)

        engine.updatePosition(6_000L)
        assertEquals(6_000L, engine.state.value.positionMs)
    }

    @Test fun `event parsing covers every librespot event type`() {
        assertEquals(
            PlaybackEvent.Loading("spotify:track:a", 10L, 7L),
            PlaybackEvent.fromJson(
                """{"type":"loading","uri":"spotify:track:a","positionMs":10,"playRequestId":7}"""
            )
        )
        assertEquals(
            PlaybackEvent.Playing("spotify:track:a", 20L),
            PlaybackEvent.fromJson("""{"type":"playing","uri":"spotify:track:a","positionMs":20}""")
        )
        assertEquals(
            PlaybackEvent.Paused("spotify:track:a", null),
            PlaybackEvent.fromJson("""{"type":"paused","uri":"spotify:track:a"}""")
        )
        assertEquals(
            PlaybackEvent.Seeked(30L),
            PlaybackEvent.fromJson("""{"type":"seeked","positionMs":30}""")
        )
        assertEquals(
            PlaybackEvent.PositionCorrection(40L),
            PlaybackEvent.fromJson("""{"type":"positionCorrection","positionMs":40}""")
        )
        assertEquals(
            PlaybackEvent.Shuffle(true),
            PlaybackEvent.fromJson("""{"type":"shuffle","shuffle":true}""")
        )
        assertEquals(
            PlaybackEvent.Repeat(track = false, context = true),
            PlaybackEvent.fromJson("""{"type":"repeat","context":true}""")
        )
        assertEquals(
            PlaybackEvent.Ended("spotify:track:a"),
            PlaybackEvent.fromJson("""{"type":"ended","uri":"spotify:track:a"}""")
        )
        assertEquals(
            PlaybackEvent.Stopped("spotify:track:a", 9L),
            PlaybackEvent.fromJson(
                """{"type":"stopped","uri":"spotify:track:a","playRequestId":9}"""
            )
        )
        assertEquals(
            PlaybackEvent.Unavailable("spotify:track:a"),
            PlaybackEvent.fromJson("""{"type":"unavailable","uri":"spotify:track:a"}""")
        )
        assertEquals(
            PlaybackEvent.Unavailable(
                "spotify:track:a",
                reason = PlaybackEvent.REASON_AUDIO_KEY
            ),
            PlaybackEvent.fromJson(
                """{"type":"unavailable","uri":"spotify:track:a","reason":"audio_key"}"""
            )
        )
        assertEquals(
            PlaybackEvent.Unknown("something-new"),
            PlaybackEvent.fromJson("""{"type":"something-new"}""")
        )
        assertEquals(
            PlaybackEvent.Unknown("malformed"),
            PlaybackEvent.fromJson("not json")
        )
    }

    private fun engine(gateway: SpotifyGateway, event: String? = null) = LibrespotPlaybackEngine(
        gateway = gateway,
        audio = null,
        eventSource = { event }
    )

    private class FakeGateway(
        private val failLoad: Boolean = false,
        private val recreate: Boolean = true,
        private val failRecreate: Boolean = false,
        private val loadGate: CompletableDeferred<Unit>? = null
    ) : SpotifyGateway {
        var loadedUri: String? = null
        var loadedPosition: Long? = null
        var autoplay = false
        var paused = false
        var stopped = false
        var recreated = false
        var recreates = 0
        var loads = 0
        var plays = 0
        var seekedTo: Long? = null
        var disconnected = false
        var lastVolume = 1f

        override suspend fun connect(accessToken: String) = Unit
        override suspend fun disconnect() {
            disconnected = true
        }
        override suspend fun recreatePlayer(): Boolean {
            recreated = true
            recreates++
            if (failRecreate) throw IllegalStateException("no player")
            return recreate
        }
        override suspend fun preload(uri: String) = Unit

        override fun setVolume(multiplier: Float) {
            lastVolume = multiplier
        }

        override suspend fun load(uri: String, positionMs: Long, autoplay: Boolean) {
            loadGate?.await()
            if (failLoad) throw SpotifyGatewayException(SpotifyFailure.TrackUnavailable, "missing")
            loadedUri = uri
            loadedPosition = positionMs
            this.autoplay = autoplay
            loads++
        }

        override suspend fun play() {
            plays++
        }
        override suspend fun pause() {
            paused = true
        }
        override suspend fun stop() {
            stopped = true
        }
        override suspend fun seek(positionMs: Long) {
            seekedTo = positionMs
        }
    }
}
