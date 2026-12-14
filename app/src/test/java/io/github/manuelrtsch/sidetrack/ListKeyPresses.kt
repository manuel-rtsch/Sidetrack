package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey

/**
 * The two presses the list-cursor suites share: a deliberate step, and a hold that runs the
 * repeats out before it lets the key go. The hold passes the initial repeat delay, so the list has
 * seen a good few steps by the time it ends.
 */
internal fun ComposeContentTestRule.holdKey(key: Key) {
    onNode(isFocused()).performKeyInput {
        keyDown(key)
        advanceEventTime(1_000)
    }
    waitForIdle()
    onNode(isFocused()).performKeyInput { keyUp(key) }
    waitForIdle()
}

/** One deliberate step: key down and up in the same beat, with no repeat time in between. */
internal fun ComposeContentTestRule.press(key: Key) {
    onNode(isFocused()).performKeyInput { pressKey(key) }
    waitForIdle()
}
