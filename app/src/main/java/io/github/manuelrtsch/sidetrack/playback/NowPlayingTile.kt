package io.github.manuelrtsch.sidetrack.playback

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimationRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.LocalActionBarHeight
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.SidekitTile
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.design.theme.contentColorFor
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.RepeatMode
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.Cover
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.artworkShapeFor
import io.github.manuelrtsch.sidetrack.core.asString
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.rememberMediaRowMetrics
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.ui.VinylSpinner
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.flow.StateFlow

/**
 * The tile band on Home keeps the 104 dp `SidekitTheme.spacing.itemHeight` it shares with
 * [SidekitItemRow], so it also keeps the 12 dp inset and the 24 dp corner that go with that height.
 * Media rows below it are 100 dp with a 10 dp inset ([rememberMediaRowMetrics]); the band is a
 * deliberate heavier element, not a fifth row, which is why it does not follow them even though its
 * cover happens to be the same 80 dp.
 */
private val TileArtworkSize = 80.dp
private val TileContentInset = 12.dp

@Composable
fun NowPlayingTile(
    current: MediaItem?,
    transport: Transport,
    sleepTimer: StateFlow<SleepTimerState>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = SidekitTheme.colors
    val resources = LocalContext.current.resources
    SidekitTile(
        modifier,
        onClick = onClick,
        onClickLabel = resources.getString(R.string.now_playing)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TileContentInset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            if (current == null) {
                Box(
                    Modifier.size(
                        TileArtworkSize
                    ).clip(artworkShapeFor(TileContentInset)).background(colors.surfaceA2),
                    contentAlignment = Alignment.Center
                ) {
                    SidekitIconImage(SidekitIcon.MusicNote2, size = 36.dp)
                }
            } else {
                Cover(
                    current.artRes,
                    Modifier.size(TileArtworkSize),
                    shape = artworkShapeFor(TileContentInset),
                    artUrl = current.artUrl,
                    requestSquare = TileArtworkSize
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                // The overline carries the state, so the title keeps the full width and never
                // competes with a trailing label.
                NowPlayingOverline(hasCurrent = current != null, transport, sleepTimer)
                SidekitText(
                    current?.title ?: resources.getString(R.string.tile_pick_track),
                    style = SidekitTheme.typography.bodySmall,
                    maxLines = 2
                )
            }
        }
    }
}

/**
 * The tile's eyebrow: the play/pause glyph and the one line of state text.
 *
 * A failure says why, in the same one line: the message on [Transport.Failed] is the copy the
 * notice bar would have shown, and it is short by construction (`docs/dev/copy.md`).
 *
 * The sleep timer is collected here rather than in [NowPlayingTile] so its once-a-minute countdown
 * only recomposes this row: the artwork and title stay put while the timer ticks. It also takes
 * only whether there is a current item, not the item itself, so changing track does not rebuild
 * the eyebrow when its own state is unchanged. [Transport.Playing] deliberately has no motion and
 * no glyph of its own; a permanent record turn here would keep the resting Home screen redrawing
 * every frame and would read as loading rather than listening.
 */
@Composable
private fun NowPlayingOverline(
    hasCurrent: Boolean,
    transport: Transport,
    sleepTimer: StateFlow<SleepTimerState>
) {
    val colors = SidekitTheme.colors
    val resources = LocalContext.current.resources
    val timer by sleepTimer.collectAsStateWithLifecycle()
    val timerLabel = timer.tileText()?.asString()
    // One overline slot, ranked: the sleep timer's outcome explains the pause, a frozen or live
    // timer replaces the playing label, and the icon beside the text carries playback state so the
    // text itself can stay inside the tile's one-line budget.
    //
    // Buffering is still a start in the user's terms: the source is being fetched and no audio is
    // running, so it keeps the same arc and the same label as Starting. Playing is the only phase
    // with nothing to wait for, and the static label is enough there.
    val starting = transport == Transport.Starting || transport == Transport.Buffering
    val paused = hasCurrent && (transport == Transport.Paused || transport == Transport.Idle)
    val overlineIcon: SidekitIcon?
    val overlineLabel: String
    when {
        !hasCurrent -> {
            overlineIcon = null
            overlineLabel = resources.getString(R.string.state_nothing_playing)
        }

        // The source is still resolving, so there is no pause to offer and nothing is playing
        // yet: the record's arc says "working" where a play or pause icon would lie.
        starting -> {
            overlineIcon = null
            overlineLabel = resources.getString(R.string.state_starting)
        }

        // A start that ended without audio must not fall back to "PAUSED": nothing was paused.
        // The reason is what makes the label useful: "couldn't play" cannot tell a missing
        // connection from an account that cannot stream, and a screenshot of the old label left
        // the field reports unreadable. One line, so the reason is kept short at the source.
        transport is Transport.Failed -> {
            overlineIcon = null
            overlineLabel = transport.message.asString()
        }

        timer == SleepTimerState.Finished && timerLabel != null -> {
            overlineIcon = SidekitIcon.Bedtime
            overlineLabel = timerLabel
        }

        paused && timerLabel != null -> {
            // Same label as a playing end-of-track timer; only the icon differs.
            overlineIcon = SidekitIcon.Pause
            overlineLabel = timerLabel
        }

        paused -> {
            overlineIcon = SidekitIcon.Pause
            overlineLabel = resources.getString(R.string.playback_paused)
        }

        timerLabel != null -> {
            overlineIcon = SidekitIcon.Bedtime
            overlineLabel = timerLabel
        }

        else -> {
            overlineIcon = null
            overlineLabel = resources.getString(R.string.now_playing)
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (starting) {
            VinylSpinner(
                describeAs = resources.getString(R.string.a11y_starting_playback),
                diameter = 24.dp,
                color = colors.surfaceA6
            )
        } else {
            overlineIcon?.let {
                SidekitIconImage(it, size = 24.dp, tint = colors.surfaceA6)
            }
        }
        SidekitText(
            // The eyebrow is uppercase by style, not by data: the resource holds the sentence the
            // reader would say, and this is the one place that shouts it.
            overlineLabel.uppercase(),
            style = SidekitTheme.typography.small,
            color = colors.surfaceA6,
            maxLines = 1
        )
    }
}

/**
 * The transient "now playing" confirmation: it replaces the action bar for a few seconds, then
 * the normal actions return; tap opens Now Playing, the square X dismisses. The Options key is
 * deliberately not a dismiss — Sidekit's `ChromeState.toggleOptions()` owns it.
 */
fun nowPlayingNoticeActions(
    item: MediaItem,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    resources: android.content.res.Resources
): List<SideAction> = listOf(
    SideAction(
        key = "nowPlayingNotice:${item.id}",
        // The title is drawn inside the art ([NowPlayingNoticeContent]) rather than as the bar's
        // label: Sidekit centres art and label as a pair, which would leave a short title's cover
        // floating. No trailing arrow: the accent surface, dismiss square and description already say it opens Now Playing.
        tone = ActionTone.Primary,
        motion = ActionMotion.Up,
        contentDescription = resources.getString(
            R.string.a11y_now_playing_notice_description,
            item.title
        ),
        artKey = item.id,
        art = { NowPlayingNoticeContent(item) },
        onClick = onOpen
    ),
    SideAction.square(
        key = "nowPlayingNoticeDismiss",
        icon = SidekitIcon.Close,
        contentDescription = resources.getString(R.string.a11y_dismiss_now_playing_notice),
        onClick = onDismiss,
        tone = ActionTone.Muted,
        motion = ActionMotion.Up
    )
)

/** The notice's cover: 64 dp, so the compact 100 dp bar leaves 18 dp above and below. */
private val NoticeArtSize = 64.dp

/** Space between the cover and the title. */
private val NoticeGap = 10.dp

/** The Sidephone's logical bar width: the 480 dp panel minus the 10 dp page padding on either side. */
private val NoticeBarWidth = 460.dp

/** Sidekit measures action content against the slot minus this edge margin, then centres it. */
private val NoticeSlotEdge = 8.dp

/** Sidekit's gap between the notice and the close square. */
private val NoticeButtonGap = 10.dp

/**
 * A circle: at an 18 dp inset its curve follows the pill's rounded end, so the gap stays even from
 * the left cap round to the top and bottom edges. A rounded square would pinch at the corners.
 */
private val NoticeArtShape = RoundedCornerShape(NoticeArtSize / 2)

/**
 * The notice's whole row: the title is drawn here rather than as Sidekit's `label`, which would
 * centre art and label as a pair and leave a short title's cover floating; padding keeps the cover
 * an equal distance from all three sides. The type stays Sidekit's 36 sp / 30 sp rule for the bar.
 */
@Composable
private fun NowPlayingNoticeContent(item: MediaItem) {
    val colors = SidekitTheme.colors
    val foreground = colors.contentColorFor(ActionTone.Primary.color(colors))
    val typography = SidekitTheme.typography
    val spacing = SidekitTheme.spacing
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    // Half the bar's spare height is the only margin the cover can keep on all three sides.
    val margin = ((LocalActionBarHeight.current - NoticeArtSize) / 2).coerceAtLeast(0.dp)
    // Sidekit's slot minus its edge margin, then the cover, its gap and an equal margin on the right.
    val contentWidth =
        NoticeBarWidth - LocalActionBarHeight.current - NoticeButtonGap - NoticeSlotEdge * 2
    val inset = (margin - NoticeSlotEdge).coerceAtLeast(0.dp)
    val textWidth = contentWidth - inset * 2 - NoticeArtSize - NoticeGap
    val style = remember(item.title, textWidth, typography, density) {
        val oneRow = measurer.measure(
            text = item.title,
            style = typography.body,
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
            constraints = Constraints(maxWidth = with(density) { textWidth.roundToPx() })
        ).lineCount <= 1
        if (oneRow) {
            typography.body
        } else {
            typography.label.copy(
                lineHeight =
                    typography.label.fontSize * 1.15f
            )
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = inset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NoticeGap)
    ) {
        Box(Modifier.size(NoticeArtSize)) {
            Cover(
                item.artRes,
                Modifier.fillMaxSize(),
                shape = NoticeArtShape,
                artUrl = item.artUrl,
                // The size is known: skip RemoteArtworkImage's BoxWithConstraints subcomposition and
                // ask the loader for exactly this square instead of whatever it would measure.
                requestSquare = NoticeArtSize
            )
            PlayingBars(
                Modifier
                    .align(Alignment.BottomEnd)
                    // Bleeds just past the cover's bottom-right corner, over the button surface.
                    .offset(x = 4.dp, y = 4.dp)
                    .size(32.dp)
            )
        }
        SidekitText(
            item.title,
            modifier = Modifier.weight(1f).semantics { text = AnnotatedString(item.title) },
            style = style,
            color = foreground,
            maxLines = 2
        )
    }
}

/** One cycle of the equaliser: line up with the sine's period so the repeat does not jump. */
private const val BAR_CYCLE_MS = 1_100

/** Tallest bar, as a fraction of the circle. */
private const val BAR_HEIGHT = 0.52f

/** How far each bar trails the one before it, in cycles. */
private const val BAR_PHASE_STEP = 0.3f

private val BarPeaks = floatArrayOf(0.45f, 1f, 0.65f)
private val BarScrim = Color.Black.copy(alpha = 0.6f)
private val TwoPi = 2f * PI.toFloat()

/**
 * Three bars over the artwork, so the confirmation reads as playing rather than paused. A single
 * animation phase read in the draw lambda, shifted per bar, keeps one snapshot write per frame
 * instead of three clocks; the sine's period matches the repeat, so the cycle wraps invisibly.
 */
@Composable
private fun PlayingBars(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "nowPlayingBars")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = BAR_CYCLE_MS, easing = LinearEasing),
            repeatMode = AnimationRepeatMode.Restart
        ),
        label = "barPhase"
    )
    Canvas(modifier) {
        drawCircle(BarScrim, radius = size.minDimension / 2f)
        val barWidth = size.width * 0.15f
        val gap = size.width * 0.09f
        val total = barWidth * BarPeaks.size + gap * (BarPeaks.size - 1)
        val startX = (size.width - total) / 2f
        val bottom = size.height * 0.72f
        BarPeaks.forEachIndexed { index, peak ->
            // 0.35..1 keeps every bar visible at the bottom of the wave, so the row reads as a
            // meter rather than three blinking ticks.
            val wave = 0.5f + 0.5f * sin(TwoPi * (phase + index * BAR_PHASE_STEP))
            val height = size.height * BAR_HEIGHT * peak * (0.35f + 0.65f * wave)
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(startX + index * (barWidth + gap), bottom - height),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f)
            )
        }
    }
}
