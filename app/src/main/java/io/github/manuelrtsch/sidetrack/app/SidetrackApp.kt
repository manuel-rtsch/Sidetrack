package io.github.manuelrtsch.sidetrack.app

import android.app.Application
import android.os.Build
import android.os.Process
import io.github.manuelrtsch.sidetrack.BuildConfig
import io.github.manuelrtsch.sidetrack.Diagnostics
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.data.DebugLatency

/**
 * Process entry point for diagnostics that must exist before the first Activity or service.
 *
 * The rolling playback log is deliberately installed here: a stall during an early play command
 * or a notification action has to be captured even when no screen was ever opened.
 */
class SidetrackApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Debug, dev and profile builds are the ones used for a field capture, so they keep the
        // file on without the log tag. Release still opts in with `log.tag.SidetrackDebug DEBUG`.
        SidetrackDebug.installFileLog(
            this,
            always = BuildConfig.BUILD_TYPE == "debug" ||
                BuildConfig.BUILD_TYPE == "dev" ||
                BuildConfig.BUILD_TYPE == "profile"
        )
        // The first line of every capture: a log that arrived without it cannot be placed against a
        // release, and a restart is invisible without the pid and the build it came back as.
        SidetrackDebug.log(
            "start version=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) " +
                "build=${BuildConfig.BUILD_TYPE} abi=${Build.SUPPORTED_ABIS.firstOrNull()} " +
                "device=${Build.MANUFACTURER} ${Build.MODEL} " +
                "android=${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) " +
                "pid=${Process.myPid()}"
        )
        // Installed before anything else can fail: a crash in the first play command is exactly
        // the report this exists for, and a handler added later would miss it. A release build
        // gets the same file, because the user reporting a bug cannot run adb.
        Diagnostics.install(this) {
            "version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) " +
                "${BuildConfig.BUILD_TYPE}\n" +
                "device ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} " +
                "(SDK ${Build.VERSION.SDK_INT})"
        }
        // Only the debug build honours `-PsidetrackLatencyMs`; `dev`, `profile`, `demo` and
        // release are not `DEBUG`, so their network calls cannot be slowed by a stray flag.
        if (BuildConfig.DEBUG) {
            DebugLatency.millis = BuildConfig.NETWORK_DELAY_MS
            if (DebugLatency.millis > 0) {
                SidetrackDebug.log(
                    "network delay: ${DebugLatency.millis} ms before every provider call"
                )
            }
        }
        StartupTrace.mark("application created")
    }
}
