package io.github.manuelrtsch.sidetrack.playback

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Which player errors are about the connection and which are about the item.
 *
 * The answer decides whether the queue steps over a track or keeps its place, so both directions
 * matter: calling a real refusal "transient" leaves playback stuck on an item that never plays,
 * and calling a dropped connection a refusal is what reported "this track isn't available" for a
 * network that had gone away.
 */
@RunWith(RobolectricTestRunner::class)
class PlayerErrorsTest {

    @Test
    fun `a dropped connection is transient`() {
        assertTrue(
            playbackError(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            ).isTransientPlaybackFailure()
        )
        assertTrue(
            playbackError(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            ).isTransientPlaybackFailure()
        )
        assertTrue(playbackError(PlaybackException.ERROR_CODE_TIMEOUT).isTransientPlaybackFailure())
    }

    @Test
    fun `a server asking to be tried again is transient`() {
        assertTrue(httpStatus(503).isTransientPlaybackFailure())
        assertTrue(httpStatus(429).isTransientPlaybackFailure())
    }

    @Test
    fun `a refused request is not`() {
        // An expired signed URL and a removed track arrive as the same status family, and both
        // mean the item is not going to play on a retry.
        assertFalse(httpStatus(403).isTransientPlaybackFailure())
        assertFalse(httpStatus(404).isTransientPlaybackFailure())
        assertFalse(
            playbackError(
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
            ).isTransientPlaybackFailure()
        )
    }

    @Test
    fun `a source the device will not decode is not`() {
        assertFalse(
            playbackError(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED)
                .isTransientPlaybackFailure()
        )
        assertFalse(
            playbackError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)
                .isTransientPlaybackFailure()
        )
    }

    @Test
    fun `an error the classifier does not know stays a refusal`() {
        // Guessing "transient" would leave the queue stuck on an item that will never play.
        assertFalse(
            playbackError(PlaybackException.ERROR_CODE_UNSPECIFIED).isTransientPlaybackFailure()
        )
        assertFalse(IllegalStateException("decoder").isTransientPlaybackFailure())
    }

    private fun playbackError(code: Int) = PlaybackException("failed", null, code)

    private fun httpStatus(code: Int) = PlaybackException(
        "HTTP $code",
        HttpDataSource.InvalidResponseCodeException(
            code,
            "response",
            null,
            emptyMap(),
            DataSpec(Uri.EMPTY),
            byteArrayOf()
        ),
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
    )
}
