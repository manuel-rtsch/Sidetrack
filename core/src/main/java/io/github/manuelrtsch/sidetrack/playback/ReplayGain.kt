package io.github.manuelrtsch.sidetrack.playback

import kotlin.math.pow

/**
 * A track's ReplayGain tags, as the file declares them.
 *
 * Tracks and albums carry two independent pairs: the track pair normalises each song, the album
 * pair keeps the relative level of an album intact. Peak values are the largest sample in the file
 * and are kept because a reader may use them to keep a boosted track from clipping.
 *
 * A file with no tags has neither gain nor peak; [gainDb] then returns null and playback stays at
 * unity.
 */
data class ReplayGain(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null
) {
    /** The track gain where the file has one, otherwise the album gain; null when neither exists. */
    fun gainDb(useAlbum: Boolean = false): Float? = if (useAlbum) {
        albumGainDb ?: trackGainDb
    } else {
        trackGainDb ?: albumGainDb
    }

    /** Whether the file carries anything a gain stage can use. */
    val hasGain: Boolean get() = trackGainDb != null || albumGainDb != null

    companion object {
        /** Converts ReplayGain's decibel value to a linear multiplier on the PCM samples. */
        fun dbToLinear(gainDb: Float): Float = 10.0.pow(gainDb / 20.0).toFloat()

        /** The multiplier for these tags, or null when the file has no gain. */
        fun linearGain(gain: ReplayGain, useAlbum: Boolean = false): Float? =
            gain.gainDb(useAlbum)?.let(::dbToLinear)
    }
}
