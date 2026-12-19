package io.github.manuelrtsch.sidetrack.playback

import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState

/*
 * The timer's words on the three surfaces that survive it: the square on Now Playing's bar (spoken,
 * because the bar has no room to print a sentence), Home's now-playing overline and the playback
 * notification's suffix. All three name what the timer does rather than a bare remainder ("23 min
 * left", "after this track"), and the wording holds for music and podcasts, where "sleep" would be
 * a metaphor too many. Nothing here draws the timer's state as a line of text on Now Playing: that
 * row is gone, and its copy went with it.
 */

/** TalkBack description for the square, which is the timer's only control on Now Playing. */
fun SleepTimerState.statusDescription(): UiText = when (this) {
    SleepTimerState.Off -> UiText.of(R.string.sleep_timer_status_off)

    SleepTimerState.EndOfTrack -> UiText.of(R.string.sleep_timer_status_end_of_track)

    SleepTimerState.EndOfChapter -> UiText.of(R.string.sleep_timer_status_end_of_chapter)

    is SleepTimerState.Countdown -> UiText.quantity(
        R.plurals.sleep_timer_status_countdown,
        remainingMinutes
    )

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

    SleepTimerState.EndOfChapter -> UiText.of(R.string.sleep_timer_end_of_chapter)

    is SleepTimerState.Countdown -> UiText.quantity(
        R.plurals.sleep_timer_tile_countdown,
        remainingMinutes
    )

    SleepTimerState.Finished -> UiText.of(R.string.sleep_timer_tile_done)
}

/** Secondary notification line, appended to the artist. Null when no timer is active. */
fun SleepTimerState.notificationSuffix(): UiText? = when (this) {
    SleepTimerState.Off -> null

    SleepTimerState.EndOfTrack -> UiText.of(R.string.sleep_timer_notification_end_of_track)

    SleepTimerState.EndOfChapter -> UiText.of(R.string.sleep_timer_notification_end_of_chapter)

    is SleepTimerState.Countdown -> UiText.quantity(
        R.plurals.sleep_timer_notification_countdown,
        remainingMinutes
    )

    // The timer already did its job; a suffix would claim one is still running.
    SleepTimerState.Finished -> null
}
