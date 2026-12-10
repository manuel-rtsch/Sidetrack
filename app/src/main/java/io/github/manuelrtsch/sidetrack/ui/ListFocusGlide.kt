package io.github.manuelrtsch.sidetrack.ui

import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.library
import kotlin.math.abs
import kotlinx.coroutines.delay

/**
 * How long another focus move still counts as the same scrub. A key held down repeats faster than
 * the glide finishes; moving at that pace has to park the row instead of animating it.
 */
internal const val HOLD_WINDOW_MS = 120L

/** How long the list takes to slide one row after the old square has closed. */
internal const val FOCUS_GLIDE_MS = 180

/** The focused child's bounds when focus moved, relative to the list's viewport. */
private data class FocusRequest(val offset: Float, val size: Float, val version: Long)

/**
 * Watches the focused child independently of the bring-into-view machinery.
 *
 * A focused row that is already fully visible never produces a bring-into-view request, so a spec
 * alone would leave it wherever it happened to be. The focus bounds observer is told about every
 * focus change, which is what lets the row be parked in the second slot on every step, not only
 * when the list has to scroll to reach it.
 */
private class FocusTracker {
    var listTop = 0f
    var request by mutableStateOf<FocusRequest?>(null)
        private set

    private var lastBounds: LayoutCoordinates? = null
    private var version = 0L

    fun onFocused(bounds: LayoutCoordinates?) {
        if (bounds == null) {
            lastBounds = null
            return
        }
        // Our own glide repositions the focused child every frame; those callbacks must not
        // restart the glide. A focus move hands over a different focused node.
        if (bounds === lastBounds) return
        lastBounds = bounds
        val rect = bounds.boundsInRoot()
        request = FocusRequest(
            offset = rect.top - listTop,
            size = bounds.size.height.toFloat(),
            version = ++version
        )
    }
}

/**
 * Drives a list's scroll from the focused child and from its gutters, so a key step reads as one
 * sequence: the row that lost focus closes its square, the list glides until the focused row sits
 * one slot below the top, then the new square arrives. [RowGutterState.Settle] owns the opening and
 * waits for this glide once the state is attached.
 *
 * This is the app-wide version of the queue's band. Every list calls it with the states its rows
 * use (a library mixes track rows and artist/album rows, so it passes both), attaches the returned
 * modifier to its list, and sets `SidekitList(focusScroll = false)`; Sidekit's own band would
 * otherwise scroll at the same time.
 *
 * A held key, or a row that has not been built, parks in the same measure pass. The focus would
 * otherwise outrun the animation and the lazy list would drop the row before the glide reached it.
 */
// Focused bounds is the only callback that also fires when the newly focused row is already fully
// visible; a bring-into-view spec is never consulted in that case. The modifier still works in the
// Compose version this app pins.
@Suppress("DEPRECATION")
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
    val tracker = remember { FocusTracker() }
    val clock = remember { FocusClock() }
    val request = tracker.request
    LaunchedEffect(request) {
        val focused = request ?: return@LaunchedEffect
        val now = SystemClock.uptimeMillis()
        val sinceLastFocus = clock.last?.let { now - it } ?: Long.MAX_VALUE
        clock.last = now
        val gap = listState.layoutInfo.mainAxisItemSpacing
        val delta = focused.offset - (top + focused.size + gap)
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
        .onGloballyPositioned { tracker.listTop = it.boundsInRoot().top }
        .onFocusedBoundsChanged(tracker::onFocused)
}

/** The last focus timestamp survives the effect restarting on every step. */
private class FocusClock {
    var last: Long? = null
}
