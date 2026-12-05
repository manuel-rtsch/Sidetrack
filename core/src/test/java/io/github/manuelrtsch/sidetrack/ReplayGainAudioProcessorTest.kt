package io.github.manuelrtsch.sidetrack

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import io.github.manuelrtsch.sidetrack.playback.ReplayGainAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayGainAudioProcessorTest {

    @Test
    fun `sixteen bit samples are scaled by the gain`() {
        val processor = configured(C.ENCODING_PCM_16BIT)
        processor.gain = 0.5f

        val output = process(processor, shorts(1000, -2000, 32767))

        assertEquals(listOf(500, -1000, 16384), output.toShortList())
    }

    @Test
    fun `a positive gain clips instead of wrapping`() {
        val processor = configured(C.ENCODING_PCM_16BIT)
        processor.gain = 2f

        val output = process(processor, shorts(30000, -30000))

        assertEquals(listOf(32767, -32768), output.toShortList())
    }

    @Test
    fun `float samples are scaled and clipped to the valid range`() {
        val processor = configured(C.ENCODING_PCM_FLOAT)
        processor.gain = 1.5f

        val output = process(processor, floats(0.5f, -0.5f, 0.9f))

        assertEquals(0.75f, output.getFloat(0), 0.0001f)
        assertEquals(-0.75f, output.getFloat(4), 0.0001f)
        assertEquals(1f, output.getFloat(8), 0.0001f)
    }

    @Test
    fun `unity gain copies the samples unchanged`() {
        val processor = configured(C.ENCODING_PCM_16BIT)
        processor.gain = 1f

        val output = process(processor, shorts(1234, -4321))

        assertEquals(listOf(1234, -4321), output.toShortList())
    }

    @Test
    fun `an empty buffer produces no output`() {
        val processor = configured(C.ENCODING_PCM_16BIT)

        processor.queueInput(ByteBuffer.allocate(0))

        assertEquals(0, processor.output.remaining())
    }

    @Test
    fun `an encoding the processor cannot scale is left out of the chain`() {
        val processor = ReplayGainAudioProcessor()

        val format = processor.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_8BIT))

        assertEquals(AudioProcessor.AudioFormat.NOT_SET, format)
        assertFalse(processor.isActive)
    }

    @Test
    fun `supported formats keep their shape`() {
        val processor = ReplayGainAudioProcessor()

        val format = processor.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))

        assertTrue(processor.isActive)
        assertEquals(44100, format.sampleRate)
        assertEquals(2, format.channelCount)
        assertEquals(C.ENCODING_PCM_16BIT, format.encoding)
    }

    private fun configured(encoding: Int): ReplayGainAudioProcessor {
        val processor = ReplayGainAudioProcessor()
        processor.configure(AudioProcessor.AudioFormat(44100, 2, encoding))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)
        return processor
    }

    private fun process(processor: ReplayGainAudioProcessor, input: ByteBuffer): ByteBuffer {
        processor.queueInput(input)
        return processor.output
    }

    private fun shorts(vararg values: Int): ByteBuffer = ByteBuffer.allocate(values.size * 2)
        .order(ByteOrder.nativeOrder())
        .apply { values.forEach { putShort(it.toShort()) } }
        .apply { flip() }

    private fun floats(vararg values: Float): ByteBuffer = ByteBuffer.allocate(values.size * 4)
        .order(ByteOrder.nativeOrder())
        .apply { values.forEach { putFloat(it) } }
        .apply { flip() }

    private fun ByteBuffer.toShortList(): List<Int> = order(ByteOrder.nativeOrder()).let { buffer ->
        buildList {
            while (buffer.remaining() >= 2) add(buffer.short.toInt())
        }
    }
}
