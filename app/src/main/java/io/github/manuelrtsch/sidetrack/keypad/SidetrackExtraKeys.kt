package io.github.manuelrtsch.sidetrack.keypad

import android.view.InputDevice
import android.view.KeyEvent
import hrln.interactive.sidekit.design.input.HoldToAct
import io.github.manuelrtsch.sidetrack.app.SidetrackActivity

/**
 * The Cat S22 Flip's two keys beside its D-pad, translated for Sidetrack.
 *
 * The Cat is not a Sidephone module, so Sidekit deliberately does not know it: its key events
 * would otherwise be read as another module's Delete or a gamepad button. The phone's built-in
 * keypad reports no useful input-device name, but the scan codes are stable Linux codes:
 *
 * - Delete: key code 67, scan code 14 (`KEY_BACKSPACE`).
 * - Mic mute: key code 301, scan code 248 (`KEY_MICMUTE`). Android calls 301 `DEMO_APP_1`; the
 *   Cat's firmware gives it the mic-mute meaning.
 *
 * The Cat's input device is recognised at start-up by the two keys it has, and a 301 press also
 * identifies it on the fly. Delete is then claimed only from that same device, so a Bluetooth
 * keyboard's Delete keeps working. A text field owns 67 while it is focused, so it still deletes
 * there and only focuses the action bar elsewhere.
 *
 * The handler sits before Sidekit's module detection and hold tables; [SidetrackActivity] installs
 * it through `SidekitActivity.onSidekitKey`.
 */
internal class SidetrackExtraKeys(
    private val onPlayingNow: () -> Unit,
    private val onSearch: () -> Unit,
    private val focusActionBar: () -> Unit,
    private val openOptions: () -> Unit,
    private val textFocused: () -> Boolean,
    holdMs: Long
) {
    private var catDeviceId: Int? = attachedCatDevice()

    /** A tap keeps the key's printed action; the hold is the second layer, as on a Sidephone. */
    private val holds = HoldToAct(
        holdMs = holdMs,
        onHold = { action, _ ->
            when (action) {
                KeyEvent.KEYCODE_DEL -> openOptions()
                CAT_MIC_MUTE -> onSearch()
            }
        }
    )

    /** Forgets a hold whose release never arrived (the window lost focus). */
    fun reset() {
        holds.reset()
    }

    /** Handles a key from the Cat, or returns false to leave every other keypad alone. */
    fun handle(event: KeyEvent): Boolean {
        if (isMicMute(event) && event.action == KeyEvent.ACTION_DOWN) catDeviceId = event.deviceId
        val ours = when {
            isMicMute(event) -> true
            isDelete(event) -> event.deviceId == catDeviceId
            else -> false
        }
        if (!ours) return false
        // Checked on the press only: the release of a press that went to the text field must go
        // there too, even if focus changed in between (HoldToAct remembers that case itself).
        val editing = isDelete(event) && event.action == KeyEvent.ACTION_DOWN && textFocused()
        return when (
            val result = holds.handle(event) { code ->
                when {
                    code == KeyEvent.KEYCODE_DEL && editing -> null
                    code == KeyEvent.KEYCODE_DEL || code == CAT_MIC_MUTE -> code
                    else -> null
                }
            }
        ) {
            HoldToAct.Result.Pass -> false

            HoldToAct.Result.Consume -> true

            is HoldToAct.Result.Deliver -> {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DEL -> focusActionBar()
                    CAT_MIC_MUTE -> onPlayingNow()
                }
                true
            }
        }
    }

    private fun isDelete(event: KeyEvent): Boolean =
        event.keyCode == KeyEvent.KEYCODE_DEL && event.scanCode == CAT_DELETE_SCAN

    private fun isMicMute(event: KeyEvent): Boolean =
        event.keyCode == CAT_MIC_MUTE && event.scanCode == CAT_MIC_MUTE_SCAN

    /** The built-in keypad that has both a Delete and the Cat's mic-mute key. */
    private fun attachedCatDevice(): Int? = InputDevice.getDeviceIds().firstOrNull { id ->
        val device = InputDevice.getDevice(id) ?: return@firstOrNull false
        !device.isVirtual && device.hasKeys(KeyEvent.KEYCODE_DEL, CAT_MIC_MUTE).all { it }
    }

    companion object {
        /** Android's `KEYCODE_DEMO_APP_1`, which the Cat uses for its mic-mute key. */
        const val CAT_MIC_MUTE = 301

        /** Linux `KEY_BACKSPACE` as the Cat reports it. */
        const val CAT_DELETE_SCAN = 14

        /** Linux `KEY_MICMUTE` as the Cat reports it. */
        const val CAT_MIC_MUTE_SCAN = 248
    }
}
