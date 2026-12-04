package io.github.manuelrtsch.sidetrack.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionCredit
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.R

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

/** The facts half: the release year when there is one, then how many items the page holds. */
internal fun infoDetails(year: Int, count: String?): String = listOfNotNull(year.takeIf { it > 0 }?.toString(), count).joinToString(" · ")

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
            resources.getQuantityString(R.plurals.info_episodes, collection.totalItems, collection.totalItems)

        else -> resources.getQuantityString(R.plurals.info_tracks, collection.totalItems, collection.totalItems)
    }
    val details = infoDetails(collection.year, count)
    return if (credit.isBlank() && details.isBlank()) {
        InfoLineText(collection.subtitle, "")
    } else {
        InfoLineText(credit, details)
    }
}

/**
 * The single line under a page's tiles: the credit on the left, the facts right-aligned, and the
 * link arrow only when the line opens something. Every collection page uses this, so an album, a
 * playlist, a show and a station cannot drift apart in type, colour or ordering again.
 *
 * The whole line is the link target when [onClick] is set, which is what makes the album's artist
 * a full-width D-pad stop instead of a small text span.
 */
@Composable
internal fun InfoLine(
    text: InfoLineText,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null
) {
    if (text.isBlank) return
    Row(
        modifier
            .fillMaxWidth()
            .clip(SidekitTheme.shapes.control)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (text.credit.isNotBlank()) {
            SidekitText(
                text.credit,
                Modifier.weight(if (text.details.isBlank()) 1f else 0.42f),
                style = SidekitTheme.typography.bodySmall,
                maxLines = 1
            )
        }
        if (text.details.isNotBlank()) {
            SidekitText(
                text.details,
                Modifier.weight(if (text.credit.isBlank()) 1f else 0.58f),
                style = SidekitTheme.typography.label,
                color = SidekitTheme.colors.surfaceA6,
                maxLines = 1,
                textAlign = TextAlign.End
            )
        }
        if (onClick != null) {
            LinkArrow(Modifier.padding(start = 8.dp), size = InlineLinkArrowSize)
        }
    }
}
