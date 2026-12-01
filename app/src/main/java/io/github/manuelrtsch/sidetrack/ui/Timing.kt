package io.github.manuelrtsch.sidetrack.ui

/**
 * How long a row must hold focus before its detail prefetch, gutter or swipe action appears.
 * Lighter than a key repeat: sweeping the list cancels the wait, while reading a row leaves enough
 * time for the request to start before Select opens the destination.
 */
internal const val ROW_FOCUS_DELAY_MS = 250L

/** How long a focus ring or focus indication takes to settle. */
internal const val FOCUS_ANIM_MS = 120
