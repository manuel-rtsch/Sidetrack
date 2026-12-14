package io.github.manuelrtsch.sidetrack

import android.os.Looper
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.Media3PlaybackEngine
import io.github.manuelrtsch.sidetrack.playback.Media3Player
import io.github.manuelrtsch.sidetrack.playback.Media3PlayerListener
import io.github.manuelrtsch.sidetrack.playback.Media3PlayerStatus
import io.github.manuelrtsch.sidetrack.playback.MediaSessionRegistry
import io.github.manuelrtsch.sidetrack.playback.PlaybackController
import io.github.manuelrtsch.sidetrack.playback.PlaybackEvent
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import io.github.manuelrtsch.sidetrack.playback.isPlaying
import io.github.manuelrtsch.sidetrack.test.TestAudioStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class Media3PlaybackEngineTest {
    @Test fun `start prepares the HTTP source with its headers`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val source =
            PlaybackSource(
                "navidrome:track:1",
                "http://host/stream?id=1",
                mapOf("X-Token" to "abc")
            )

        engine.start(source, 12_000L)

        assertEquals(source, player.prepared)
        assertEquals(12_000L, player.preparedPosition)
        assertTrue(player.preparedPlayWhenReady)
        assertTrue(engine.state.value.isPlaying)
        assertEquals(12_000L, engine.state.value.positionMs)
        assertEquals(source, engine.state.value.source)
    }

    @Test fun `buffering and ready drive the buffering state and a loading event`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        engine.start(PlaybackSource("a", "http://host/a"), 0L)

        player.emitStatus(Media3PlayerStatus.Buffering)

        assertTrue(engine.state.value.isBuffering)
        assertEquals(PlaybackEvent.Loading("http://host/a", 0L), engine.pollEvent())

        player.emitStatus(Media3PlayerStatus.Ready)

        assertFalse(engine.state.value.isBuffering)
        assertNull(engine.pollEvent())
    }

    @Test fun `playing and paused become typed events`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        engine.start(PlaybackSource("a", "http://host/a"), 0L)

        player.emitIsPlaying(true)
        assertTrue(engine.state.value.isPlaying)
        assertEquals(PlaybackEvent.Playing("http://host/a", 0L), engine.pollEvent())

        player.wantsToPlay = false
        player.emitIsPlaying(false)
        assertFalse(engine.state.value.isPlaying)
        assertEquals(PlaybackEvent.Paused("http://host/a", 0L), engine.pollEvent())
    }

    @Test fun `a refill after a seek is not a pause`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        engine.start(PlaybackSource("a", "http://host/a"), 0L)
        player.emitIsPlaying(true)
        engine.pollEvent()

        // What ExoPlayer does on every seek: it drops out of ready to refill, and isPlaying goes
        // false while playWhenReady stays true.
        player.emitStatus(Media3PlayerStatus.Buffering)
        player.emitIsPlaying(false)

        assertEquals(PlaybackEvent.Loading("http://host/a", 0L), engine.pollEvent())
        assertNull("a refill must not report a pause", engine.pollEvent())
        assertTrue(engine.state.value.isBuffering)

        // The refill ends where it began: the player is playing, the transport never left.
        player.emitStatus(Media3PlayerStatus.Ready)
        player.emitIsPlaying(true)

        assertEquals(PlaybackEvent.Playing("http://host/a", 0L), engine.pollEvent())
        assertFalse(engine.state.value.isBuffering)
    }

    @Test fun `seek updates the position and reports a seeked event`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        engine.start(PlaybackSource("a", "http://host/a"), 0L)

        engine.seek(42_000L)

        assertEquals(42_000L, player.seekedTo)
        assertEquals(42_000L, engine.state.value.positionMs)
        assertEquals(PlaybackEvent.Seeked(42_000L), engine.pollEvent())
    }

    @Test fun `ended stops the engine and reports the end`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        engine.start(PlaybackSource("a", "http://host/a"), 0L)

        player.emitStatus(Media3PlayerStatus.Ended)

        assertFalse(engine.state.value.isPlaying)
        assertEquals(PlaybackEvent.Ended("http://host/a"), engine.pollEvent())
    }

    @Test fun `a player error reports unavailable without taking the stall path`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        var failure: Throwable? = null
        engine.onFailure = { failure = it }
        engine.start(PlaybackSource("a", "http://host/a"), 0L)

        player.emitError(IllegalStateException("decoder"))

        // The engine spends its one retry on the first error instead of reporting the item.
        assertEquals("http://host/a", player.prepared?.uri)

        player.emitError(IllegalStateException("decoder"))

        // The owner skips the item from the event; treating it as a silent drain would stop the
        // player and retry the same unplayable source.
        assertNull(failure)
        assertFalse(engine.state.value.isPlaying)
        assertEquals(PlaybackEvent.Unavailable("http://host/a"), engine.pollEvent())
    }

    @Test fun `stop does not report a stopped event`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        engine.start(PlaybackSource("a", "http://host/a"), 0L)

        engine.stop()

        assertTrue(player.stopped)
        assertFalse(engine.state.value.isPlaying)
        assertNull(engine.pollEvent())
    }

    @Test fun `resume without a source reports failure`() = runTest {
        val engine = Media3PlaybackEngine { FakeMedia3Player() }

        assertFalse(engine.resume(0L))
    }

    @Test fun `a buffer that resolves does not later report a stall`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val source = PlaybackSource("a", "http://host/a")
        engine.start(source, 0L)

        player.emitStatus(Media3PlayerStatus.Buffering)
        assertEquals(PlaybackEvent.Loading(source.uri, 0L), engine.pollEvent())
        player.emitStatus(Media3PlayerStatus.Ready)

        // Past the engine's stall budget: the item already recovered, so nothing may fire.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))

        assertNull(engine.pollEvent())
        assertTrue(engine.state.value.isPlaying)
        assertFalse(engine.state.value.isBuffering)
    }

    @Test fun `a buffer that never resolves reports a transient stall`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val source = PlaybackSource("a", "http://host/a")
        engine.start(source, 0L)

        player.emitStatus(Media3PlayerStatus.Buffering)
        assertEquals(PlaybackEvent.Loading(source.uri, 0L), engine.pollEvent())

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))

        assertEquals(PlaybackEvent.Unavailable(source.uri, transient = true), engine.pollEvent())
        assertFalse(engine.state.value.isPlaying)
    }

    @Test fun `resuming after the player ended replays from the start`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val source = PlaybackSource("a", "http://host/a")
        engine.start(source, 0L)
        player.emitStatus(Media3PlayerStatus.Ended)
        engine.pollEvent()

        val resumed = engine.resume(42_000L)

        assertTrue(resumed)
        assertEquals(source, player.prepared)
        assertEquals(0L, player.preparedPosition)
        assertTrue(player.preparedPlayWhenReady)
        assertTrue(engine.state.value.isPlaying)
    }

    @Test fun `resuming a stopped player keeps its offset`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val source = PlaybackSource("a", "http://host/a")
        engine.start(source, 0L)
        player.emitStatus(Media3PlayerStatus.Idle)

        val resumed = engine.resume(42_000L)

        assertTrue(resumed)
        assertEquals(42_000L, player.preparedPosition)
    }

    @Test fun `an error retries at the player's own position`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val source = PlaybackSource("a", "http://host/a")
        engine.start(source, 0L)
        player.currentPositionValue = 77_000L

        player.emitError(IllegalStateException("transient"))

        assertEquals(source, player.prepared)
        assertEquals(77_000L, player.preparedPosition)
    }

    @Test fun `reconfigure releases the old player and reloads the source`() = runTest {
        val players = mutableListOf<FakeMedia3Player>()
        val engine = Media3PlaybackEngine {
            FakeMedia3Player().also { players += it }
        }
        val source = PlaybackSource("a", "http://host/a")
        engine.start(source, 0L)

        val rebuilt = engine.reconfigure(source, 30_000L, wasPlaying = true)

        assertTrue(rebuilt)
        assertEquals(2, players.size)
        assertTrue(players[0].released)
        assertEquals(source, players[1].prepared)
        assertEquals(30_000L, players[1].preparedPosition)
        assertTrue(players[1].preparedPlayWhenReady)
        assertTrue(engine.state.value.isPlaying)
    }

    @Test fun `disconnect releases the player and clears the state`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        engine.start(PlaybackSource("a", "http://host/a"), 0L)

        engine.disconnect()

        assertTrue(player.released)
        assertNull(engine.state.value.source)
        assertFalse(engine.state.value.isPlaying)
    }

    @Test fun `preload only lines up a source behind the item the player holds`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val current = PlaybackSource("a", "http://host/a")
        val next = PlaybackSource("b", "http://host/b")
        engine.start(current, 0L)

        engine.preload(current.uri, next)
        assertEquals(listOf(current.uri to next), player.preloads)

        engine.preload("http://host/stale", next)
        assertEquals(1, player.preloads.size)
    }

    @Test fun `an automatic transition reports the previous end and adopts the next item`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val first = PlaybackSource("a", "http://host/a")
        val second = PlaybackSource("b", "http://host/b")
        engine.start(first, 0L)

        player.emitTransition(second)

        assertEquals(PlaybackEvent.Ended(first.uri), engine.pollEvent())
        assertEquals(second, engine.state.value.source)
        assertEquals(0L, engine.state.value.positionMs)
    }

    @Test fun `a transition to a repeated URI still reports the previous end`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val first = PlaybackSource("a", "http://host/a")
        engine.start(first, 0L)

        player.emitTransition(first.copy())

        assertEquals(PlaybackEvent.Ended(first.uri), engine.pollEvent())
        assertEquals(0L, engine.state.value.positionMs)
    }

    @Test fun `a gapless start of the item already sounding does not prepare it again`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val first = PlaybackSource("a", "http://host/a")
        val second = PlaybackSource("b", "http://host/b")
        engine.start(first, 0L)
        player.emitTransition(second)
        engine.pollEvent()

        engine.start(second, 0L, keepAudioSink = true)

        assertEquals(first.uri, player.prepared?.uri)
        assertEquals(PlaybackEvent.Playing(second.uri, 0L), engine.pollEvent())
        assertEquals(second, engine.state.value.source)
    }

    @Test fun `a gapless start of a re-resolved url does not prepare it again`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        val first = PlaybackSource("a", "http://host/a")
        val preloaded = PlaybackSource("b", "http://host/b?sig=old")
        engine.start(first, 0L)
        player.emitTransition(preloaded)
        engine.pollEvent()

        // Re-resolving the same item yields a fresh signed URL; it is still the same item.
        val reResolved = PlaybackSource("b", "http://host/b?sig=new")
        engine.start(reResolved, 0L, keepAudioSink = true)

        assertEquals(first.uri, player.prepared?.uri)
        assertEquals(PlaybackEvent.Playing(reResolved.uri, 0L), engine.pollEvent())
        assertEquals(reResolved, engine.state.value.source)
    }

    @Test fun `the sleep fade volume reaches the player`() = runTest {
        val player = FakeMedia3Player()
        val engine = Media3PlaybackEngine { player }
        engine.start(PlaybackSource("a", "http://host/a"), 0L)

        engine.setVolume(0.4f)

        assertEquals(0.4f, player.lastVolume, 0.0001f)
    }

    @Test fun `a fake HTTP source serves the stream with range requests and headers`() {
        TestAudioStream(requireToken = "secret").use { stream ->
            val connection = (URL(stream.authUrl).openConnection() as HttpURLConnection).apply {
                setRequestProperty(TestAudioStream.TOKEN_HEADER, "secret")
                setRequestProperty("Range", "bytes=100-199")
            }

            assertEquals(206, connection.responseCode)
            assertEquals(
                "bytes 100-199/${TestAudioStream.WAV.size}",
                connection.getHeaderField("Content-Range")
            )
            assertEquals(100, connection.inputStream.use { it.readBytes() }.size)
            assertEquals("bytes=100-199", stream.requests.single().range)
            assertEquals("secret", stream.requests.single().token)
        }
    }

    @Test fun `the shared controller plays an HTTP source through the Media3 engine`() = runTest {
        TestAudioStream(requireToken = "secret").use { stream ->
            val player = FakeMedia3Player()
            val engine = Media3PlaybackEngine { player }
            val registry = MediaSessionRegistry()
            val controller = PlaybackController(
                engine,
                CoroutineScope(StandardTestDispatcher(testScheduler)),
                registry
            )
            val key = MediaKey(ServiceId.Navidrome, MediaType.Track, "1")

            controller.start(
                key,
                stream.authUrl,
                0L,
                headers = mapOf(TestAudioStream.TOKEN_HEADER to "secret")
            )

            assertSame(controller, registry.active)
            assertTrue(controller.isActive)
            assertEquals(stream.authUrl, player.prepared?.uri)
            assertEquals("secret", player.prepared?.headers?.get(TestAudioStream.TOKEN_HEADER))
            assertEquals(stream.authUrl, controller.currentSource?.uri)
        }
    }

    private class FakeMedia3Player : Media3Player {
        override var listener: Media3PlayerListener? = null

        var prepared: PlaybackSource? = null
        var preparedPosition: Long? = null
        var preparedPlayWhenReady = false
        var seekedTo: Long? = null
        var stopped = false
        var released = false
        val preloads = mutableListOf<Pair<String, PlaybackSource>>()
        var currentUriValue: String? = null
        var lastVolume = 1f
        var currentPositionValue: Long = 0L
        var statusValue: Media3PlayerStatus = Media3PlayerStatus.Idle

        override fun prepare(
            source: PlaybackSource,
            startPositionMs: Long,
            playWhenReady: Boolean
        ) {
            prepared = source
            preparedPosition = startPositionMs
            preparedPlayWhenReady = playWhenReady
            currentUriValue = source.uri
            currentPositionValue = startPositionMs
            statusValue = Media3PlayerStatus.Buffering
            wantsToPlay = playWhenReady
        }

        override fun preload(afterUri: String, source: PlaybackSource) {
            if (currentUriValue != afterUri) return
            preloads += afterUri to source
            currentUriValue = source.uri
        }

        override val currentUri: String? get() = currentUriValue

        override fun setVolume(multiplier: Float) {
            lastVolume = multiplier
        }

        override fun play() = Unit
        override fun pause() = Unit
        override fun stop() {
            stopped = true
        }

        override fun seekTo(positionMs: Long) {
            seekedTo = positionMs
            currentPositionValue = positionMs
            // ExoPlayer reports a seek as a position discontinuity; mirror that here.
            listener?.onPositionDiscontinuity(positionMs)
        }

        override fun release() {
            released = true
        }

        override val isPlaying: Boolean = false
        override val currentPositionMs: Long get() = currentPositionValue
        override val status: Media3PlayerStatus get() = statusValue

        /** What ExoPlayer would say it wants, which stays true through a refill. */
        var wantsToPlay: Boolean = false
        override val playWhenReady: Boolean get() = wantsToPlay

        fun emitStatus(status: Media3PlayerStatus) {
            statusValue = status
            listener?.onStatusChanged(status)
        }

        fun emitIsPlaying(isPlaying: Boolean) = listener?.onIsPlayingChanged(isPlaying)
        fun emitError(error: Throwable) = listener?.onPlayerError(error)

        fun emitTransition(source: PlaybackSource) {
            currentUriValue = source.uri
            currentPositionValue = 0L
            listener?.onItemTransition(source)
        }
    }
}
