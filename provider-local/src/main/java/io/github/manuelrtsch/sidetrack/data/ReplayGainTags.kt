package io.github.manuelrtsch.sidetrack.data

import io.github.manuelrtsch.sidetrack.playback.ReplayGain
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Reads ReplayGain tags from the formats MediaStore hands us.
 *
 * There is no platform API for this and no dependency worth adding for six keys, so the reader
 * handles the three containers a phone library actually contains: ID3v2 tags on MP3 and friends,
 * Vorbis comments in FLAC, and the same comments inside an Ogg page (Vorbis or Opus). Only the
 * metadata region is read — the audio is never touched.
 *
 * The parser is deliberately tolerant: a malformed tag or an unknown encoding means "no gain",
 * not an exception, because a track without usable tags must still play at unity.
 */
object ReplayGainTags {
    /** ReplayGain a file can carry; peak values are kept for a caller that avoids clipping. */
    private const val TRACK_GAIN = "REPLAYGAIN_TRACK_GAIN"
    private const val TRACK_PEAK = "REPLAYGAIN_TRACK_PEAK"
    private const val ALBUM_GAIN = "REPLAYGAIN_ALBUM_GAIN"
    private const val ALBUM_PEAK = "REPLAYGAIN_ALBUM_PEAK"

    /**
     * The maximum metadata region read from one file. An ID3 tag is at most a few hundred KB in
     * practice; Ogg comments sit in the first pages. A file that puts metadata beyond this is left
     * at unity rather than read to the end.
     */
    const val MAX_TAG_BYTES = 4 * 1024 * 1024

    /** The ID3v2 header's fixed size. */
    private const val ID3_HEADER_BYTES = 10

    /** Enough of a FLAC or Ogg stream to hold the metadata blocks a phone library carries. */
    private const val DEFAULT_READ_BYTES = 1024 * 1024

    /**
     * Reads and parses [input]; the stream is not closed.
     *
     * An ID3 tag declares its own length, so only that region is read even when the file carries
     * large artwork. FLAC and Ogg declare nothing up front, so the first [DEFAULT_READ_BYTES] are
     * enough for the comment block in any ordinary file.
     */
    fun parse(input: InputStream): ReplayGain? {
        val buffered = if (input is java.io.BufferedInputStream) {
            input
        } else {
            input.buffered(
                DEFAULT_BUFFER_SIZE
            )
        }
        buffered.mark(ID3_HEADER_BYTES)
        val head = ByteArray(ID3_HEADER_BYTES)
        val headRead = readFully(buffered, head)
        buffered.reset()
        val wanted = if (headRead >= ID3_HEADER_BYTES && startsWith(head, "ID3")) {
            (10 + synchsafe(head, 6)).coerceIn(10, MAX_TAG_BYTES)
        } else {
            DEFAULT_READ_BYTES
        }
        return parse(readLimited(buffered, wanted))
    }

    private fun readFully(input: InputStream, target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val read = input.read(target, total, target.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    /** Parses a whole metadata region already in memory. */
    fun parse(bytes: ByteArray): ReplayGain? {
        if (bytes.isEmpty()) return null
        val tags = when {
            startsWith(bytes, "ID3") -> parseId3(bytes)
            startsWith(bytes, "fLaC") -> parseFlac(bytes)
            startsWith(bytes, "OggS") -> parseOgg(bytes)
            else -> emptyMap()
        }
        if (tags.isEmpty()) return null
        return ReplayGain(
            trackGainDb = tags[TRACK_GAIN]?.toGainDb(),
            trackPeak = tags[TRACK_PEAK]?.toFloatOrNull(),
            albumGainDb = tags[ALBUM_GAIN]?.toGainDb(),
            albumPeak = tags[ALBUM_PEAK]?.toFloatOrNull()
        ).takeIf { it.hasGain }
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (output.size() < limit) {
            val read = input.read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun String.toGainDb(): Float? {
        val token = trim().split(WHITESPACE).firstOrNull().orEmpty()
        return token
            .replace(',', '.')
            .removeSuffix("dB")
            .removeSuffix("db")
            .toFloatOrNull()
    }

    private val WHITESPACE = Regex("\\s+")

    // ---------------------------------------------------------------- ID3v2

    private fun parseId3(bytes: ByteArray): Map<String, String> {
        if (bytes.size < 10) return emptyMap()
        val major = bytes[3].toInt()
        val flags = bytes[5].toInt() and 0xFF
        val declared = synchsafe(bytes, 6)
        var end = minOf(bytes.size, 10 + declared)
        if (end <= 10) return emptyMap()

        var body = bytes.copyOfRange(10, end)
        // The whole-tag unsynchronisation scheme escapes 0xFF as 0xFF 0x00. Frames are parsed from
        // the decoded bytes, so the offsets in the frame headers stay correct.
        if (flags and 0x80 != 0) body = deUnsynchronise(body)

        var offset = 0
        if (flags and 0x40 != 0) {
            // An extended header sits first. v2.3's size excludes its own four bytes, v2.4's
            // synchsafe size includes them.
            if (body.size < 4) return emptyMap()
            offset = if (major >= 4) synchsafe(body, 0) else be32(body, 0) + 4
            if (offset < 0 || offset >= body.size) return emptyMap()
        }

        val tags = mutableMapOf<String, String>()
        while (offset < body.size) {
            val frame = if (major == 2) {
                if (offset + 6 > body.size) break
                FrameHeader(
                    id = String(body, offset, 3, StandardCharsets.ISO_8859_1),
                    size = be24(body, offset + 3),
                    headerSize = 6
                )
            } else {
                if (offset + 10 > body.size) break
                val id = String(body, offset, 4, StandardCharsets.ISO_8859_1)
                val size = if (major >= 4) synchsafe(body, offset + 4) else be32(body, offset + 4)
                FrameHeader(id, size, 10)
            }
            if (frame.id.isEmpty() || !frame.id.all { it.isLetterOrDigit() }) break
            if (frame.size <= 0 || offset + frame.headerSize + frame.size > body.size) break

            val dataStart = offset + frame.headerSize
            if (frame.id == "TXXX" || frame.id == "TXX") {
                readUserTextFrame(body, dataStart, frame.size)?.let { (key, value) ->
                    if (key.startsWith("REPLAYGAIN_")) tags[key] = value
                }
            }
            offset = dataStart + frame.size
        }
        return tags
    }

    private data class FrameHeader(val id: String, val size: Int, val headerSize: Int)

    /** A TXXX frame: encoding byte, a null-terminated description, then the value. */
    private fun readUserTextFrame(bytes: ByteArray, start: Int, size: Int): Pair<String, String>? {
        if (size <= 1) return null
        val end = minOf(bytes.size, start + size)
        val encoding = bytes[start].toInt() and 0xFF
        val charset = charsetFor(encoding) ?: return null
        val (descriptionBytes, valueOffset) = readTerminated(bytes, start + 1, end, encoding)
            ?: return null
        val valueBytes = bytes.copyOfRange(valueOffset, end)
        val description = String(descriptionBytes, charset).trim().uppercase()
        val value = String(valueBytes, charset).trim().trimEnd('\u0000')
        if (description.isEmpty() || value.isEmpty()) return null
        return description to value
    }

    private fun charsetFor(encoding: Int): Charset? = when (encoding) {
        0 -> StandardCharsets.ISO_8859_1
        1, 2 -> Charsets.UTF_16
        3 -> StandardCharsets.UTF_8
        else -> null
    }

    /**
     * Reads a null-terminated string and returns its bytes plus the offset just after the
     * terminator. UTF-16 uses two zero bytes, every other supported encoding one.
     */
    private fun readTerminated(
        bytes: ByteArray,
        start: Int,
        end: Int,
        encoding: Int
    ): Pair<ByteArray, Int>? {
        if (start >= end) return null
        if (encoding == 1 || encoding == 2) {
            var i = start
            while (i + 1 < end) {
                if (bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte()) {
                    return bytes.copyOfRange(start, i) to (i + 2)
                }
                i += 2
            }
            return bytes.copyOfRange(start, end) to end
        }
        var i = start
        while (i < end) {
            if (bytes[i] == 0.toByte()) return bytes.copyOfRange(start, i) to (i + 1)
            i++
        }
        return bytes.copyOfRange(start, end) to end
    }

    private fun deUnsynchronise(body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(body.size)
        var i = 0
        while (i < body.size) {
            val value = body[i]
            out.write(value.toInt())
            if (value == 0xFF.toByte() && i + 1 < body.size && body[i + 1] == 0.toByte()) i++
            i++
        }
        return out.toByteArray()
    }

    // ----------------------------------------------------------------- FLAC

    private fun parseFlac(bytes: ByteArray): Map<String, String> {
        var offset = 4
        while (offset + 4 <= bytes.size) {
            val header = bytes[offset].toInt() and 0xFF
            val last = header and 0x80 != 0
            val type = header and 0x7F
            val length = be24(bytes, offset + 1)
            val dataStart = offset + 4
            if (length < 0 || dataStart + length > bytes.size) return emptyMap()
            if (type == VORBIS_COMMENT) {
                return parseVorbisComment(bytes, dataStart, length)
            }
            if (last) return emptyMap()
            offset = dataStart + length
        }
        return emptyMap()
    }

    // ------------------------------------------------------------------ Ogg

    private fun parseOgg(bytes: ByteArray): Map<String, String> {
        var offset = 0
        var serial = -1
        val packet = ByteArrayOutputStream()
        while (offset + 27 <= bytes.size) {
            if (!startsWith(bytes, offset, "OggS")) break
            val headerType = bytes[offset + 5].toInt() and 0xFF
            val pageSerial = le32(bytes, offset + 14)
            val segments = bytes[offset + 26].toInt() and 0xFF
            val tableStart = offset + 27
            if (tableStart + segments > bytes.size) break
            var dataOffset = tableStart + segments
            if (serial == -1) serial = pageSerial

            if (pageSerial == serial) {
                // A page that does not continue the previous one starts a fresh packet.
                if (headerType and 0x01 == 0) packet.reset()
                var cursor = dataOffset
                for (i in 0 until segments) {
                    val length = bytes[tableStart + i].toInt() and 0xFF
                    if (cursor + length > bytes.size) return emptyMap()
                    packet.write(bytes, cursor, length)
                    cursor += length
                    if (length < 255) {
                        val tags = inspectOggPacket(packet.toByteArray())
                        if (tags != null) return tags
                        packet.reset()
                    }
                }
                dataOffset = cursor
            } else {
                // A chained stream keeps its own packets; skip it rather than mixing headers.
                dataOffset = tableStart + segments
                for (i in 0 until segments) dataOffset += bytes[tableStart + i].toInt() and 0xFF
            }
            offset = dataOffset
        }
        return emptyMap()
    }

    /** Returns the comments when [packet] is a Vorbis or Opus comment header. */
    private fun inspectOggPacket(packet: ByteArray): Map<String, String>? {
        if (packet.size > 7 && packet[0] == 0x03.toByte() && startsWith(packet, 1, "vorbis")) {
            return parseVorbisComment(packet, 7, packet.size - 7)
        }
        if (packet.size > 8 && startsWith(packet, 0, "OpusTags")) {
            return parseVorbisComment(packet, 8, packet.size - 8)
        }
        return null
    }

    // ------------------------------------------------------- Vorbis comments

    /**
     * Parses a Vorbis comment block, the same layout inside FLAC and after the codec's own magic in
     * an Ogg comment packet: vendor length, vendor, count, then counted `KEY=value` strings.
     */
    private fun parseVorbisComment(bytes: ByteArray, start: Int, length: Int): Map<String, String> {
        val end = minOf(bytes.size, start + length)
        var offset = start
        if (offset + 4 > end) return emptyMap()
        val vendorLength = le32(bytes, offset)
        if (vendorLength < 0 || offset + 4 + vendorLength > end) return emptyMap()
        offset += 4 + vendorLength
        if (offset + 4 > end) return emptyMap()
        val count = le32(bytes, offset)
        offset += 4
        if (count < 0) return emptyMap()

        val tags = mutableMapOf<String, String>()
        var index = 0
        while (index < count && offset + 4 <= end) {
            val length = le32(bytes, offset)
            offset += 4
            if (length < 0 || offset + length > end) break
            val entry = String(bytes, offset, length, StandardCharsets.UTF_8)
            offset += length
            val separator = entry.indexOf('=')
            if (separator > 0) {
                val key = entry.substring(0, separator).trim().uppercase()
                if (key.startsWith("REPLAYGAIN_")) {
                    tags[key] = entry.substring(separator + 1).trim()
                }
            }
            index++
        }
        return tags
    }

    // ---------------------------------------------------------------- bytes

    private fun startsWith(bytes: ByteArray, prefix: String): Boolean = startsWith(bytes, 0, prefix)

    private fun startsWith(bytes: ByteArray, offset: Int, prefix: String): Boolean {
        if (offset + prefix.length > bytes.size) return false
        for (i in prefix.indices) {
            if (bytes[offset + i] != prefix[i].code.toByte()) return false
        }
        return true
    }

    private fun be32(bytes: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(bytes, offset, 4).order(java.nio.ByteOrder.BIG_ENDIAN).int

    private fun be24(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            (bytes[offset + 2].toInt() and 0xFF)

    private fun le32(bytes: ByteArray, offset: Int): Int = (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    /** ID3's four-byte synchsafe integer: seven significant bits per byte. */
    private fun synchsafe(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)

    private const val VORBIS_COMMENT = 4
}
