package io.github.manuelrtsch.sidetrack.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.more

// The easter egg at the bottom of a long list. Every paginated list ends with a "more" row while
// the service has pages left; when the last page lands and the list holds at least
// [EGG_MIN_ITEMS] items, a quiet message takes the footer's place instead. The message is a
// message, not a control: it never takes focus, so the D-pad glide skips over it.

/** A list must hold this many items before its end is worth celebrating. */
private const val EGG_MIN_ITEMS = 256

/** The pool the egg draws from; one line is drawn per composition, so a fresh scroll may wink. */
private val EGG_MESSAGES = intArrayOf(
    R.string.egg_well_finished,
    R.string.egg_algorithm_break,
    R.string.egg_free_time,
    R.string.egg_asleep,
    R.string.egg_touch_grass,
    R.string.egg_battery,
    R.string.egg_rejoin,
    R.string.egg_hydrate,
    R.string.egg_traveler,
    R.string.egg_new_game_plus,
    R.string.egg_credits,
    R.string.egg_boss_defeated
)

/**
 * The end-of-list egg: [itemCount] decides whether the list is long enough to earn one, and the
 * caller decides whether the end has been reached (it renders nothing below the threshold, and
 * nothing is composed until the lazy list scrolls the egg into view anyway).
 */
@Composable
fun EndOfListEgg(itemCount: Int, modifier: Modifier = Modifier) {
    if (itemCount < EGG_MIN_ITEMS) return
    val message = stringResource(remember { EGG_MESSAGES.random() })
    SidekitText(
        message,
        modifier
            .fillMaxWidth()
            .padding(vertical = SidekitTheme.spacing.itemPadding),
        style = SidekitTheme.typography.label,
        color = SidekitTheme.colors.surfaceA6,
        maxLines = 2,
        textAlign = TextAlign.Center
    )
}
