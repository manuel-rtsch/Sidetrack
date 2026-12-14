package io.github.manuelrtsch.sidetrack.youtube

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The bytes of one SABR stream, addressed the way a player addresses a file.
 *
 * SABR can only be read forwards: one request asks for the next stretch of media starting at a
 * millisecond position, and the answer is a run of segments. A player asks the opposite question —
 * "give me 64 KB from byte 4 000 000" — and asks it again after a seek, from a byte offset it has no
 * time for. This is the thing in between: it keeps the last [windowBytes] of what it read, answers
 * any offset inside that window from memory, and answers an offset further on by reading and
 * discarding until it arrives there.
 *
 * A seek behind the window restarts the flow at zero and drops forward to the same offset. That is
 * the whole trade: a backward seek costs a re-read instead of a wrong answer, which is the only
 * acceptable direction to be wrong in. Nothing here starts a stream until a read asks for a byte,
 * so an idle track costs nothing and a stopped one stops.
 *
 * Every read is serialised: the flow is single-consumer, and two players interleaving two
 * independent walks would ask the same stream to be in two places.
 */
internal class SabrByteStream(
    private val scope: CoroutineScope,
    private val windowBytes: Int = DEFAULT_WINDOW_BYTES,
    private val open: suspend () -> Flow<ByteArray>
) {
    private class Stored(val offset: Long, val data: ByteArray)

    private class Upstream(val channel: Channel<ByteArray>, val job: Job)

    private val mutex = Mutex()
    private val kept = ArrayDeque<Stored>()
    private var keptBytes = 0
    private var upstream: Upstream? = null

    /** Bytes consumed from the flow since it last started: the offset the next chunk begins at. */
    private var position = 0L
    private var ended = false
    private var failure: Throwable? = null

    /** The first byte still in memory; everything before it needs a restart to serve. */
    val windowStart: Long get() = kept.firstOrNull()?.offset ?: position

    /**
     * Reads from [offset] into [destination], at most [length] bytes, and answers what it wrote.
     *
     * -1 is the end of the stream, and only the end of the stream: a read that starts before the
     * window and a read past what has arrived are both served, by restarting or by reading forward.
     */
    suspend fun read(offset: Long, destination: ByteArray, length: Int): Int = mutex.withLock {
        require(offset >= 0) { "SABR has no bytes before zero" }
        if (offset < windowStart) restart()
        var written = 0
        // A read keeps pulling until it is full or the stream ends, so a chunk boundary is not
        // reported as a short read the player has to loop around.
        while (written < length) {
            while (position <= offset + written && !ended) advance()
            val copied = copy(offset + written, destination, written, length - written)
            if (copied <= 0) break
            written += copied
        }
        if (written > 0) return@withLock written
        // A failure only matters where the bytes it would have produced are the bytes asked for;
        // what is already kept stays readable.
        failure?.let { throw it }
        -1
    }

    /**
     * Drops the running flow and what it read, keeping the stream addressable.
     *
     * The socket it is served on keeps its port, so a player that comes back later reads the same
     * URL and pays for a restart rather than for a dead link.
     */
    suspend fun hibernate() = mutex.withLock { restart() }

    private fun copy(
        offset: Long,
        destination: ByteArray,
        destinationOffset: Int,
        length: Int
    ): Int {
        val first = kept.indexOfFirst { offset < it.offset + it.data.size }
        if (first < 0) return -1
        var written = 0
        var cursor = offset
        var index = first
        while (written < length && index < kept.size) {
            val chunk = kept[index]
            val from = (cursor - chunk.offset).toInt()
            val count = minOf(length - written, chunk.data.size - from)
            System.arraycopy(chunk.data, from, destination, destinationOffset + written, count)
            written += count
            cursor += count
            index++
        }
        return written
    }

    private suspend fun advance() {
        val current = upstream ?: start()
        while (true) {
            val chunk = current.channel.receiveCatching().getOrNull()
            if (chunk == null) {
                // The flow either finished the track or failed; a failure is not a short track, so
                // it travels to the reader instead of ending the body quietly.
                ended = true
                return
            }
            if (chunk.isEmpty()) continue
            keep(Stored(position, chunk))
            position += chunk.size
            return
        }
    }

    private fun keep(chunk: Stored) {
        kept.addLast(chunk)
        keptBytes += chunk.data.size
        while (keptBytes > windowBytes && kept.size > 1) {
            keptBytes -= kept.removeFirst().data.size
        }
    }

    private fun start(): Upstream {
        val channel = Channel<ByteArray>(capacity = PREFETCH_CHUNKS)
        val job = scope.launch {
            try {
                open().collect { channel.send(it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Throwable) {
                failure = failed
            } finally {
                channel.close()
            }
        }
        return Upstream(channel, job).also { upstream = it }
    }

    private fun restart() {
        upstream?.let {
            it.channel.cancel()
            it.job.cancel()
        }
        upstream = null
        kept.clear()
        keptBytes = 0
        position = 0L
        ended = false
        failure = null
    }

    internal companion object {
        /** Two megabytes: a couple of minutes of the ~146 kbps stream, and enough for a scrub back. */
        const val DEFAULT_WINDOW_BYTES: Int = 2 * 1024 * 1024

        /** How far the flow may run ahead of the reader; the segments are tens of kilobytes each. */
        const val PREFETCH_CHUNKS: Int = 2
    }
}
