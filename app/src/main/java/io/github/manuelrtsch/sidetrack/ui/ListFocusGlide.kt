package io.github.manuelrtsch.sidetrack.ui

import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import io.github.manuelrtsch.sidetrack.app.with
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * How long another focus move still counts as the same scrub. A key held down repeats faster than
 * the glide finishes; moving at that pace has to park the row instead of animating it.
 */
internal const val HOLD_WINDOW_MS = 120L

/** How long the list takes to slide one row after the old square has closed. */
internal const val FOCUS_GLIDE_MS = 180

/**
 * Drives a list's scroll from the row that holds focus and from its gutters, so a key step reads
 * as one sequence: the row that lost focus closes its square, the list glides until the focused
 * row sits one slot below the top, then the new square arrives. [RowGutterState.Settle] owns the
 * opening and waits for this glide once the state is attached.
 *
 * This is the app-wide version of the queue's band. Every list calls it with the states its rows
 * use (a library mixes track rows and artist/album rows, so it passes both), attaches the returned
 * modifier to its list, and sets `SidekitList(focusScroll = false)`; Sidekit's own band would
 * otherwise scroll at the same time.
 *
 * The focused row's geometry is read from the row shells' own focus report
 * ([RowGutterState.focusedKey]) against the list's layout info, rather than from a per-child
 * bounds callback. Every row publishes its focus change here, which is what lets the row be parked
 * in the second slot on every step, not only when the list has to scroll to reach it: a focused
 * row that is already fully visible never produces a bring-into-view request, so a spec alone
 * would leave it wherever it happened to be. (Compose 1.13 removed the bounds callback this band
 * used to ride; the row shells carry the same signal.)
 *
 * A held key, or a row that has not been built yet, parks in the same measure pass. The focus
 * would otherwise outrun the animation and the lazy list would drop the row before the glide
 * reached it.
 */
@Composable
fun ListFocusGlide(
    padding: PaddingValues,
    listState: LazyListState,
    vararg gutters: RowGutterState
): Modifier {
    val density = LocalDensity.current
    val top = with(density) { padding.calculateTopPadding().toPx() }
    // Settle waits for the scroll once it can see the list; a screen that remembered its gutter
    // state before the scaffold still gets the close -> glide -> open order.
    gutters.forEach { it.attachListState(listState) }
    val clock = remember { FocusClock() }
    // At most one gutter state holds a key: a focus move hands the key over inside one dispatch,
    // so the row that lost focus clears itself before the new row's key is read again.
    val focusedKey = gutters.firstNotNullOfOrNull { it.focusedKey }
    LaunchedEffect(focusedKey) {
        // Focus leaving the rows — to a bar, a tile, the list's edge — is not a new target: the
        // glide keeps driving to the row it was already driving to, so the list never stops
        // between two slots. The timestamp stays the last real focus move's, so a glide that
        // finishes after focus left is still measured against the step that started it.
        val key = focusedKey ?: clock.lastKey ?: return@LaunchedEffect
        if (focusedKey != null) clock.last = SystemClock.uptimeMillis()
        clock.lastKey = key
        // The newly focused row is composed before the measure pass that gives it a slot: wait
        // for the list to report its geometry. If focus moves on first, this effect restarts
        // with the new key and the wait starts over.
        val focused = snapshotFlow {
            listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.key == key }
                ?.let { it.offset.toFloat() to it.size.toFloat() }
        }.filterNotNull().first()
        val sinceLastFocus = clock.last?.let { SystemClock.uptimeMillis() - it } ?: Long.MAX_VALUE
        val layout = listState.layoutInfo
        val gap = layout.mainAxisItemSpacing
        // A row's offset lives in scroll-position space: the list adds its top content padding
        // when it places the row, so the row's visual top is `offset + beforeContentPadding`.
        // The target — one slot below the first row's slot — is measured from the glide's own
        // top padding; the two paddings cancel on every list that passes one padding to both,
        // and the difference is kept so a band parked against a different edge still lands right.
        val delta = (focused.first + layout.beforeContentPadding) - (top + focused.second + gap)
        if (abs(delta) <= 1f) return@LaunchedEffect
        if (sinceLastFocus <= HOLD_WINDOW_MS) {
            listState.dispatchRawDelta(delta)
            return@LaunchedEffect
        }
        // After a pause the old square finishes closing before the list moves. A scrub keeps
        // retargeting from the current offset, so it never stops between two rows.
        val settleStep = sinceLastFocus > ROW_FOCUS_DELAY_MS
        val closing = gutters.any { it.focusClosingKey != null }
        if (settleStep && closing && !listState.isScrollInProgress) {
            delay(GUTTER_ANIM_MS.toLong())
        }
        listState.animateScrollBy(delta, tween(FOCUS_GLIDE_MS, easing = FastOutSlowInEasing))
    }
    return Modifier
}

/** The last focus target and its timestamp survive the effect restarting on every step. */
private class FocusClock {
    var last: Long? = null
    var lastKey: Any? = null
}
