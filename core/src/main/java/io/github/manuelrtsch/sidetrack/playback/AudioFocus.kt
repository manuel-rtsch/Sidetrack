package io.github.manuelrtsch.sidetrack.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import io.github.manuelrtsch.sidetrack.SidetrackDebug

/**
 * Audio focus for one player. Losing focus for good pauses; a transient loss (a call, a
 * notification) pauses and resumes when focus returns. Ducking is left to the system.
 */
class AudioFocus(
    context: Context,
    attributes: AudioAttributes,
    private val onPause: () -> Unit,
    private val onResume: () -> Unit
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var resumeOnGain = false
    private var held = false

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            // Another app, a call or a route change stopping playback is the one pause Sidetrack did
            // not ask for; without this line it looks like the player stopped on its own.
            SidetrackDebug.log(
                "focus change=${name(change)} held=$held resumeOnGain=$resumeOnGain"
            )
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> {
                    held = false
                    resumeOnGain = false
                    onPause()
                }

                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    resumeOnGain = true
                    onPause()
                }

                AudioManager.AUDIOFOCUS_GAIN -> {
                    held = true
                    if (resumeOnGain) onResume()
                    resumeOnGain = false
                }
            }
        }
        .build()

    /** True if playback may start. */
    fun request(): Boolean {
        if (held) return true
        held = audio?.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        resumeOnGain = false
        SidetrackDebug.log("focus request granted=$held")
        return held || audio == null
    }

    fun abandon() {
        resumeOnGain = false
        if (!held) return
        held = false
        SidetrackDebug.log("focus abandoned")
        audio?.abandonAudioFocusRequest(request)
    }

    private fun name(change: Int): String = when (change) {
        AudioManager.AUDIOFOCUS_GAIN -> "gain"
        AudioManager.AUDIOFOCUS_LOSS -> "loss"
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> "lossTransient"
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> "lossTransientCanDuck"
        else -> change.toString()
    }
}
