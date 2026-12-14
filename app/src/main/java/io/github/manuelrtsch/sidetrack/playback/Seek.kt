package io.github.manuelrtsch.sidetrack.playback

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.formatDuration

/**
 * How tall the band between the two times has to be when it carries a control: the touch target
 * Sidekit's buttons use, so a chip there is as easy to hit as any tile.
 */
private val MiddleHeight = 48.dp

/**
 * Mirrors Music's seek row so the transport feels the same in both apps.
 *
 * [middle] is the band between the elapsed time and the duration, for the control that belongs
 * to the row rather than to the item: Now Playing's sleep timer, or the album row in the backdrop
 * layout, which has no cover tile to spend on it. It costs no screen of its own, and the row grows
 * by exactly the height a touch target needs. A tap there belongs to the slot, so the bar's own
 * tap-to-seek gesture covers the strip under the labels and nothing else.
 */
@Composable
fun Seek(
    position: State<Long>,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    buffering: Boolean = false,
    middle: (@Composable () -> Unit)? = null
) {
    val resources = LocalContext.current.resources
    val seekable = durationMs > 0
    // Seek once, on release: a seek per drag delta floods the native player and makes the bar take
    // seconds to settle on the final position.
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    // Key repeat sends KeyDown over and over; the target accumulates locally so holding left or
    // right keeps stepping instead of repeatedly seeking to the same one-step-ahead offset.
    // The offset a run of seek presses is building towards, so the labels and the knob follow the
    // fingers while the player is asked once, at the end (see SeekBundler).
    var keyTargetMs by remember { mutableStateOf<Long?>(null) }
    // Slide mode: left/right nudges the track instead of moving focus; losing focus leaves the mode.
    var sliding by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    // Reading the 5 Hz clock tick in composition would recompose the whole row and its semantics on
    // every sample; the draw lambda reads it raw so a new sample only redraws, while everything
    // composed reads a derived value that changes once a second.
    val secondMs by remember(position) { derivedStateOf { position.value / 1_000L * 1_000L } }
    val shownPositionMs = when {
        dragFraction != null -> (dragFraction!! * durationMs).toLong()
        keyTargetMs != null -> keyTargetMs!!
        else -> secondMs
    }
    val shownFraction = if (seekable) {
        (shownPositionMs.toFloat() / durationMs).coerceIn(
            0f,
            1f
        )
    } else {
        0f
    }
    val trackColor = SidekitTheme.colors.surfaceA4
    val progressColor = SidekitTheme.colors.light
    // The knob turns accent-coloured while the bar owns the keypad, so slide mode is visible.
    val knobColor = if (sliding) SidekitTheme.colors.emphasisA1 else progressColor
    // Slide mode's taller strip takes its extra height from the artwork, fine while scrubbing —
    // but never when the row carries a middle slot: there the height follows focus, and the
    // backdrop layout's title block moves with it, dragging the scrim's measured shade along.
    // With a slot the taller strip is reserved up front, so focus changes nothing below the words.
    val stripHeight = if (middle != null || sliding) 40.dp else 24.dp
    // Without a middle slot the row is the two times over the strip; with one, the strip keeps its
    // height and the labels give the slot the room a touch target needs.
    val blockHeight = when {
        middle == null -> if (sliding) 64.dp else 48.dp
        else -> MiddleHeight + stripHeight
    }
    val barInset = if (sliding) 16.dp else 0.dp
    // Times sit outside the bar's row so the track can span the whole body without making the
    // screen taller; tabular digits keep the counting label from jittering.
    val labelStyle = SidekitTheme.typography.caption
    val timeStyle = remember(labelStyle) { labelStyle.copy(fontFeatureSettings = "tnum") }
    val interaction = remember { MutableInteractionSource() }
    fun seekTo(target: Float) {
        if (seekable) onSeek((target.coerceIn(0f, 1f) * durationMs).toLong())
    }

    // Repeated presses build on the offset being built, not on a position the UI has not
    // recomposed yet, so holding a key steps steadily. Each step is offered as a seek, and the
    // driver bundles the run into the one the key stopped on.
    fun nudge(direction: Float) {
        sliding = true
        if (!seekable) return
        // The clock itself, not the second the labels were rendered with: a step builds on where
        // the track actually is, so holding the key does not drift behind it.
        val target = ((keyTargetMs ?: position.value) + direction.toLong() * 10_000L)
            .coerceIn(0L, durationMs)
        keyTargetMs = target
        onSeek(target)
    }

    fun finishKeySeek() {
        keyTargetMs = null
    }
    // Read once: the bar's state and its spoken position are the same fact.
    val positionLabel = stringResource(
        R.string.a11y_seek_position,
        formatDuration(shownPositionMs),
        formatDuration(durationMs)
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(blockHeight)
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        focusRequester.requestFocus()
                        sliding = true
                        keyTargetMs = null
                        if (seekable) dragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        if (seekable) {
                            dragFraction =
                                (change.position.x / size.width).coerceIn(0f, 1f)
                        }
                    },
                    onDragEnd = {
                        val target = dragFraction
                        dragFraction = null
                        if (target != null) seekTo(target)
                    },
                    onDragCancel = { dragFraction = null }
                )
            }
    ) {
        Box(
            // Labels sit close to the artist line while the bar keeps its distance; the lift stops
            // the times crowding the track without shrinking the artwork. A band tall enough for a
            // middle control is not lifted: that control brings its own air.
            Modifier
                .fillMaxWidth()
                .then(if (middle == null) Modifier else Modifier.height(MiddleHeight))
                .then(
                    if (middle == null) {
                        Modifier.offset {
                            IntOffset(0, if (sliding) (-8).dp.roundToPx() else (-4).dp.roundToPx())
                        }
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 10.dp)
        ) {
            // Centred with the slot when there is one: the times and the chip read as one line.
            val timeAlignment = if (middle == null) Alignment.TopStart else Alignment.CenterStart
            SidekitText(
                if (buffering) {
                    resources.getString(
                        R.string.seek_buffering
                    )
                } else {
                    formatDuration(shownPositionMs)
                },
                Modifier.align(timeAlignment),
                style = timeStyle
            )
            // Centred by the box, not by spacing a row: the two times are the same width only until
            // one of them reads "1:02:44", and the slot should not drift when that happens.
            middle?.let { slot -> Box(Modifier.align(Alignment.Center)) { slot() } }
            SidekitText(
                formatDuration(durationMs),
                Modifier.align(
                    if (middle == null) Alignment.TopEnd else Alignment.CenterEnd
                ),
                style = timeStyle
            )
        }
        // The focus ring belongs to the bar, not the labels above it. Keeping the focusable node
        // on this shorter bottom strip makes the ring hug the track and knob.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(stripHeight)
                // Tapping the strip jumps there; the label band above it belongs to the middle
                // slot, so a press on a chip never moves the track under it.
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        focusRequester.requestFocus()
                        sliding = true
                        keyTargetMs = null
                        seekTo(offset.x / size.width)
                    }
                }
                .onKeyEvent { event ->
                    when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight -> when (event.type) {
                            KeyEventType.KeyDown -> {
                                nudge(if (event.key == Key.DirectionLeft) -1f else 1f)
                                true
                            }

                            // The run of presses is over; the driver sends what it collected.
                            KeyEventType.KeyUp -> {
                                finishKeySeek()
                                true
                            }

                            else -> false
                        }

                        else -> false
                    }
                }
                .indication(interaction, LocalIndication.current)
                .focusRequester(focusRequester)
                .onFocusChanged {
                    sliding = it.isFocused
                    if (!it.isFocused) finishKeySeek()
                }
                .focusable(interactionSource = interaction)
                .semantics {
                    if (seekable) {
                        contentDescription = resources.getString(R.string.a11y_seek)
                        // A buffering bar says so in its state, not just in the label above it.
                        stateDescription = if (buffering) {
                            resources.getString(R.string.a11y_seek_buffering_state)
                        } else {
                            positionLabel
                        }
                        progressBarRangeInfo = ProgressBarRangeInfo(shownFraction, 0f..1f)
                        setProgress { target ->
                            seekTo(target)
                            true
                        }
                    }
                }
                .drawBehind {
                    // The live fraction, read here rather than in composition: dragging and
                    // stepping use their own local targets, everything else follows the clock.
                    fun fractionOf(ms: Long) = (ms.toFloat() / durationMs).coerceIn(0f, 1f)
                    val barFraction = when {
                        dragFraction != null -> dragFraction!!
                        keyTargetMs != null && seekable -> fractionOf(keyTargetMs!!)
                        seekable -> fractionOf(position.value)
                        else -> 0f
                    }
                    val h = 6.dp.toPx()
                    val knob = 9.dp.toPx()
                    // The focus ring stays full width; only the track and knob pull in while
                    // focused so they do not collide with the ring.
                    val inset = barInset.toPx()
                    val trackWidth = size.width - inset * 2
                    // Centre the track and knob in the focus strip so the ring has equal air
                    // above and below them.
                    val y = (size.height - h) / 2
                    drawRoundRect(
                        trackColor,
                        Offset(inset, y),
                        Size(trackWidth, h),
                        CornerRadius(h / 2)
                    )
                    if (barFraction > 0f) {
                        val filled = inset + trackWidth * barFraction
                        drawRoundRect(
                            progressColor,
                            Offset(inset, y),
                            Size(trackWidth * barFraction, h),
                            CornerRadius(h / 2)
                        )
                        drawCircle(knobColor, knob, Offset(filled, y + h / 2))
                    }
                }
        )
    }
}
