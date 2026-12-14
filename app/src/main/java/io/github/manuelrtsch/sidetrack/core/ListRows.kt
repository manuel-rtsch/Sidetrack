package io.github.manuelrtsch.sidetrack.core

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.SidekitTile
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.playback.PlaybackChip
import io.github.manuelrtsch.sidetrack.playback.RowAudio
import io.github.manuelrtsch.sidetrack.playback.RowPlaybackLine
import io.github.manuelrtsch.sidetrack.playback.formatListDuration
import io.github.manuelrtsch.sidetrack.playback.playbackState
import io.github.manuelrtsch.sidetrack.playback.rowState
import io.github.manuelrtsch.sidetrack.section
import io.github.manuelrtsch.sidetrack.ui.LinkArrow
import io.github.manuelrtsch.sidetrack.ui.LinkArrowGap
import io.github.manuelrtsch.sidetrack.ui.LocalSwipeActionRevealed
import io.github.manuelrtsch.sidetrack.ui.RowSubtext
import io.github.manuelrtsch.sidetrack.ui.RowSubtextText
import io.github.manuelrtsch.sidetrack.ui.mediaRowSubtext
import io.github.manuelrtsch.sidetrack.ui.rowLinkArrowInset

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    SidekitText(
        text.uppercase(),
        // Keep the label sitting the same distance inside the row content it heads.
        modifier
            .padding(
                start = rememberMediaRowMetrics().horizontalPadding + 3.dp,
                top = 7.dp,
                bottom = 1.dp
            )
            // Uppercase and the gap above carry the section start for the eye only. Heading is what
            // a screen reader's heading gesture jumps between, and every call site is a section
            // start: recently played, top tracks, albums, up next, recent searches, categories.
            .semantics { heading() },
        style = SidekitTheme.typography.small,
        color = SidekitTheme.colors.surfaceA6
    )
}

@Composable
fun MediaRow(
    item: MediaItem,
    modifier: Modifier = Modifier,
    index: Int? = null,
    showArt: Boolean = true,
    subtext: RowSubtextText = mediaRowSubtext(item),
    trailing: String? = formatListDuration(item.durationMs),
    trailingContent: (@Composable () -> Unit)? = null,
    /**
     * Non-null marks the row as the audio that is playing now: a progress line along the row's
     * lower edge, plus "Playing" or "Paused" for a screen reader. Null leaves the row plain.
     */
    audio: RowAudio? = null,
    /**
     * Non-null marks the item as saved or followed. On a cover it is the lower-right chip; on a
     * numbered row it joins the info line. Null wherever the page already answers the question.
     */
    savedBadge: SavedBadge? = null,
    /** Non-null turns the row into a checkbox with this checked state; [onClick] toggles it. */
    checked: Boolean? = null,
    /** Spoken action for a row whose tap does more than open the item, such as the queue's current row. */
    onClickLabel: String? = null,
    onClick: () -> Unit
) {
    val colors = SidekitTheme.colors
    val metrics = rememberMediaRowMetrics()
    // A revealed side button is the thing being read: give its row the trailing space back.
    val actionRevealed = LocalSwipeActionRevealed.current
    SidekitTile(
        modifier = modifier.fillMaxWidth().height(metrics.height)
            // The chips are decoration; the row is what a screen reader reads, and neither the
            // playback nor the membership state is spoken anywhere else in a list.
            .rowState(audio, savedBadge)
            .then(
                if (checked != null) {
                    Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = {
                        onClick()
                    })
                } else {
                    Modifier
                }
            ),
        color = if (item.playable) colors.surfaceA3 else colors.surfaceA2,
        onClick = if (checked == null) onClick else null,
        onClickLabel = onClickLabel
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = metrics.horizontalPadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showArt) {
                // Clipped as one square so the badge over the artwork is trimmed by the same arc:
                // a chip drawn to the square's edges inherits the cover's corner instead of
                // squaring it back off.
                Box(Modifier.size(metrics.artworkSize).clip(metrics.artworkShape)) {
                    Cover(
                        item.artRes,
                        Modifier.fillMaxSize(),
                        shape = metrics.artworkShape,
                        artUrl = item.artUrl,
                        requestSquare = metrics.artworkSize
                    )
                    if (savedBadge != null) {
                        SavedBadgeChip(
                            metrics.badgeSize,
                            savedBadge,
                            BadgeCorner.LowerRight,
                            Modifier.align(Alignment.BottomEnd)
                        )
                    }
                }
                Spacer(Modifier.width(metrics.contentGap))
            } else if (index != null) {
                Box(Modifier.width(metrics.trackNumberWidth), contentAlignment = Alignment.Center) {
                    val number = index + 1
                    SidekitText(
                        "$number",
                        style = if (number >=
                            100
                        ) {
                            metrics.trackNumberDenseStyle
                        } else {
                            metrics.trackNumberStyle
                        },
                        color = colors.surfaceA6
                    )
                }
                Spacer(Modifier.width(metrics.contentGap))
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(metrics.textGap)
            ) {
                SidekitText(item.title, style = metrics.titleStyle, maxLines = 1)
                // Explicit is static metadata and always opens the info line; the saved mark only
                // joins it when there is no cover to carry the chip. Both are facts about the item
                // beside its artist and year, not the playback state the corners were first
                // reserved for. Before the subtext (rather than after it) keeps the line starting
                // with the markers instead of a stray "· E".
                val inlineSaved = savedBadge.takeIf { !showArt }
                if (item.explicit || inlineSaved != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(BadgeGap)
                    ) {
                        if (item.explicit) {
                            ExplicitBadge(
                                metrics.inlineBadgeSize,
                                metrics.inlineBadgeStyle
                            )
                        }
                        if (inlineSaved != null) {
                            SavedBadgeChip(metrics.inlineBadgeSize, inlineSaved, BadgeCorner.None)
                        }
                        RowSubtext(subtext, Modifier.weight(1f))
                    }
                } else {
                    RowSubtext(subtext)
                }
            }
            if (trailingContent != null) {
                Spacer(Modifier.width(metrics.trailingGap))
                trailingContent()
            } else if (trailing != null && !actionRevealed) {
                Spacer(Modifier.width(metrics.trailingGap))
                // The hour form is the widest trailing value a row ever shows, and its two words
                // fit in half that width when stacked. Only that form wraps: the minute form
                // ("75:30") is one token and stays on one line, so the column is at most two
                // short lines on the rows that need it and one line on every other.
                val stacked = trailing.isHourDuration()
                SidekitText(
                    if (stacked) trailing.replace(' ', '\n') else trailing,
                    style = metrics.trailingStyle,
                    color = colors.surfaceA6,
                    maxLines = if (stacked) 2 else 1,
                    textAlign = TextAlign.End
                )
            }
        }
        // Along the row's own lower edge, its ends tucked under the item's corner: the row already
        // has a height the list is solved for (see [MediaRowMetrics]), so the line is drawn over it
        // and the pitch does not move. The line is the row's only *playback* mark: an item row is
        // marked by the offset it is at, the way a podcast row already is. A membership chip may
        // still sit on the cover beside it, because that answers a different question.
        if (audio != null) {
            RowPlaybackLine(audio, item.durationMs, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/**
 * True for the list's hour form ("1h 40m"), the one duration that costs width on one line.
 * Keyed on the shape rather than the call site so [MediaRow] keeps wrapping if it is handed the
 * text from somewhere other than [formatListDuration].
 */
private fun String.isHourDuration(): Boolean {
    val parts = split(' ')
    return parts.size == 2 && parts[0].endsWith('h') && parts[1].endsWith('m')
}

/**
 * The gap between an info-line chip and what it opens: the chip ends where a word would, so the
 * line reads as "E · Aurora Vale" rather than as a badge parked beside a sentence.
 */
private val BadgeGap = 6.dp

/**
 * The explicit-content marker: a small dark chip that opens a row's info line. It keeps the
 * [rowBadgeShape] of a badge that stands on its own — uniform rounding, no corner left for a
 * cover to clip — and carries its own semantics so a screen reader still hears "Explicit" after
 * the title and artist are merged.
 */
@Composable
private fun ExplicitBadge(size: Dp, style: TextStyle, modifier: Modifier = Modifier) {
    val explicitLabel = stringResource(R.string.list_explicit)
    RowBadge(size, label = explicitLabel, modifier = modifier) {
        SidekitText(
            LocalContext.current.resources.getString(R.string.list_explicit_badge),
            style = style,
            color = SidekitTheme.colors.light
        )
    }
}

@Composable
fun EmptyMessage(title: String, modifier: Modifier = Modifier, hint: String? = null) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SidekitText(
            title,
            style = SidekitTheme.typography.bodySmall,
            color = SidekitTheme.colors.surfaceA6
        )
        if (hint !=
            null
        ) {
            SidekitText(
                hint,
                style = SidekitTheme.typography.caption,
                color = SidekitTheme.colors.surfaceA6
            )
        }
    }
}

@Composable
fun LibraryRow(
    @DrawableRes artRes: Int,
    title: String,
    subtext: RowSubtextText,
    modifier: Modifier = Modifier,
    artUrl: String? = null,
    /** False while a row gutter is open: the squares take the right edge from the arrow. */
    showArrow: Boolean = true,
    /**
     * Non-null marks a collection whose content is playing. A collection row has no offset of its
     * own — the position belongs to the track or episode that is playing, not to the album or
     * playlist it came from — so it gets the chip and never the progress line.
     */
    audio: RowAudio? = null,
    /** Non-null marks the collection as saved or the artist as followed; see [SavedBadge]. */
    savedBadge: SavedBadge? = null,
    /** Replaces the trailing arrow; used by lists that mark a row's state instead of opening it. */
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val colors = SidekitTheme.colors
    val metrics = rememberMediaRowMetrics()
    SidekitTile(
        modifier.fillMaxWidth().height(metrics.height).rowState(audio, savedBadge),
        color = colors.surfaceA3,
        onClick = onClick
    ) {
        Row(
            // The trailing edge is the arrow column, not the artwork inset: the chevron ends at
            // the same x as a footer's spinner. Only the arrow is that tight; the left edge keeps
            // the artwork's inset.
            Modifier.fillMaxWidth().padding(
                start = metrics.horizontalPadding,
                end = rowLinkArrowInset()
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(metrics.artworkSize).clip(metrics.artworkShape)) {
                Cover(
                    artRes,
                    Modifier.fillMaxSize(),
                    shape = metrics.artworkShape,
                    artUrl = artUrl,
                    requestSquare = metrics.artworkSize
                )
                if (audio !=
                    null
                ) {
                    PlaybackChip(metrics.badgeSize, Modifier.align(Alignment.BottomStart))
                }
                if (savedBadge != null) {
                    SavedBadgeChip(
                        metrics.badgeSize,
                        savedBadge,
                        BadgeCorner.LowerRight,
                        Modifier.align(Alignment.BottomEnd)
                    )
                }
            }
            Spacer(Modifier.width(metrics.contentGap))
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(metrics.textGap)
            ) {
                SidekitText(title, style = metrics.titleStyle, maxLines = 1)
                RowSubtext(subtext)
            }
            if (trailingContent != null) {
                Spacer(Modifier.width(metrics.contentGap))
                trailingContent()
            } else if (showArrow) {
                // The chevron is cropped to its ink, so the title only needs a stroke's worth of
                // air before it instead of a quarter-inch gap plus a transparent icon box.
                Spacer(Modifier.width(LinkArrowGap))
                LinkArrow()
            }
        }
    }
}
