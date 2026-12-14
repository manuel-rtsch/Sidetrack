package io.github.manuelrtsch.sidetrack.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.BadgeCorner
import io.github.manuelrtsch.sidetrack.core.ItemCornerRadius
import io.github.manuelrtsch.sidetrack.core.MediaRowMetrics
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.SavedBadge
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rowBadgeShape
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlinx.coroutines.flow.StateFlow

/**
 * What a list row says about the audio, and it says it once.
 *
 * The row that is playing now is marked by where it has got to: [RowPlaybackLine] along its lower
 * edge, the line a podcast row already draws for where it was left off. A collection row has no
 * offset of its own, so an album, playlist, show or artist whose content is playing is marked by
 * [PlaybackChip] on its cover instead. Never both: two accents on one row at 480 px read as clutter
 * rather than as one fact, and a chip beside the line would be the second telling.
 *
 * Built once per list from [PlaybackUiState.audioFor] rather than read per row, so a row receives
 * a small value it can compare and skip on. [position] is carried, not collected: only
 * [RowPlaybackLine] subscribes to it, one composable per screen at most, so the one-second clock
 * tick never reaches the list itself.
 *
 * There is deliberately no animation. A permanently running equaliser would keep the display
 * pipeline awake for as long as audio plays (the same reason Now Playing only animates the bars in
 * its transient confirmation), and the frozen-versus-moving line already separates playing from
 * paused: a paused queue draws its line at the offset it stopped at, in the muted grey.
 */
@Immutable
data class RowAudio(
    /** True while the transport runs; false when the queue is only parked on this item. */
    val playing: Boolean,
    /** The seek clock, for the current row's progress line. */
    val position: StateFlow<Long>
)

/**
 * The separator between two row states. Read once and spoken by [rowState] below, so the key
 * reaches the user as a state description rather than as a drawn label.
 */
private val rowStateLabel = R.string.a11y_row_state

/**
 * The row's own report of its state, for a screen reader. The chips on the cover are silenced (they
 * would otherwise be read twice), so playback and membership are announced by the row that carries
 * them. Membership comes second: the playing row is the louder fact, and "Playing, Saved" is the
 * order a listener needs.
 */
@Composable
fun Modifier.rowState(audio: RowAudio?, saved: SavedBadge?): Modifier {
    if (audio == null && saved == null) return this
    val playback = audio?.let {
        stringResource(if (it.playing) R.string.playback_playing else R.string.playback_paused)
    }
    val membership = saved?.let { stringResource(it.label) }
    val label = when {
        playback != null && membership != null -> stringResource(
            rowStateLabel,
            playback,
            membership
        )

        else -> playback ?: membership.orEmpty()
    }
    return semantics { stateDescription = label }
}

/** A surface with playback state but no membership of its own, such as a podcast card. */
@Composable
fun Modifier.playbackState(audio: RowAudio?): Modifier = rowState(audio, saved = null)

/** The chip's node, so a test can tell a marked collection from an unmarked one. */
internal const val ROW_CHIP_TAG = "rowChip"

/**
 * The marker a collection row carries: the explicit badge's dark chip, with three bars instead of
 * a letter.
 *
 * It is drawn rather than iconed because Sidekit has no equaliser glyph; the bars are the same
 * idea as [PlayingBars] on the Now Playing tile, held still. It takes [MediaRowMetrics.badgeSize],
 * so the marker is two-fifths of the cover wide rather than a speck on it. The cover's lower-left
 * corner is its alone: the explicit marker moved to the row's info line, and a track row carries
 * the progress line rather than this chip, so no second badge competes for the corner. Only its
 * top-right corner is rounded — the one facing the artwork's center — while its lower-left corner
 * stays square for the cover's clip, so the chip ends on the artwork's own arc. Silenced for a
 * screen reader: the row it sits on says "Playing" in its own state
 * description, and a chip that announced itself too would be read twice.
 */
@Composable
fun PlaybackChip(size: Dp, modifier: Modifier = Modifier) {
    val color = SidekitTheme.colors.light
    Box(
        modifier
            .size(size)
            .clip(rowBadgeShape(size, BadgeCorner.LowerLeft))
            .background(SidekitTheme.colors.surfaceA1.copy(alpha = 0.82f))
            .testTag(ROW_CHIP_TAG)
            .clearAndSetSemantics { }
            .drawBehind {
                // Three bars in a 2:3:2.4 rhythm, the tallest in the middle: a level meter read at
                // a glance. Fractions of the chip, so both row sizes share one drawing.
                val barWidth = this.size.minDimension * 0.115f
                val gap = barWidth * 0.62f
                val total = barWidth * 3 + gap * 2
                val left = (this.size.width - total) / 2f
                val heights = floatArrayOf(0.37f, 0.55f, 0.44f)
                val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
                val bottom = this.size.height * 0.5f + this.size.height * 0.28f
                heights.forEachIndexed { index, fraction ->
                    val height = this.size.height * fraction
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left + index * (barWidth + gap), bottom - height),
                        size = Size(barWidth, height),
                        cornerRadius = radius
                    )
                }
            }
    )
}

/** The progress line's node, and its fill's, so a test can tell "not started yet" from "not there". */
internal const val ROW_PROGRESS_TAG = "rowProgress"
internal const val ROW_PROGRESS_FILL_TAG = "rowProgressFill"

/**
 * The line's thickness while the audio plays, and the depth the tile's corner arc has to clear to
 * swallow its ends. One step above [RowProgressHeight]: the playing row is the one live line on the
 * list, and the extra 1 dp still leaves 5 dp of air under the 80 dp artwork. The line is drawn over
 * the row's own lower inset, so this does not move the content or the row's pitch.
 *
 * A podcast resume point also uses this height: it is a played episode, so it should read at the
 * weight of the active row rather than as a thinner second class of line.
 */
internal val RowProgressActiveHeight = 5.dp

/** The line's thickness when it marks a paused track. */
internal val RowProgressHeight = 4.dp

/** How much of the line has to be inside the tile at its first visible column. */
private val RowProgressVisibleDepth = 1.dp

/**
 * How far inside the tile's edge a line of [height] starts: the point where the bottom corner's
 * [ItemCornerRadius] arc has climbed all but [RowProgressVisibleDepth] of the line.
 *
 * The first version of this used the arc's crossing at the line's **top** edge. At that inset the
 * line's first column has zero visible height, so the bar appeared a few dp later, creeping out
 * from under the corner. Using the crossing one pixel below the top gives the first column a real
 * pixel of the line: the bar starts where it is first visible, not where its outline would be.
 *
 * The arc is the full radius wide across the row's height, but the line only occupies the bottom
 * few dp, so the arc has already moved this far in by the time it reaches this height. Derived in
 * dp, not px: dp-to-px is linear, so the same number holds at every density. Rounded up so the
 * first pixel is guaranteed rather than rounded away.
 */
internal fun rowProgressInset(height: Dp): Dp {
    val radius = ItemCornerRadius.value
    val visibleTop = (height - RowProgressVisibleDepth).value.coerceAtLeast(0f)
    return ceil(radius - sqrt(2f * radius * visibleTop - visibleTop * visibleTop)).dp
}

/**
 * The current row's own lower edge, from 0 to [durationMs]: how far the audio has come, read in
 * the row instead of on Now Playing.
 *
 * This is the same language as a podcast row's resume line (four dp, muted track, accent fill,
 * part of the row and not a control). While it plays it takes [RowProgressActiveHeight], one dp
 * above the paused and resume line: enough to read as the live row without reaching the artwork.
 * It is the only thing on a list that subscribes to the seek clock, and it recomposes alone.
 *
 * The line runs wider than the flat part of the lower edge and lets the tile's own rounding swallow
 * its ends: inset by [rowProgressInset] at both ends, each square end sits just past the point where
 * the corner arc has left its first visible pixel, so the curve hides the hard corner and the fill
 * appears from the very first pixel. Inset by the whole [ItemCornerRadius] instead, the ends landed
 * in the flat stretch and their hard corners read as cut off; drawn full-bleed, the line was hidden
 * for the first and last seconds of a track.
 *
 * The track is drawn from the first frame rather than only once there is something to fill: this is
 * the row's one mark, so a row playing from the top still has to look different from its
 * neighbours. An item that reports no duration has nothing to measure and draws nothing.
 */
@Composable
fun RowPlaybackLine(audio: RowAudio, durationMs: Long, modifier: Modifier = Modifier) {
    // Subscribed before the guard below: a line composed while the clock still reads zero has to
    // hear the first tick, and only a reader of the state is recomposed when it arrives.
    val position by audio.position.collectAsStateWithLifecycle()
    if (durationMs <= 0L) return
    val fraction = (position.toFloat() / durationMs).coerceIn(0f, 1f)
    ProgressLine(
        fraction,
        if (audio.playing) SidekitTheme.colors.emphasisA1 else SidekitTheme.colors.surfaceA6,
        modifier,
        height = if (audio.playing) RowProgressActiveHeight else RowProgressHeight
    )
}

/**
 * The line itself, shared by everything that draws one along a row's lower edge: the item playing
 * now and a podcast episode's resume point. Both sit under the same [ItemCornerRadius] tile, so
 * both derive their inset from their own height and let the corner arc swallow their ends.
 */
@Composable
internal fun ProgressLine(
    fraction: Float,
    fillColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = RowProgressHeight
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            // One pixel of the line is already inside the arc at this inset, so the first visible
            // column is the first column of the bar rather than a hidden sliver.
            .padding(horizontal = rowProgressInset(height))
            .testTag(ROW_PROGRESS_TAG)
    ) {
        Box(Modifier.fillMaxSize().background(SidekitTheme.colors.surfaceA5))
        if (fraction > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .testTag(ROW_PROGRESS_FILL_TAG)
                    .background(fillColor)
            )
        }
    }
}
