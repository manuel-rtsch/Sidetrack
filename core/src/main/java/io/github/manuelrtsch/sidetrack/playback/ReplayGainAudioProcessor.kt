package io.github.manuelrtsch.sidetrack.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * A gain stage for ReplayGain, placed in front of the default processor chain.
 *
 * The gain is one linear multiplier and can change between items without rebuilding the player, so
 * a gapless hand-off is normalised as it crosses the seam. Samples outside the representable range
 * are clipped rather than wrapped: a positive ReplayGain value is exactly the case where the
 * original file has no headroom left.
 *
 * The processor stays in the chain even when the preference is off, holding 1.0. A chain that is
 * rebuilt per preference would tear down the AudioTrack and create the gap this work removes; a
 * multiply by one costs a copy and nothing audible.
 */
@UnstableApi
class ReplayGainAudioProcessor : BaseAudioProcessor() {

    /** Linear gain applied to every sample. Written from the playback thread, read from the sink. */
    @Volatile
    var gain: Float = UNITY

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        // The default renderers decode to 16-bit PCM, and float output is opted into by Media3.
        // Anything else is left untouched rather than failing the renderer.
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val input = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val output = replaceOutputBuffer(input.remaining())
        val multiplier = gain

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                while (input.remaining() >= Short.SIZE_BYTES) {
                    val sample = input.short.toInt()
                    output.putShort(scale16(sample, multiplier))
                }
            }

            C.ENCODING_PCM_FLOAT -> {
                while (input.remaining() >= Float.SIZE_BYTES) {
                    val sample = input.float
                    output.putFloat((sample * multiplier).coerceIn(-1f, 1f))
                }
            }
        }

        output.flip()
        inputBuffer.position(inputBuffer.limit())
    }

    private fun scale16(sample: Int, multiplier: Float): Short =
        (sample * multiplier).roundToInt().coerceIn(
            Short.MIN_VALUE.toInt(),
            Short.MAX_VALUE.toInt()
        ).toShort()

    companion object {
        const val UNITY = 1f
    }
}
