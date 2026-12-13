package io.github.manuelrtsch.sidetrack.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pins the one decision the extractor's answer needs: what Media3 may be asked to fetch.
 *
 * The case that matters is the one that was wrong in the field. When YouTube chooses SABR, the
 * extractor hands back a `sabr:` pseudo URL rather than an empty one, and passing it through as a
 * direct stream means the player fails on a URL it can never open. A refusal with a reason is the
 * honest answer, and the catalog turns it into `TrackUnavailable`.
 */
class MusicStreamTest {
    @Test
    fun `a direct URL becomes a playable source`() {
        val stream = direct(
            "https://rr1---sn-h0jeln7l.googlevideo.com/videoplayback?expire=1"
        ).toYouTubeStream()

        assertEquals("direct", stream.transport)
        assertEquals(
            "https://rr1---sn-h0jeln7l.googlevideo.com/videoplayback?expire=1",
            stream.source?.uri
        )
        assertEquals("", stream.note)
    }

    @Test
    fun `a direct URL that also offers SABR is still direct`() {
        val stream = direct(
            "https://rr1---sn-h0jeln7l.googlevideo.com/videoplayback"
        ).copy(sabrOffered = true).toYouTubeStream()

        assertEquals("direct (SABR also offered)", stream.transport)
        assertNotNull(stream.source)
    }

    @Test
    fun `an HLS answer says so`() {
        val stream = direct(
            "https://rr1---sn-h0jeln7l.googlevideo.com/api/manifest/hls_playlist/expire/1/index.m3u8"
        ).toYouTubeStream()

        assertEquals("HLS", stream.transport)
        assertNotNull(stream.source)
    }

    @Test
    fun `a bounded range answer says so`() {
        val stream = direct(
            "https://rr1---sn-h0jeln7l.googlevideo.com/videoplayback"
        ).copy(requireBoundedRange = true).toYouTubeStream()

        assertEquals("direct (bounded range)", stream.transport)
    }

    @Test
    fun `a sabr pseudo URL is refused, not handed to the player`() {
        val stream = direct(
            "sabr:https://rr1---sn-h0jeln7l.googlevideo.com/sabr"
        ).copy(sabrOffered = true).toYouTubeStream()

        assertNull("Media3 cannot fetch a sabr: URL", stream.source)
        assertEquals(SABR_REFUSAL, stream.note)
        assertEquals(SABR_REFUSAL, stream.refusal)
    }

    @Test
    fun `a sabr extraction is playable through the loopback url`() {
        val stream = direct("sabr:QAo_Ycocl1E").copy(sabrOffered = true).toYouTubeStream(SABR_URL)

        assertEquals("SABR (loopback)", stream.transport)
        assertEquals(SABR_URL, stream.source?.uri)
        assertEquals("", stream.note)
    }

    @Test
    fun `a direct url is never proxied, even when the extractor also offered SABR`() {
        val stream = direct("https://rr1---sn-h0jeln7l.googlevideo.com/videoplayback")
            .copy(sabrOffered = true)
            .toYouTubeStream(SABR_URL)

        assertEquals("https://rr1---sn-h0jeln7l.googlevideo.com/videoplayback", stream.source?.uri)
        assertEquals("direct (SABR also offered)", stream.transport)
    }

    @Test
    fun `only an extraction without a fetchable url needs the proxy`() {
        assertEquals(true, direct("sabr:QAo_Ycocl1E").needsSabrProxy)
        assertEquals(
            false,
            direct("https://rr1---sn-h0jeln7l.googlevideo.com/videoplayback").needsSabrProxy
        )
        assertEquals(false, direct("").needsSabrProxy)
    }

    @Test
    fun `an unknown scheme is refused too, whatever it calls itself`() {
        val stream = direct("data:audio/webm;base64,AAAA").toYouTubeStream()

        assertNull(stream.source)
        assertEquals(SABR_REFUSAL, stream.note)
    }

    @Test
    fun `an empty URL says nothing and offers nothing`() {
        val stream = direct("").toYouTubeStream()

        assertEquals("none", stream.transport)
        assertNull(stream.source)
        assertEquals("", stream.note)
        assertEquals("YouTube Music returned no playable stream for this track", stream.refusal)
    }

    @Test
    fun `an empty URL that offered SABR says why`() {
        val stream = direct("").copy(sabrOffered = true).toYouTubeStream()

        assertNull(stream.source)
        assertEquals(SABR_REFUSAL, stream.note)
    }

    @Test
    fun `the headers travel with the source`() {
        val stream = direct("https://rr1---sn-h0jeln7l.googlevideo.com/videoplayback")
            .copy(headers = mapOf("User-Agent" to "test"))
            .toYouTubeStream()

        assertEquals(mapOf("User-Agent" to "test"), stream.source?.headers)
    }

    private companion object {
        const val SABR_URL = "http://127.0.0.1:41234/sabr/0123456789abcdef0123456789abcdef"
    }

    private fun direct(url: String) = ExtractedAudio(
        videoId = "QAo_Ycocl1E",
        url = url,
        mimeType = "audio/webm",
        codecs = "opus",
        bitrate = 145_304,
        clientName = "VISIONOS",
        expiresInSeconds = 21_539
    )
}
