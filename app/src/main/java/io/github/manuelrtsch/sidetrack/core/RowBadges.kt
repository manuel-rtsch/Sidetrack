package io.github.manuelrtsch.sidetrack.core

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track

/** The saved/followed chip's test tag: the one way a test can find a silenced decorative badge. */
internal const val SAVED_BADGE_TAG = "savedBadge"

/** A glyph takes this much of its chip, so the mark reads as the corner's badge, not its fill. */
private const val BADGE_GLYPH_FRACTION = 0.6f

/**
 * A row's membership fact, as the chip draws it: the glyph, and the word the row's state
 * description adds. Null wherever the page already answers the question — the library's saved
 * categories do — so the mark stays information rather than decoration.
 */
@Immutable
data class SavedBadge(val glyph: SidekitIcon, @StringRes val label: Int)

/**
 * The words a saved row and a followed row speak. Read once here because the chip is silenced and
 * the row says them later: the key travels in [SavedBadge] and only reaches the user through the
 * row's state description.
 */
private val savedLabel = R.string.a11y_saved
private val followingLabel = R.string.a11y_following

/**
 * The membership a result wears: a saved track's heart, a saved album/playlist/show's bookmark, a
 * followed artist's figure. Read from the same sets the gutter's Save/Follow toggle writes, so the
 * chip cannot disagree with the action beside it.
 */
internal fun savedBadge(item: Any, saved: SavedUiState): SavedBadge? = when (item) {
    is Track -> if (item.key.encode() in saved.savedTrackIds) {
        SavedBadge(SidekitIcon.FavoriteFill, savedLabel)
    } else {
        null
    }

    // Following is its own vocabulary: an artist is not "saved", and the word a screen reader
    // hears is the one the artist page's Follow tile uses.
    is Artist -> if (item.key.encode() in saved.followedArtistIds) {
        SavedBadge(SidekitIcon.ArtistFill, followingLabel)
    } else {
        null
    }

    is Album -> savedCollectionBadge(item.key, saved)

    is Playlist -> savedCollectionBadge(item.key, saved)

    is Show -> savedCollectionBadge(item.key, saved)

    else -> null
}

private fun savedCollectionBadge(key: MediaKey, saved: SavedUiState): SavedBadge? =
    if (key.encode() in
        saved.savedCollectionKeys
    ) {
        SavedBadge(SidekitIcon.BookmarkFill, savedLabel)
    } else {
        null
    }

/**
 * The dark chip every row marker shares: the explicit letter, the playing bars, the saved glyph.
 *
 * [corner] is the cover corner the chip occupies: its outline rounds only the corner facing the
 * artwork's center and leaves the occupied corner square for the cover's clip;
 * [BadgeCorner.None] is the badge that stands in the info line. [label] is spoken
 * when the chip is the only place the fact appears (the explicit marker); the saved chip passes
 * null, because the row's state description says it and the chip would otherwise be read twice.
 */
@Composable
internal fun RowBadge(
    size: Dp,
    corner: BadgeCorner = BadgeCorner.None,
    label: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier
            .size(size)
            .clip(rowBadgeShape(size, corner))
            .background(SidekitTheme.colors.surfaceA1.copy(alpha = 0.82f))
            .clearAndSetSemantics { if (label != null) contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/** The saved/followed mark: a glyph in the shared dark chip, silenced because the row speaks it. */
@Composable
internal fun SavedBadgeChip(
    size: Dp,
    badge: SavedBadge,
    corner: BadgeCorner,
    modifier: Modifier = Modifier
) {
    Box(modifier.testTag(SAVED_BADGE_TAG)) {
        RowBadge(size, corner) {
            SidekitIconImage(
                badge.glyph,
                size = size * BADGE_GLYPH_FRACTION,
                tint = SidekitTheme.colors.light,
                contentDescription = null
            )
        }
    }
}
