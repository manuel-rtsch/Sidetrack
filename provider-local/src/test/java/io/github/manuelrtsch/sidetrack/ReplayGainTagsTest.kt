package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.ReplayGainTags
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayGainTagsTest {

    @Test
    fun `id3v2 TXXX frames give the track gain and peak`() {
        val bytes = id3(
            "REPLAYGAIN_TRACK_GAIN" to "-7.23 dB",
            "REPLAYGAIN_TRACK_PEAK" to "0.987"
        )

        val tags = ReplayGainTags.parse(bytes)

        assertEquals(-7.23f, tags!!.trackGainDb!!, 0.0001f)
        assertEquals(0.987f, tags.trackPeak!!, 0.0001f)
        assertNull(tags.albumGainDb)
    }

    @Test
    fun `id3v2 tags with a lowercase key are still read`() {
        val tags = ReplayGainTags.parse(id3("replaygain_track_gain" to "-2.00 dB"))

        assertEquals(-2f, tags!!.trackGainDb!!, 0.0001f)
    }

    @Test
    fun `a gain written without the space before dB is still read`() {
        val tags = ReplayGainTags.parse(flac("REPLAYGAIN_TRACK_GAIN=-5.00dB"))

        assertEquals(-5f, tags!!.trackGainDb!!, 0.0001f)
    }

    @Test
    fun `an id3 tag without replaygain frames reads as no gain`() {
        assertNull(ReplayGainTags.parse(id3("TITLE" to "Africa")))
    }

    @Test
    fun `a truncated id3 tag does not throw`() {
        val full = id3("REPLAYGAIN_TRACK_GAIN" to "-7.23 dB")
        val truncated = full.copyOfRange(0, full.size - 3)

        assertNull(ReplayGainTags.parse(truncated))
    }

    @Test
    fun `FLAC vorbis comments give both gain pairs`() {
        val tags = ReplayGainTags.parse(
            flac(
                "REPLAYGAIN_TRACK_GAIN=-7.23 dB",
                "REPLAYGAIN_TRACK_PEAK=0.987",
                "REPLAYGAIN_ALBUM_GAIN=-6.10 dB",
                "REPLAYGAIN_ALBUM_PEAK=0.991"
            )
        )

        assertEquals(-7.23f, tags!!.trackGainDb!!, 0.0001f)
        assertEquals(-6.10f, tags.albumGainDb!!, 0.0001f)
        assertEquals(0.991f, tags.albumPeak!!, 0.0001f)
    }

    @Test
    fun `a FLAC file with other comments falls back to no gain`() {
        assertNull(ReplayGainTags.parse(flac("ARTIST=Someone", "TITLE=Something")))
    }

    @Test
    fun `an Ogg Vorbis comment header is read across its lacing table`() {
        val comment = ByteArrayOutputStream().apply {
            write(0x03)
            write("vorbis".toByteArray(StandardCharsets.US_ASCII))
            write(vorbisComment("REPLAYGAIN_TRACK_GAIN=-4.50 dB"))
        }.toByteArray()

        val tags = ReplayGainTags.parse(ogg(commentPacket = comment, prefix = null))

        assertEquals(-4.50f, tags!!.trackGainDb!!, 0.0001f)
    }

    @Test
    fun `an Ogg Opus comment header is read`() {
        val comment = ByteArrayOutputStream().apply {
            write("OpusTags".toByteArray(StandardCharsets.US_ASCII))
            write(vorbisComment("REPLAYGAIN_ALBUM_GAIN=-3.25 dB"))
        }.toByteArray()

        val tags = ReplayGainTags.parse(ogg(commentPacket = comment, prefix = null))

        assertEquals(-3.25f, tags!!.albumGainDb!!, 0.0001f)
    }

    @Test
    fun `an empty or unknown container reads as no gain`() {
        assertNull(ReplayGainTags.parse(ByteArray(0)))
        assertNull(ReplayGainTags.parse("not a music file".toByteArray()))
    }

    @Test
    fun `the stream overload reads metadata without closing the caller's stream`() {
        val stream = ByteArrayInputStream(id3("REPLAYGAIN_TRACK_GAIN" to "-1.50 dB"))

        val tags = ReplayGainTags.parse(stream)

        assertEquals(-1.50f, tags!!.trackGainDb!!, 0.0001f)
        assertEquals(0, stream.available())
    }

    // ------------------------------------------------------------- fixtures

    private fun id3(vararg frames: Pair<String, String>): ByteArray {
        val body = ByteArrayOutputStream()
        frames.forEach { (key, value) ->
            val description = key.toByteArray(StandardCharsets.ISO_8859_1)
            val text = value.toByteArray(StandardCharsets.ISO_8859_1)
            val payload = ByteArrayOutputStream().apply {
                write(0) // ISO-8859-1
                write(description)
                write(0)
                write(text)
            }.toByteArray()

            body.write("TXXX".toByteArray(StandardCharsets.ISO_8859_1))
            body.write(be32(payload.size))
            body.write(0)
            body.write(0)
            body.write(payload)
        }
        val bodyBytes = body.toByteArray()
        return ByteArrayOutputStream().apply {
            write("ID3".toByteArray(StandardCharsets.US_ASCII))
            write(3) // v2.3
            write(0)
            write(0) // flags
            write(synchsafe(bodyBytes.size))
            write(bodyBytes)
        }.toByteArray()
    }

    private fun flac(vararg comments: String): ByteArray {
        val comment = vorbisComment(*comments)
        return ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(StandardCharsets.US_ASCII))
            write(0x84) // last block + VORBIS_COMMENT
            write(be24(comment.size))
            write(comment)
        }.toByteArray()
    }

    private fun vorbisComment(vararg comments: String): ByteArray {
        val vendor = "Sidetrack test".toByteArray(StandardCharsets.UTF_8)
        val out = ByteArrayOutputStream()
        out.write(le32(vendor.size))
        out.write(vendor)
        out.write(le32(comments.size))
        comments.forEach { entry ->
            val bytes = entry.toByteArray(StandardCharsets.UTF_8)
            out.write(le32(bytes.size))
            out.write(bytes)
        }
        return out.toByteArray()
    }

    private fun ogg(commentPacket: ByteArray, prefix: String?): ByteArray {
        val packets = buildList {
            prefix?.let { add(it.toByteArray(StandardCharsets.US_ASCII)) }
            add(commentPacket)
        }
        val body = ByteArrayOutputStream()
        packets.forEach { body.write(it) }
        val bodyBytes = body.toByteArray()

        val lacing = mutableListOf<Int>()
        packets.forEach { packet ->
            var remaining = packet.size
            while (remaining >= 255) {
                lacing += 255
                remaining -= 255
            }
            lacing += remaining
        }
        require(lacing.size < 256)

        return ByteArrayOutputStream().apply {
            write("OggS".toByteArray(StandardCharsets.US_ASCII))
            write(0) // version
            write(0x02) // beginning of stream
            write(ByteArray(8)) // granule
            write(le32(1)) // serial
            write(le32(0)) // sequence
            write(le32(0)) // checksum
            write(lacing.size)
            lacing.forEach { write(it) }
            write(bodyBytes)
        }.toByteArray()
    }

    private fun be32(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array()

    private fun be24(value: Int): ByteArray = byteArrayOf(
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte()
    )

    private fun le32(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    private fun synchsafe(value: Int): ByteArray = byteArrayOf(
        ((value ushr 21) and 0x7F).toByte(),
        ((value ushr 14) and 0x7F).toByte(),
        ((value ushr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )
}
