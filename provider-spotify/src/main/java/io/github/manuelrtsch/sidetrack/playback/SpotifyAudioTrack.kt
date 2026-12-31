package io.github.manuelrtsch.sidetrack.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.bridge.SpotifyNative
import org.json.JSONObject

/** Spotify's default PCM format, used when the bridge has not reported one yet. */
internal const val DEFAULT_SAMPLE_RATE = 44_100
internal const val DEFAULT_CHANNELS = 2

/** S16LE: two bytes per sample per channel. */
internal const val BYTES_PER_SAMPLE = 2

/** The PCM format the native player negotiated. */
internal data class Format(
    val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    val channels: Int = DEFAULT_CHANNELS
)

/**
 * Builds the streaming [AudioTrack] the sink writes into, and the buffer figures derived from it.
 *
 * The platform minimum is a latency figure, not a jitter budget: it holds a few tens of
 * milliseconds, so any pause in decoding (a track's first fetch, a route change, a GC on the UI
 * process) drains it and AudioFlinger marks the track as underrun. The cushion here is measured in
 * seconds instead, because the interruptions that matter on this device are seconds long: an
 * access point that stops answering mid-track leaves librespot waiting on a fetch that does
 * recover, and the only thing that decides whether the listener hears that is how much PCM was
 * already queued ahead of the speaker.
 *
 * The cushion is paid for once, at the start of a track, and not at every track: [prefillBytes]
 * is a fixed short target, so playback begins as quickly as it did with a shallow track and the
 * track keeps filling behind the speaker from there. Seeking flushes it, so nothing waits behind
 * it.
 */
internal class AudioTrackBuilder(
    private val native: SpotifyNative,
    private val onFailure: (Throwable) -> Unit
) {
    /** Bytes the current track can hold; 0 until a track is built. */
    var bufferBytes: Int = 0
        private set

    /** Bytes per second of the current format; 0 until a track is built. */
    var bytesPerSecond: Int = 0
        private set

    /** Bytes per PCM frame of the current format. */
    var bytesPerFrame: Int = BYTES_PER_SAMPLE * DEFAULT_CHANNELS
        private set

    fun reset() {
        bufferBytes = 0
        bytesPerSecond = 0
        bytesPerFrame = BYTES_PER_SAMPLE * DEFAULT_CHANNELS
    }

    /** How much audio the current track can hold in milliseconds; 0 before it is built. */
    fun bufferMs(): Long = if (bytesPerSecond > 0) bufferBytes * 1_000L / bytesPerSecond else 0L

    /**
     * How much PCM a track needs before it plays: a short fixed time, not half the cushion.
     *
     * Tying this to [bufferBytes] made every start wait for half of a deep buffer, which is the
     * one place the cushion would be noticeable. A quarter second is enough to cover the write
     * loop's own latency; the rest of the cushion fills while the track is already sounding.
     */
    fun prefillBytes(): Int = (bytesPerSecond * PREFILL_MS / 1_000L).toInt()
        .coerceAtLeast(MIN_PREFILL_BYTES)
        .coerceAtMost(bufferBytes.takeIf { it > 0 } ?: Int.MAX_VALUE)

    /**
     * The least a track may be started with when the prefill deadline expires first. Enough to
     * keep AudioFlinger fed for a moment, so the timeout relaxes the target instead of making the
     * track underrun the instant it plays. Never above the prefill target itself.
     */
    fun minStartBytes(prefill: Int): Int = (bytesPerSecond * MIN_START_MS / 1_000L).toInt()
        .coerceAtLeast(MIN_PREFILL_BYTES)
        .coerceAtMost(prefill)

    fun readFormat(): Format {
        val raw = native.audioFormat() ?: return Format()
        return runCatching {
            val json = JSONObject(raw)
            Format(
                sampleRate = json.optInt("sampleRate", DEFAULT_SAMPLE_RATE),
                channels = json.optInt("channels", DEFAULT_CHANNELS)
            )
        }.getOrDefault(Format())
    }

    fun build(format: Format): AudioTrack? {
        val channelMask = if (format.channels == 1) {
            AudioFormat.CHANNEL_OUT_MONO
        } else {
            AudioFormat.CHANNEL_OUT_STEREO
        }
        val minBuffer = AudioTrack.getMinBufferSize(
            format.sampleRate,
            channelMask,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            onFailure(IllegalStateException("AudioTrack rejected the PCM format"))
            return null
        }
        val frameBytes = BYTES_PER_SAMPLE * format.channels
        val targetBuffer = format.sampleRate * frameBytes * TARGET_BUFFER_MS / 1_000
        val buffer = maxOf(minBuffer * 2, targetBuffer)
        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(format.sampleRate)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(buffer)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.onFailure(onFailure).getOrNull()?.also {
            bufferBytes = buffer
            bytesPerSecond = format.sampleRate * frameBytes
            bytesPerFrame = frameBytes
            SidetrackDebug.log(
                "audio.track bufferMs=${buffer * 1_000L / bytesPerSecond} minBuffer=$minBuffer"
            )
        }
    }

    internal companion object {
        /**
         * How much PCM the AudioTrack holds. Much bigger than the platform minimum on purpose: it
         * is the cushion that turns a stall in decoding into a late buffer instead of an audible
         * gap, and it is what keeps a fetch that stalls for a second or two inaudible.
         *
         * 1.5 s survives the interruptions seen in the field (a Bluetooth route that re-negotiates,
         * an access point that has to be asked twice) without keeping enough audio queued behind
         * the speaker to feel like a lag on pause or seek: both flush the track.
         */
        const val TARGET_BUFFER_MS = 1_500

        /** How much PCM a track starts with. Independent of the cushion, so a deep track is fast. */
        const val PREFILL_MS = 250L

        /** The floor a track may start with once the prefill deadline expired. */
        const val MIN_START_MS = 100L

        /** Floor for the prefill target, so a small track still starts with something queued. */
        const val MIN_PREFILL_BYTES = 8 * 1024
    }
}
