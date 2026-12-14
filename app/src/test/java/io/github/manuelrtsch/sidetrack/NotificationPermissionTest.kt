package io.github.manuelrtsch.sidetrack

import android.os.Build
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.shouldAskForNotifications
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dialog belongs to the first playback on Android 13+, and to nothing else.
 *
 * Asking at launch would prompt for a feature the user may never use; asking when a restored but
 * paused queue is merely drawn would do the same. A refusal is answer enough for the process.
 */
class NotificationPermissionTest {
    @Test fun android12AndBelowNeverAsks() {
        assertFalse(
            shouldAskForNotifications(
                Build.VERSION_CODES.S_V2,
                granted = false,
                playing = true,
                asked = false
            )
        )
    }

    @Test fun android13AsksOnTheFirstPlay() {
        assertTrue(
            shouldAskForNotifications(
                Build.VERSION_CODES.TIRAMISU,
                granted = false,
                playing = true,
                asked = false
            )
        )
    }

    @Test fun anAlreadyGrantedPermissionIsNotAskedAgain() {
        assertFalse(
            shouldAskForNotifications(
                Build.VERSION_CODES.TIRAMISU,
                granted = true,
                playing = true,
                asked = false
            )
        )
    }

    @Test fun aRestoredPausedQueueIsNotAPlayRequest() {
        assertFalse(
            shouldAskForNotifications(
                Build.VERSION_CODES.TIRAMISU,
                granted = false,
                playing = false,
                asked = false
            )
        )
    }

    @Test fun theProcessAsksOnlyOnce() {
        assertFalse(
            shouldAskForNotifications(
                Build.VERSION_CODES.TIRAMISU,
                granted = false,
                playing = true,
                asked = true
            )
        )
    }
}
