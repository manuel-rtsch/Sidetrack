package io.github.manuelrtsch.sidetrack

import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.delete
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.keypad.SidetrackExtraKeys
import io.github.manuelrtsch.sidetrack.keypad.SidetrackExtraKeys.Companion.CAT_DELETE_SCAN
import io.github.manuelrtsch.sidetrack.keypad.SidetrackExtraKeys.Companion.CAT_MIC_MUTE
import io.github.manuelrtsch.sidetrack.keypad.SidetrackExtraKeys.Companion.CAT_MIC_MUTE_SCAN
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SidetrackExtraKeysTest {
    private var playingNow = 0
    private var search = 0
    private var focusedBar = 0
    private var options = 0
    private var textFocused = false

    private val keys = SidetrackExtraKeys(
        onPlayingNow = { playingNow++ },
        onSearch = { search++ },
        focusActionBar = { focusedBar++ },
        openOptions = { options++ },
        textFocused = { textFocused },
        holdMs = HOLD_MS
    )

    @Test
    fun `mic mute tap opens playing now`() {
        assertTrue(keys.handle(down(CAT_MIC_MUTE)))
        assertTrue(keys.handle(up(CAT_MIC_MUTE)))

        assertEquals(1, playingNow)
        assertEquals(0, search)
    }

    @Test
    fun `mic mute hold opens search`() {
        assertTrue(keys.handle(down(CAT_MIC_MUTE)))
        idlePastHold()
        assertTrue(keys.handle(heldUp(CAT_MIC_MUTE)))

        assertEquals(0, playingNow)
        assertEquals(1, search)
    }

    @Test
    fun `delete is left alone until the cat has identified itself`() {
        assertFalse(keys.handle(down(DELETE)))
        assertFalse(keys.handle(up(DELETE)))

        assertEquals(0, focusedBar)
        assertEquals(0, options)
    }

    @Test
    fun `delete tap focuses the action bar after mic mute identifies the device`() {
        identifyCat()

        assertTrue(keys.handle(down(DELETE)))
        assertTrue(keys.handle(up(DELETE)))

        assertEquals(1, focusedBar)
        assertEquals(0, options)
    }

    @Test
    fun `delete hold opens the options`() {
        identifyCat()

        assertTrue(keys.handle(down(DELETE)))
        idlePastHold()
        assertTrue(keys.handle(heldUp(DELETE)))

        assertEquals(0, focusedBar)
        assertEquals(1, options)
    }

    @Test
    fun `delete from another device is a normal delete`() {
        identifyCat()

        assertFalse(keys.handle(down(DELETE, deviceId = OTHER_DEVICE)))
        assertFalse(keys.handle(up(DELETE, deviceId = OTHER_DEVICE)))

        assertEquals(0, focusedBar)
        assertEquals(0, options)
    }

    @Test
    fun `delete belongs to a focused text field`() {
        identifyCat()
        textFocused = true

        assertFalse(keys.handle(down(DELETE)))
        assertFalse(keys.handle(up(DELETE)))

        assertEquals(0, focusedBar)
        assertEquals(0, options)
    }

    @Test
    fun `a delete with another scan code is not the cat's key`() {
        identifyCat()

        assertFalse(keys.handle(down(DELETE, scanCode = 111)))
        assertFalse(keys.handle(up(DELETE, scanCode = 111)))
    }

    @Test
    fun `a mic mute with another scan code is not the cat's key`() {
        assertFalse(keys.handle(down(CAT_MIC_MUTE, scanCode = 0)))
        assertFalse(keys.handle(up(CAT_MIC_MUTE, scanCode = 0)))
    }

    private fun identifyCat() {
        keys.handle(down(CAT_MIC_MUTE))
        keys.handle(up(CAT_MIC_MUTE))
    }

    private fun idlePastHold() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(HOLD_MS + 50))
    }

    private fun down(
        key: Int,
        deviceId: Int = CAT_DEVICE,
        scanCode: Int = scanFor(key)
    ) = event(KeyEvent.ACTION_DOWN, key, deviceId, scanCode, eventTime = 0L)

    private fun up(
        key: Int,
        deviceId: Int = CAT_DEVICE,
        scanCode: Int = scanFor(key)
    ) = event(KeyEvent.ACTION_UP, key, deviceId, scanCode, eventTime = 10L)

    private fun heldUp(
        key: Int,
        deviceId: Int = CAT_DEVICE,
        scanCode: Int = scanFor(key)
    ) = event(KeyEvent.ACTION_UP, key, deviceId, scanCode, eventTime = HOLD_MS + 100)

    private fun scanFor(key: Int): Int = if (key == DELETE) CAT_DELETE_SCAN else CAT_MIC_MUTE_SCAN

    private fun event(
        action: Int,
        key: Int,
        deviceId: Int,
        scanCode: Int,
        eventTime: Long
    ) = KeyEvent(
        0L,
        eventTime,
        action,
        key,
        0,
        0,
        deviceId,
        scanCode,
        0,
        InputDevice.SOURCE_KEYBOARD
    )

    private companion object {
        const val HOLD_MS = 400L
        const val DELETE = KeyEvent.KEYCODE_DEL
        const val CAT_DEVICE = 7
        const val OTHER_DEVICE = 8
    }
}
