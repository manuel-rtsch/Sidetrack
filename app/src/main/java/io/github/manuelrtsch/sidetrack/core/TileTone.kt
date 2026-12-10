package io.github.manuelrtsch.sidetrack.core

import androidx.compose.ui.graphics.Color

/**
 * Colour of a tile, row or chip — the surfaces whose shape already says "press me". Unlike an
 * action-bar square, a container spends its colour on **state**, never on availability: neutral is
 * the idle surface, green is the one engaged state, and grey is what cannot be pressed. Bars do the
 * opposite (accent while live, green while on); `docs/dev/menus.md` states the split.
 *
 * [Play] is the single container that shows a role instead of a state, because it is the player's
 * commit and stays green while paused. It shares [Active]'s colour on purpose: the app has one
 * affirmative green, not two.
 *
 * [Accent] is the one exception the other way: Home's queue square is an anchor of the page, not a
 * state, so it wears the theme accent beside the two bottom actions. New containers should not use
 * it; the rule exists to keep this one anchor from looking like a saved thing.
 */
enum class TileTone {
    /** Off, unselected and still pressable: the normal surface. */
    Neutral,

    /** The player's commit: play/pause, green in both transport states. */
    Play,

    /** The control's own state is on, selected, saved or followed. */
    Active,

    /** Home's queue anchor: a way in, not a state. The only container that wears the accent. */
    Accent,

    /** The control cannot be pressed. */
    Muted;

    fun colour(colors: hrln.interactive.sidekit.design.theme.SidekitColors): Color = when (this) {
        Neutral -> colors.surfaceA3
        Play -> colors.emphasisA1
        Active -> colors.successA1
        Accent -> colors.primaryA1
        Muted -> colors.surfaceA2
    }
}
