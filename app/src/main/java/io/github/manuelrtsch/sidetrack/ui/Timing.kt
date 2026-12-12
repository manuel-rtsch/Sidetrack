package io.github.manuelrtsch.sidetrack.ui

/**
 * The one beat of the focus choreography: the closing square, the list glide, the arriving square,
 * the scrub's hold window and the pause before a detail prefetch or swipe action appears all share
 * this single duration. One rhythm instead of a pile of near-miss constants — a deliberate step
 * lands in roughly three beats (~420ms), while a held key, repeating faster than one beat, parks
 * in the measure pass instead.
 *
 * Lighter than a key repeat's second step: sweeping the list cancels the wait, while reading a row
 * leaves enough time for the prefetch request to start before Select opens the destination.
 */
internal const val FOCUS_STEP_MS = 140

/**
 * How long the focus must rest before the run counts as settled: the square opens, and the list
 * lets the old gutter finish closing before it moves. Two beats — a held D-pad repeats slower
 * than one beat but faster than two, so a scrub never opens a square midway or pauses the list
 * to wait for a close that is still running.
 */
internal const val SETTLE_MS = FOCUS_STEP_MS * 2

/** How long a focus ring or focus indication takes to settle. */
internal const val FOCUS_ANIM_MS = 120
