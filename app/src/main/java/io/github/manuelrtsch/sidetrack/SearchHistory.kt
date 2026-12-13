package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.components.SidekitCompactItem
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.ui.SidekitSwipeRow
import io.github.manuelrtsch.sidetrack.ui.SwipeRevealGroup

/** How many search terms the screen keeps. Long enough to cover a session, short enough to scan. */
const val SEARCH_HISTORY_LIMIT = 16

/**
 * Puts [query] at the head of [existing], newest first.
 *
 * A repeat is moved to the top rather than added twice, and the match ignores case so "Night"
 * after "night" does not become two rows that read the same. A term shorter than the two letters
 * a search needs is not history: it would be a row that cannot do anything.
 */
internal fun updatedSearchHistory(
    existing: List<String>,
    query: String,
    limit: Int = SEARCH_HISTORY_LIMIT
): List<String> {
    val term = query.trim()
    if (term.length < 2) return existing
    return (listOf(term) + existing.filterNot { it.equals(term, ignoreCase = true) })
        .take(limit.coerceAtLeast(1))
}

/** Drops [query] from a history; an absent term leaves the list unchanged. */
internal fun removedSearchHistory(existing: List<String>, query: String): List<String> =
    existing.filterNot {
        it ==
            query
    }

/**
 * The line under "Search in" while there is no history to show, or null when there is nothing to
 * say. With the on-screen keyboard up the hint would sit under the IME, cut in half: the body is
 * only as tall as the keyboard leaves it. A keypad never puts the keyboard over the page.
 */
internal fun searchHint(typed: String, keyboardVisible: Boolean): UiText? = when {
    keyboardVisible -> null
    typed.isBlank() -> UiText.of(R.string.search_hint_minimum)
    typed.trim().length < 2 -> UiText.of(R.string.search_hint_keep_typing)
    else -> UiText.of(R.string.search_hint_done)
}

/**
 * One remembered term: tap to search it again, swipe (or focus with the keypad) to reveal Remove.
 * The SDK's compact item on the SDK's swipe row, so it behaves like every other removable row.
 */
@Composable
internal fun SearchHistoryRow(
    term: String,
    group: SwipeRevealGroup,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onRemove: () -> Unit
) {
    SidekitSwipeRow(
        key = "history:$term",
        group = group,
        modifier = modifier,
        onDelete = onRemove,
        deleteLabel = LocalContext.current.resources.getString(R.string.action_remove),
        rowHeight = SidekitTheme.spacing.compactRowHeight
    ) {
        SidekitCompactItem(term, icon = SidekitIcon.Search, onClick = onOpen)
    }
}
