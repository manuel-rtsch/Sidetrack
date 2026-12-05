package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.playback.SleepTimerState

/**
 * The words on Now Playing's sleep-timer row, which is the timer's one control there. The row has to
 * work when nothing is armed — an unarmed timer has no state to show, yet the destination still has
 * to be named — so the name comes first and the state follows it after a middot, the way every
 * metadata line in the app joins its parts. The state names what the timer does rather than a bare
 * remainder ("23 min left", "after this track"), and the wording holds for music and podcasts, where
 * "sleep" would be a metaphor too many.
 */
fun SleepTimerState.rowText(): UiText = when (this) {
    SleepTimerState.Off -> UiText.of(R.string.sleep_timer)
    SleepTimerState.EndOfTrack -> UiText.of(R.string.sleep_timer_row_end_of_track)
    is SleepTimerState.Countdown -> UiText.quantity(R.plurals.sleep_timer_row_countdown, remainingMinutes)
    SleepTimerState.Finished -> UiText.of(R.string.sleep_timer_row_paused)
}

/** TalkBack description for the row, which is the timer's control on Now Playing. */
fun SleepTimerState.statusDescription(): UiText = when (this) {
    SleepTimerState.Off -> UiText.of(R.string.sleep_timer_status_off)
    SleepTimerState.EndOfTrack -> UiText.of(R.string.sleep_timer_status_end_of_track)
    is SleepTimerState.Countdown -> UiText.quantity(R.plurals.sleep_timer_status_countdown, remainingMinutes)
    SleepTimerState.Finished -> UiText.of(R.string.sleep_timer_status_finished)
}

/**
 * Overline indicator on Home's now-playing tile, replacing the Now Playing label. Short, one line:
 * the tile's icon carries the playback state, so the wording names only the timer. The words stay
 * in sentence case; the overline is the surface that uppercases them.
 */
fun SleepTimerState.tileText(): UiText? = when (this) {
    SleepTimerState.Off -> null
    SleepTimerState.EndOfTrack -> UiText.of(R.string.sleep_timer_end_of_track)
    is SleepTimerState.Countdown -> UiText.quantity(R.plurals.sleep_timer_tile_countdown, remainingMinutes)
    SleepTimerState.Finished -> UiText.of(R.string.sleep_timer_tile_done)
}

/** Secondary notification line, appended to the artist. Null when no timer is active. */
fun SleepTimerState.notificationSuffix(): UiText? = when (this) {
    SleepTimerState.Off -> null

    SleepTimerState.EndOfTrack -> UiText.of(R.string.sleep_timer_notification_end_of_track)

    is SleepTimerState.Countdown -> UiText.quantity(R.plurals.sleep_timer_notification_countdown, remainingMinutes)

    // The timer already did its job; a suffix would claim one is still running.
    SleepTimerState.Finished -> null
}
