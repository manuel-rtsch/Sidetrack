package io.github.manuelrtsch.sidetrack.youtube

import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pins what a byte-addressed player is allowed to assume about a forward-only stream.
 *
 * The two cases that matter are the two a `DataSource` cannot answer: an offset inside what was
 * already read comes out of the window, and an offset behind the window is served by re-reading
 * rather than by guessing — a seek may be slow, it may never be wrong.
 */
class SabrByteStreamTest {
    private val bytes = ByteArray(1024) { (it % 251).toByte() }

    @Test
    fun `a read walks the stream in order`() = runTest {
        val source = chunked()
        val buffer = ByteArray(64)

        assertEquals(64, source.stream.read(0, buffer, 64))
        assertArrayEquals(bytes.copyOfRange(0, 64), buffer)
        assertEquals(64, source.stream.read(64, buffer, 64))
        assertArrayEquals(bytes.copyOfRange(64, 128), buffer)
        assertEquals(1, source.opens)
    }

    @Test
    fun `an offset past what has arrived reads forward to it`() = runTest {
        val source = chunked()
        val buffer = ByteArray(32)

        assertEquals(32, source.stream.read(500, buffer, 32))
        assertArrayEquals(bytes.copyOfRange(500, 532), buffer)
        // Nothing was reopened: a forward read is a drop, not a second stream.
        assertEquals(1, source.opens)
    }

    @Test
    fun `an offset inside the window answers from memory`() = runTest {
        val source = chunked()
        val buffer = ByteArray(16)

        assertEquals(16, source.stream.read(800, buffer, 16))
        assertEquals(16, source.stream.read(200, buffer, 16))
        assertArrayEquals(bytes.copyOfRange(200, 216), buffer)
        assertEquals("the window covers it, so nothing is fetched again", 1, source.opens)
    }

    @Test
    fun `an offset behind the window restarts and re-reads`() = runTest {
        // A 300-byte window over a 1 KB stream: the first chunks are long gone by the end.
        val source = chunked(chunkSize = 100, windowBytes = 300)
        val buffer = ByteArray(16)

        assertEquals(16, source.stream.read(900, buffer, 16))
        assertEquals(1, source.opens)
        assertEquals(16, source.stream.read(0, buffer, 16))
        assertArrayEquals(bytes.copyOfRange(0, 16), buffer)
        assertEquals(2, source.opens)
    }

    @Test
    fun `the end of the stream answers minus one, and only the end`() = runTest {
        val source = chunked(chunkSize = 256)
        val buffer = ByteArray(16)

        assertEquals(16, source.stream.read(bytes.size - 16L, buffer, 16))
        assertEquals(-1, source.stream.read(bytes.size.toLong(), buffer, 16))
        // Past the end is still the end: not an error, and not a restart.
        assertEquals(-1, source.stream.read(bytes.size + 100L, buffer, 16))
        assertEquals(1, source.opens)
    }

    @Test
    fun `a read may span chunk boundaries`() = runTest {
        val source = chunked(chunkSize = 7)
        val buffer = ByteArray(50)

        assertEquals(50, source.stream.read(3, buffer, 50))
        assertArrayEquals(bytes.copyOfRange(3, 53), buffer)
    }

    @Test
    fun `a failed flow is a failure, not a short track`() = runTest {
        var opens = 0
        val stream = SabrByteStream(backgroundScope, SabrByteStream.DEFAULT_WINDOW_BYTES) {
            opens++
            flow {
                emit(bytes.copyOfRange(0, 100))
                throw IOException("SABR request failed with HTTP 403")
            }
        }
        val buffer = ByteArray(64)

        assertEquals(64, stream.read(0, buffer, 64))
        val failure = runCatching { stream.read(200, buffer, 64) }.exceptionOrNull()
        assertEquals("SABR request failed with HTTP 403", failure?.message)
        assertEquals(1, opens)
    }

    @Test
    fun `a hibernated stream stays addressable and re-reads`() = runTest {
        val source = chunked(chunkSize = 100)
        val buffer = ByteArray(16)

        source.stream.read(500, buffer, 16)
        source.stream.hibernate()
        assertEquals(16, source.stream.read(500, buffer, 16))
        assertArrayEquals(bytes.copyOfRange(500, 516), buffer)
        assertEquals(2, source.opens)
    }

    @Test
    fun `the window is bounded, so a long stream cannot pin the heap`() = runTest {
        val source = chunked(chunkSize = 64, windowBytes = 200)
        val buffer = ByteArray(16)

        source.stream.read(900, buffer, 16)
        // Only the tail is held: the window starts within one chunk of the read offset.
        assertEquals(true, source.stream.windowStart >= 900 - 200)
        assertEquals(true, source.stream.windowStart <= 900)
    }

    private fun TestScope.chunked(
        chunkSize: Int = 100,
        windowBytes: Int = SabrByteStream.DEFAULT_WINDOW_BYTES
    ): Source {
        val counter = intArrayOf(0)
        val open: suspend () -> Flow<ByteArray> = {
            counter[0]++
            flow { bytes.asList().chunked(chunkSize).forEach { emit(it.toByteArray()) } }
        }
        return Source(SabrByteStream(backgroundScope, windowBytes, open), counter)
    }

    private class Source(val stream: SabrByteStream, private val counter: IntArray) {
        val opens: Int get() = counter[0]
    }
}
