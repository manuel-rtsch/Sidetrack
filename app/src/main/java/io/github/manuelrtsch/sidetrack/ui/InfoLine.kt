package io.github.manuelrtsch.sidetrack.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionCredit
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.playback.formatTotalDuration

/**
 * The two halves of a page header's info line: who the page credits, and the facts about it.
 *
 * Both are plain strings because the formatting is a pure function; [collectionInfo] fills them
 * from the collection's typed metadata and the resources, and [InfoLine] lays them out. Keeping
 * the split testable is why the order — year, then item count — lives here and not in a screen.
 */
internal data class InfoLineText(val credit: String, val details: String) {
    val isBlank: Boolean get() = credit.isBlank() && details.isBlank()
}

/**
 * The facts half: the release year when there is one, how many items the page holds, then how long
 * they run for. Everything after the year is optional; a provider that reports no total running
 * time simply leaves the third fact out instead of shortening the line.
 */
internal fun infoDetails(year: Int, count: String?, duration: String? = null): String =
    listOfNotNull(
        year.takeIf {
            it >
                0
        }?.toString(),
        count,
        duration
    ).joinToString(" · ")

/**
 * The header facts for any collection page. One order and one vocabulary for albums, playlists,
 * shows and stations: the credit, then the year, then the count that fits the kind. A generated
 * station names its seed instead of an owner, and a provider payload from before the typed fields
 * falls back to its prose rather than leaving the line empty.
 */
@Composable
internal fun collectionInfo(collection: Collection): InfoLineText {
    val resources = LocalContext.current.resources
    val credit = when {
        collection.credit.isBlank() -> ""

        collection.creditKind == CollectionCredit.Seed ->
            resources.getString(R.string.info_based_on, collection.credit)

        else -> collection.credit
    }
    val count = when {
        collection.totalItems <= 0 -> null

        collection.type == CollectionType.Show ->
            resources.getQuantityString(
                R.plurals.info_episodes,
                collection.totalItems,
                collection.totalItems
            )

        else -> resources.getQuantityString(
            R.plurals.info_tracks,
            collection.totalItems,
            collection.totalItems
        )
    }
    // Only a provider's own figure reaches the line: a sum over the loaded rows would name one page
    // and read as the whole playlist, and a single track's few seconds is not worth a third fact.
    val duration = collection.totalDurationMs
        ?.takeIf { it >= 60_000 }
        ?.let(::formatTotalDuration)
    val details = infoDetails(collection.year, count, duration)
    return if (credit.isBlank() && details.isBlank()) {
        InfoLineText(collection.subtitle, "")
    } else {
        InfoLineText(credit, details)
    }
}

/**
 * Whether the credit and the facts share one line. Both are measured at their intrinsic width, so
 * the row switches to two lines before the credit would have to ellipsise; [trailing] is the gap
 * and, when the line is a link, the arrow's slot.
 */
internal fun infoLineStacks(
    creditWidth: Int,
    detailsWidth: Int,
    availableWidth: Int,
    trailing: Int
): Boolean =
    creditWidth > 0 && detailsWidth > 0 && creditWidth + detailsWidth + trailing > availableWidth

/**
 * How far the labels stay from the line's own edge. The focus ring is drawn on that edge, 5 dp
 * inwards, so the inset clears the ring and leaves a small gap before the first glyph; without
 * it the credit starts under the ring and, with the rounded corners, collides with it.
 */
private val InfoLineInset = 16.dp

/** How much room the gap and the link arrow keep from the two labels. */
private val InfoLineGap = 8.dp

/**
 * Breathing room above and below. The line is a short strip between the tiles and the rows, and
 * the old 4 dp made it read as if it touched both.
 */
private val InfoLineVertical = 8.dp

/** The arrow's cropped width plus its start gap, rounded up for the stack decision. */
private val InfoLineArrowSlot = 18.dp

/**
 * How far a credit's mark drops below the row's centre. Centring lines up layout boxes, and a glyph
 * like the magnifier sits high in its box (the handle fills the bottom right), so beside lowercase
 * text its lens reads a few dp above the word's optical centre. The drop corrects the mark only: the
 * labels keep the baseline every other line puts them on.
 */
private val InfoLineMarkDrop = 4.dp

/**
 * The line under a page's tiles: the credit on the left, the facts right-aligned, and the link
 * arrow while the line holds the focus that presses it. The arrow marks the stop the keypad is on
 * and nothing else, so an unfocused line keeps its room for the labels instead of reserving a slot
 * for a glyph nobody can press yet. When both do not fit side by side, the line becomes two
 * columns: the credit and facts stack left-aligned, and the focused line's arrow sits right,
 * centred on both.
 *
 * [creditLeading] draws inside the credit's own row, before its text and centred on it vertically:
 * a mark that belongs to the credit reads with it, not across both rows. The mark's width joins
 * the credit's measured width, so the stack decision accounts for it.
 *
 * [focusStop] says whether the line may take keypad focus. A clickable line still opens on tap
 * when it is false, but focus search leaves it alone until the page is live; without [onClick] it
 * adds a plain [focusable] stop with the same ring the clickable line wears.
 *
 * The whole line is the link target when [onClick] is set, which is what makes the album's artist
 * a full-width D-pad stop instead of a small text span. The link carries the clip's corner radius
 * as its focus-ring radius (see [rememberShapeIndication]): the theme's default ring is the 36 dp
 * item pill, which on the short two-row layout clamps to a stadium and never meets the corners
 * of the compact clip.
 */
@Composable
internal fun InfoLine(
    text: InfoLineText,
    modifier: Modifier = Modifier,
    /** Force the two-row layout even when both halves would fit side by side. */
    stacked: Boolean = false,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    focusStop: Boolean = onClick != null,
    creditLeading: (@Composable () -> Unit)? = null
) {
    if (text.isBlank) return
    val shape = RoundedCornerShape(CompactCorner)
    val interactionSource = remember { MutableInteractionSource() }
    val indication = rememberShapeIndication(shape)
    val creditStyle = SidekitTheme.typography.bodySmall
    val detailsStyle = SidekitTheme.typography.label
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Both branches feed this source, so the arrow follows the keypad's focus and not the touch.
    val focused by interactionSource.collectIsFocusedAsState()
    val showArrow = onClick != null && focused
    val trailing = with(density) {
        (
            if (text.credit.isNotBlank() &&
                text.details.isNotBlank()
            ) {
                InfoLineGap
            } else {
                0.dp
            }
            ).roundToPx() +
            (if (showArrow) InfoLineArrowSlot else 0.dp).roundToPx()
    }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                when {
                    onClick != null ->
                        Modifier
                            .focusProperties { canFocus = focusStop }
                            .clickable(
                                interactionSource = interactionSource,
                                indication = indication,
                                onClickLabel = onClickLabel,
                                role = Role.Button,
                                onClick = onClick
                            )

                    focusStop ->
                        Modifier
                            // One node for readers, like the clickable version above: clickable
                            // merges its descendants, a plain focusable leaves them unmerged.
                            .semantics(mergeDescendants = true) {}
                            .indication(interactionSource, indication)
                            .focusable(interactionSource = interactionSource)

                    else -> Modifier
                }
            )
            .padding(horizontal = InfoLineInset, vertical = InfoLineVertical)
    ) {
        val creditWidth = if (text.credit.isNotBlank()) {
            measurer.measure(
                text.credit,
                style = creditStyle,
                maxLines = 1,
                softWrap = false
            ).size.width
        } else {
            0
        }
        val detailsWidth = if (text.details.isNotBlank()) {
            measurer.measure(
                text.details,
                style = detailsStyle,
                maxLines = 1,
                softWrap = false
            ).size.width
        } else {
            0
        }
        val stacked = stacked ||
            (
                constraints.hasBoundedWidth &&
                    infoLineStacks(creditWidth, detailsWidth, constraints.maxWidth, trailing)
                )
        if (stacked) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.5.dp)) {
                    if (creditLeading == null) {
                        SidekitText(text.credit, style = creditStyle, maxLines = 1)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.offset(y = InfoLineMarkDrop)) { creditLeading() }
                            SidekitText(text.credit, style = creditStyle, maxLines = 1)
                        }
                    }
                    SidekitText(
                        text.details,
                        style = detailsStyle,
                        color = SidekitTheme.colors.surfaceA6,
                        maxLines = 1
                    )
                }
                if (showArrow) {
                    LinkArrow(Modifier.padding(start = 8.dp))
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (text.credit.isNotBlank()) {
                    if (creditLeading == null) {
                        SidekitText(
                            text.credit,
                            Modifier.weight(1f),
                            style = creditStyle,
                            maxLines = 1
                        )
                    } else {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.offset(y = InfoLineMarkDrop)) { creditLeading() }
                            SidekitText(
                                text.credit,
                                Modifier.weight(1f, fill = false),
                                style = creditStyle,
                                maxLines = 1
                            )
                        }
                    }
                    if (text.details.isNotBlank()) Spacer(Modifier.width(InfoLineGap))
                }
                if (text.details.isNotBlank()) {
                    SidekitText(
                        text.details,
                        if (text.credit.isBlank()) Modifier.weight(1f) else Modifier,
                        style = detailsStyle,
                        color = SidekitTheme.colors.surfaceA6,
                        maxLines = 1,
                        textAlign = TextAlign.End
                    )
                }
                if (showArrow) {
                    LinkArrow(Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
