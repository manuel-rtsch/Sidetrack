package io.github.manuelrtsch.sidetrack

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimationRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.theme.SidekitTheme
import kotlinx.coroutines.delay

/** The record is one size on every status surface: it never shrinks with the space it is given. */
private val StatusRecordSize = 128.dp

/** The gap under the record, the same whether it is turning or still. */
private val StatusRecordGap = 16.dp

/** The block's own breathing room, the same for a load and for the state it settles on. */
private val StatusBlockPadding = 24.dp
private val StatusBlockPaddingVertical = 16.dp

/**
 * The vinyl record used by the loading and status screens. It is drawn once and can be rotated by
 * the caller: spinning means work is in flight, still means the screen has settled on a state.
 */
@Composable
private fun VinylRecord(angle: Float, modifier: Modifier = Modifier) {
    val colors = SidekitTheme.colors
    Canvas(modifier.rotate(angle)) {
        val radius = size.minDimension / 2f
        val centre = Offset(size.width / 2f, size.height / 2f)
        drawCircle(colors.surfaceA2, radius, centre)
        drawCircle(colors.surfaceA4, radius, centre, style = Stroke(width = 1.dp.toPx()))
        for (groove in 1..5) {
            drawCircle(
                colors.surfaceA3,
                radius * (0.52f + groove * 0.075f),
                centre,
                style = Stroke(width = 1.dp.toPx())
            )
        }
        drawCircle(colors.primaryA1, radius * 0.34f, centre)
        drawCircle(colors.primaryA3, radius * 0.34f, centre, style = Stroke(width = 1.dp.toPx()))
        drawCircle(colors.surfaceA1, radius * 0.055f, centre)
        drawArc(
            color = colors.light.copy(alpha = 0.18f),
            startAngle = -60f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = Offset(centre.x - radius * 0.86f, centre.y - radius * 0.86f),
            size = Size(radius * 1.72f, radius * 1.72f),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

/**
 * Where a status block is placed, and therefore who owns its centring.
 *
 * [Page] fills the space the host gives it and centres the block there — the whole page, or a
 * region a screen carved out for it (the library's area under its filter row). [Inline] wraps the
 * block and lets the host place it, for a list item whose height is unbounded.
 */
enum class StatusPlacement {
    Page,
    Inline
}

/**
 * One node for a whole status block: the title is what it *is*, the hint is its state.
 *
 * The record, title and hint are drawn separately, so without this TalkBack would read the
 * record's description and then the same title again as text. Clearing the descendants leaves one
 * announcement. [live] marks the block polite: a load that starts or fails after focus landed must
 * still be spoken, while a settled state that was already on screen did not change.
 */
private fun Modifier.statusBlock(title: String, hint: String?, live: Boolean): Modifier = clearAndSetSemantics {
    contentDescription = title
    if (hint != null) stateDescription = hint
    if (live) liveRegion = LiveRegionMode.Polite
}

/**
 * The one layout every status surface goes through: record, title and hint, one padding and one
 * gap for loading and settled states alike.
 *
 * A [StatusPlacement.Page] block centres in the space it is given. It only scrolls when the host
 * gives it a bounded height: a list item measures with an infinite maximum, and a scrollable
 * column there would crash the list. The scroll child itself measures with an infinite maximum, so
 * on its own it would wrap and [Arrangement.Center] would have nothing to distribute — the block
 * would stick to the top as soon as it overflowed. Holding the scrollable column to the box's
 * height as a minimum keeps it centred while it fits and scrolls it from the top when it does not.
 */
@Composable
private fun StatusLayout(
    title: String,
    hint: String?,
    modifier: Modifier = Modifier,
    placement: StatusPlacement = StatusPlacement.Page,
    live: Boolean = false,
    artwork: Boolean = true,
    angle: Float = 0f
) {
    val colors = SidekitTheme.colors
    val scrollState = rememberScrollState()
    BoxWithConstraints(
        modifier.then(
            if (placement == StatusPlacement.Page) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
        ),
        contentAlignment = Alignment.Center
    ) {
        val bounded = placement == StatusPlacement.Page && maxHeight != Dp.Infinity
        val fit = if (bounded) {
            Modifier.verticalScroll(scrollState).heightIn(min = maxHeight)
        } else {
            Modifier
        }
        Column(
            Modifier
                .fillMaxWidth()
                .then(fit)
                .padding(horizontal = StatusBlockPadding, vertical = StatusBlockPaddingVertical)
                .statusBlock(title, hint, live),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (artwork) {
                VinylRecord(angle, Modifier.size(StatusRecordSize))
                Spacer(Modifier.height(StatusRecordGap))
            }
            SidekitText(
                title,
                style = SidekitTheme.typography.bodySmall,
                color = colors.light,
                textAlign = TextAlign.Center,
                maxLines = 3
            )
            if (hint != null) {
                Spacer(Modifier.height(4.dp))
                SidekitText(
                    hint,
                    style = SidekitTheme.typography.caption,
                    color = colors.surfaceA6,
                    textAlign = TextAlign.Center,
                    maxLines = 3
                )
            }
        }
    }
}

/**
 * A centred vinyl record for the first load of an artist or collection. The record turns while the
 * catalog request is in flight, so the screen reads as activity rather than a stalled empty state.
 *
 * It shares [StatusLayout] with the settled state, so the load hands over to its outcome without
 * the block moving.
 */
@Composable
fun LoadingScreen(
    modifier: Modifier = Modifier,
    title: String? = null,
    hint: String? = null,
    placement: StatusPlacement = StatusPlacement.Page
) {
    val shownTitle = title ?: stringResource(R.string.status_loading)
    val transition = rememberInfiniteTransition(label = "record")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = LinearEasing),
            repeatMode = AnimationRepeatMode.Restart
        ),
        label = "recordAngle"
    )
    StatusLayout(
        shownTitle,
        hint,
        modifier,
        placement,
        live = true,
        angle = angle
    )
}

/**
 * The settled counterpart to [LoadingScreen]: the same record, but still. Used for empty and
 * failed library loads so those states look intentional instead of like a blank list.
 *
 * A failed page's retry is an action-bar button, not a block here: the screen already has a Back
 * target there, and the two belong together. That leaves the block free to show only the record,
 * title and hint.
 *
 * The block centres in whatever space it is given; [placement] is how a list item says it has no
 * space of its own to centre in. The record is a uniform 128 dp on every surface: one size
 * everywhere rather than one that shrinks with the available height.
 */
@Composable
fun StatusScreen(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    artwork: Boolean = true,
    /** A state that just changed (a failure) is announced; a settled empty page is not. */
    announce: Boolean = false,
    placement: StatusPlacement = StatusPlacement.Page
) {
    StatusLayout(title, hint, modifier, placement, live = announce, artwork = artwork)
}

/** How long a first load may run before the surface admits it is slow. */
private const val SLOW_LOAD_MS = 8_000L

/**
 * The one status surface for a region with nothing else to show: loading, failed, or settled
 * empty. Both states come from [LoadingScreen] and [StatusScreen], so a library page, a search and
 * a playlist picker wait and fail in the same shape instead of each owning a branch of the same
 * `when`.
 *
 * Retry is deliberately absent: the screen's action bar owns it (see [StatusScreen]), and a caller
 * with no retry simply passes none.
 *
 * [emptyTitle] is null for a caller that has a transient nothing-yet state (an initial fetch that
 * has not marked itself loading); it then renders nothing rather than claiming the region is
 * empty. [loadingTitle] is required because "Loading…" never says what is loading.
 */
@Composable
internal fun LoadSurface(
    loading: Boolean,
    loadingTitle: String,
    modifier: Modifier = Modifier,
    loadingHint: String? = null,
    error: UiText? = null,
    errorTitle: String? = null,
    emptyTitle: String? = null,
    emptyHint: String? = null,
    placement: StatusPlacement = StatusPlacement.Page
) {
    // A slow request gets one honest sentence after a while, without a second state machine: the
    // timer only matters while this surface is showing a load.
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(loading, loadingTitle) {
        slow = false
        if (loading) {
            delay(SLOW_LOAD_MS)
            slow = true
        }
    }
    when {
        loading -> LoadingScreen(
            modifier,
            title = loadingTitle,
            hint = if (slow) stringResource(R.string.status_still_loading) else loadingHint,
            placement = placement
        )

        error != null -> StatusScreen(
            errorTitle ?: stringResource(R.string.status_load_failed),
            modifier,
            hint = error.asString(),
            announce = true,
            placement = placement
        )

        emptyTitle != null -> StatusScreen(emptyTitle, modifier, hint = emptyHint, placement = placement)
    }
}
