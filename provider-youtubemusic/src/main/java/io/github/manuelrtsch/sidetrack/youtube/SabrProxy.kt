package io.github.manuelrtsch.sidetrack.youtube

import android.util.Log
import com.metrolist.innertubex.sabr.ExperimentalSabrApi
import com.metrolist.innertubex.sabr.SabrAudioStream
import com.metrolist.innertubex.sabr.SabrBootstrap
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.ktor.client.HttpClient
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One SABR playback, served to Media3 as an ordinary HTTP file on loopback.
 *
 * The shape is deliberate. A `DataSource` cannot answer `open(offset)` truthfully for SABR — the
 * stream is indexed in milliseconds and no byte↔time map exists at that point — while an HTTP URL
 * leaves ExoPlayer's extractor, seek, buffer and resume behaviour exactly as they are for every
 * other provider. So the player fetches a localhost URL, and [SabrByteStream] does the translation.
 *
 * The URL carries a per-play token and the socket is bound to `127.0.0.1`, so nothing off the device
 * can address it, and a play is only ever served by the proxy that minted it.
 */
internal class SabrProxy(
    private val scope: CoroutineScope,
    private val stream: SabrByteStream,
    private val contentType: String,
    private val contentLength: Long?
) : AutoCloseable {
    private val token = newToken()

    private val server = ServerSocket().apply {
        reuseAddress = true
        bind(InetSocketAddress(InetAddress.getByName(LOOPBACK), 0), BACKLOG)
    }

    private val accept: Job = scope.launch(Dispatchers.IO) { acceptLoop() }

    /** When the last request arrived or finished, for the caller that hibernates idle plays. */
    @Volatile
    var lastRequestAtMs: Long = now()
        private set

    /** Connections being served: a play with one open is not idle, whatever the clock says. */
    @Volatile
    var activeConnections: Int = 0
        private set

    val url: String = "http://$LOOPBACK:${server.localPort}$PATH$token"

    /** Drops the running flow and what it read; the URL stays answerable. */
    suspend fun hibernate() = stream.hibernate()

    private fun acceptLoop() {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (closed: IOException) {
                return
            }
            activeConnections++
            lastRequestAtMs = now()
            scope.launch(Dispatchers.IO) { serve(socket) }
        }
    }

    private suspend fun serve(socket: Socket) {
        try {
            socket.use {
                it.soTimeout = HEAD_TIMEOUT_MS
                val request = readHead(it.getInputStream()) ?: return
                val answer = answer(request)
                writeHead(it.getOutputStream(), answer)
                if (request.method == HEAD) return
                if (answer.body) writeBody(it.getOutputStream(), answer)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Throwable) {
            // A refused seek or a client that went away is not a provider failure: the connection
            // ends, and Media3 reports what it could not read.
            Log.d(
                TAG,
                "sabr proxy ${server.localPort}: ${failed::class.simpleName}: ${failed.message}"
            )
        } finally {
            activeConnections--
            lastRequestAtMs = now()
        }
    }

    /** One request line and its headers, or null when the client did not send a whole one. */
    private fun readHead(input: InputStream): Request? {
        val head = StringBuilder()
        var tail = 0
        while (head.length < MAX_HEAD_BYTES) {
            val byte = input.read()
            if (byte < 0) return null
            head.append(byte.toChar())
            tail = (tail shl 8) or byte
            if (tail == CRLF_CRLF) break
        }
        val lines = head.toString().split("\r\n").filter(String::isNotEmpty)
        val requestLine = lines.firstOrNull()?.split(' ') ?: return null
        if (requestLine.size < 2) return null
        val headers = lines.drop(1).mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <=
                0
            ) {
                null
            } else {
                line.substring(0, colon).trim().lowercase() to
                    line.substring(colon + 1).trim()
            }
        }.toMap()
        return Request(requestLine[0].uppercase(), requestLine[1], headers)
    }

    private suspend fun answer(request: Request): Answer {
        val path = request.target.substringBefore('?')
        if (path != "$PATH$token") return Answer(NOT_FOUND, emptyMap())
        if (request.method != GET && request.method != HEAD) {
            return Answer(METHOD_NOT_ALLOWED, mapOf("Allow" to "GET, HEAD"))
        }
        val range = parseRange(request.headers["range"])
        if (range == null) {
            // No range, or one this proxy does not split into parts: the whole answer, which is
            // what a player asks for when it starts from the beginning.
            return whole()
        }
        val total = contentLength ?: return whole()
        if (range.start >= total) {
            return Answer(RANGE_NOT_SATISFIABLE, mapOf("Content-Range" to "bytes */$total"))
        }
        val end = minOf(range.end ?: (total - 1), total - 1)
        return Answer(
            status = PARTIAL_CONTENT,
            headers = baseHeaders() + mapOf(
                "Content-Range" to "bytes ${range.start}-$end/$total",
                "Content-Length" to (end - range.start + 1).toString()
            ),
            body = true,
            start = range.start,
            length = end - range.start + 1
        )
    }

    private fun whole(): Answer {
        val total = contentLength
        return Answer(
            status = OK,
            headers = baseHeaders() + buildMap {
                if (total != null) put("Content-Length", total.toString())
            },
            body = true,
            start = 0,
            length = total
        )
    }

    private fun baseHeaders(): Map<String, String> = buildMap {
        put("Content-Type", contentType)
        put("Accept-Ranges", if (contentLength != null) "bytes" else "none")
    }

    private fun writeHead(output: OutputStream, answer: Answer) {
        val head = buildString {
            append("HTTP/1.1 ").append(answer.status).append("\r\n")
            answer.headers.forEach { (name, value) ->
                append(name).append(": ").append(value).append("\r\n")
            }
            // A refusal is an answer with no body, not an answer whose body is missing.
            if (!answer.body) append("Content-Length: 0\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(head.toByteArray())
        output.flush()
    }

    private suspend fun writeBody(output: OutputStream, answer: Answer) {
        val buffer = ByteArray(BODY_CHUNK)
        var cursor = answer.start
        var remaining = answer.length
        while (remaining == null || remaining > 0) {
            val wanted = if (remaining ==
                null
            ) {
                BODY_CHUNK
            } else {
                minOf(BODY_CHUNK.toLong(), remaining).toInt()
            }
            val read = try {
                stream.read(cursor, buffer, wanted)
            } catch (refused: Throwable) {
                if (refused is CancellationException) throw refused
                Log.w(
                    TAG,
                    "sabr proxy ${server.localPort}: upstream failed at $cursor: ${refused.message}"
                )
                return
            }
            // A body shorter than its Content-Length is worse than no body: the connection ends
            // here and the player reports the read it could not finish.
            if (read < 0) return
            output.write(buffer, 0, read)
            cursor += read
            remaining = remaining?.minus(read)
        }
        output.flush()
    }

    override fun close() {
        accept.cancel()
        ignoreFailure { server.close() }
    }

    private class Request(val method: String, val target: String, val headers: Map<String, String>)

    private class Answer(
        val status: String,
        val headers: Map<String, String>,
        val body: Boolean = false,
        val start: Long = 0,
        /** Bytes to send from [start]; null when the stream's own end is the only end. */
        val length: Long? = null
    )

    internal companion object {
        private const val TAG = "SidetrackYouTube"

        /** Loopback by address, never by name: the URL Media3 gets must be the socket's own. */
        private const val LOOPBACK = "127.0.0.1"

        /** One address per play, so a stale queue entry cannot be answered by the previous track. */
        const val PATH = "/sabr/"

        private const val GET = "GET"
        private const val HEAD = "HEAD"
        private const val OK = "200 OK"
        private const val PARTIAL_CONTENT = "206 Partial Content"
        private const val NOT_FOUND = "404 Not Found"
        private const val METHOD_NOT_ALLOWED = "405 Method Not Allowed"
        private const val RANGE_NOT_SATISFIABLE = "416 Range Not Satisfiable"

        private const val BACKLOG = 4
        private const val HEAD_TIMEOUT_MS = 10_000
        private const val MAX_HEAD_BYTES = 8 * 1024
        private const val CRLF_CRLF = 0x0D0A0D0A
        private const val BODY_CHUNK = 64 * 1024

        private fun newToken(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        internal fun now(): Long = System.nanoTime() / 1_000_000
    }
}

/**
 * A single byte range out of a `Range` header.
 *
 * Only one is parsed. A player asks for `bytes=N-` or `bytes=N-M`; several ranges in one request are
 * answered with the whole body instead, which is a legal answer to a header a proxy may ignore.
 */
internal data class SabrByteRange(val start: Long, val end: Long?)

internal fun parseRange(header: String?): SabrByteRange? {
    val value = header?.removePrefix("bytes=")?.trim() ?: return null
    if (value.contains(',')) return null
    val dash = value.indexOf('-')
    if (dash <= 0) return null
    val start = value.substring(0, dash).toLongOrNull() ?: return null
    val end = value.substring(dash + 1).toLongOrNull()
    if (end != null && end < start) return null
    return SabrByteRange(start, end)
}

/**
 * The SABR plays this session has opened, each held open only as long as it is plausibly in use.
 *
 * There is no stop callback on the playback contract to hang a teardown on, so what bounds a play
 * is demand and time: the bytes move only while a player reads them, and a play nobody has asked
 * about for [IDLE_HIBERNATE_MS] drops its flow and its window while keeping its URL answerable. A
 * resumed track then pays for a re-read from the start rather than for a dead link — the same
 * trade [SabrByteStream] makes on a backward seek.
 */
@OptIn(ExperimentalSabrApi::class)
internal class SabrPlayback(
    private val http: HttpClient,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : AutoCloseable {
    /** Insertion-ordered, so the eldest play is the first key: the one a new play evicts. */
    private val plays = LinkedHashMap<String, SabrProxy>()
    private val reaper: Job = scope.launch {
        while (true) {
            delay(REAP_INTERVAL_MS)
            runCatching { reap() }.onFailure { Log.w(TAG, "sabr reaper: ${it.message}") }
        }
    }

    /**
     * The loopback URL for one extraction's SABR session, or null when the proxy cannot be opened.
     *
     * A null is a playback the app must refuse honestly: a track that resolved to SABR and could
     * not be served has no URL to hand Media3, whatever the reason.
     */
    suspend fun urlFor(bootstrap: SabrBootstrap?): String? {
        if (bootstrap == null) return null
        val stream = SabrByteStream(scope) { open(bootstrap) }
        val proxy = try {
            SabrProxy(scope, stream, contentType(bootstrap.mimeType), bootstrap.contentLengthBytes)
        } catch (failed: IOException) {
            Log.w(
                TAG,
                "sabr proxy for ${bootstrap.videoId} could not open a loopback socket: ${failed.message}"
            )
            return null
        }
        synchronized(plays) {
            plays.put(bootstrap.videoId, proxy)?.close()
            // A queue only ever has a play and the one behind it in flight; four is slack for a
            // race with a preload, and everything older is a URL nobody will ask for again.
            while (plays.size > MAX_PLAYS) {
                plays.remove(plays.keys.first())?.close()
            }
        }
        Log.i(TAG, "sabr proxy for ${bootstrap.videoId} on ${proxy.url.substringBeforeLast('/')}")
        return proxy.url
    }

    private fun open(bootstrap: SabrBootstrap) = SabrAudioStream(http, bootstrap).bytes()

    private suspend fun reap() {
        val now = SabrProxy.now()
        val idle = synchronized(plays) {
            plays.values.filter {
                it.activeConnections == 0 &&
                    now - it.lastRequestAtMs > IDLE_HIBERNATE_MS
            }
        }
        idle.forEach { proxy ->
            runCatching { proxy.hibernate() }
                .onSuccess {
                    Log.d(TAG, "sabr proxy ${proxy.url.substringBeforeLast('/')} hibernated")
                }
        }
    }

    override fun close() {
        reaper.cancel()
        val held = synchronized(plays) { plays.values.toList().also { plays.clear() } }
        held.forEach { ignoreFailure { it.close() } }
        scope.cancel()
    }

    internal companion object {
        private const val TAG = "SidetrackYouTube"

        /** An audio/webm the container sniffer would find anyway; a correct name costs one line. */
        private fun contentType(mimeType: String): String =
            mimeType.substringBefore(';').trim().ifBlank { "application/octet-stream" }

        /** Two plays is the queue's real shape, one now and one behind it. */
        const val MAX_PLAYS: Int = 4

        /** Longer than any pause a track gets resumed from without re-resolving. */
        const val IDLE_HIBERNATE_MS: Long = 3 * 60 * 1000

        const val REAP_INTERVAL_MS: Long = 30 * 1000
    }
}
