package io.github.manuelrtsch.sidetrack.playback

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.manuelrtsch.sidetrack.app.SidetrackViewModel
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.AppSessions
import io.github.manuelrtsch.sidetrack.playback.PlaybackNotificationHooks

/**
 * Whether the notification dialog belongs to the state that just arrived.
 *
 * Only Android 13 gates notifications, the ask belongs to playback that is actually starting — a
 * restored but paused queue is not a request to play — and one ask per process is enough, since the
 * platform stops showing the dialog after a second refusal anyway.
 */
internal fun shouldAskForNotifications(
    sdk: Int,
    granted: Boolean,
    playing: Boolean,
    asked: Boolean
): Boolean = sdk >= Build.VERSION_CODES.TIRAMISU && !granted && playing && !asked

/** The one ask per process, so navigating between screens cannot repeat the dialog. */
private object NotificationAsk {
    var asked = false
}

/**
 * Asks for the notification permission the first time something plays.
 *
 * From Android 13 the playback notification stays hidden until the grant, while the foreground
 * service keeps running regardless: the music would continue with no controls to reach it. Asking
 * at launch would be a prompt for a feature the user may never use, and the service itself cannot
 * ask, so the request rides with the state that needs it — whichever screen started playback.
 *
 * A notification posted while the dialog is up is dropped, so a grant refreshes the service once to
 * put the first track's controls in the shade.
 */
@Composable
internal fun AskForNotificationsOnPlayback(vm: SidetrackViewModel) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val playback by vm.playbackState.collectAsStateWithLifecycle()
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) return@rememberLauncherForActivityResult
            AppSessions.get(context).playbackOrNull?.let {
                PlaybackNotificationHooks.refresh(context, it)
            }
        }
    LaunchedEffect(playback.isPlaying) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!shouldAskForNotifications(
                Build.VERSION.SDK_INT,
                granted,
                playback.isPlaying,
                NotificationAsk.asked
            )
        ) {
            return@LaunchedEffect
        }
        NotificationAsk.asked = true
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
