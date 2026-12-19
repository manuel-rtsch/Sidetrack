package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.ignoreFailure

// The pure half of the library's reading position: which row each category was left at, saved as
// flat strings so a process restart keeps the cache. No composition state lives here beyond the
// restored map itself.

/**
 * Where a category was left: its first visible row and the row that owned the focus. The focused
 * row is stored by its row key rather than its index, so an item inserted above it does not move
 * the cursor to a stranger.
 */
internal data class CategoryViewport(val index: Int, val offset: Int, val focusedRowKey: String?)

internal fun LazyListState.captureViewport(focusedRowKey: String?): CategoryViewport =
    CategoryViewport(
        index = firstVisibleItemIndex,
        offset = firstVisibleItemScrollOffset,
        focusedRowKey = focusedRowKey
    )

/** Saves the five viewports as a flat list of strings, so a process restart keeps the cache. */
internal val CategoryViewportsSaver:
    Saver<MutableMap<LibraryFilter, CategoryViewport>, List<String>> = Saver(
        save = { viewports ->
            viewports.entries.flatMap { (filter, viewport) ->
                listOf(
                    filter.name,
                    viewport.index.toString(),
                    viewport.offset.toString(),
                    viewport.focusedRowKey.orEmpty()
                )
            }
        },
        restore = { saved ->
            mutableStateMapOf<LibraryFilter, CategoryViewport>().apply {
                saved.chunked(4).forEach { parts ->
                    if (parts.size != 4) return@forEach
                    ignoreFailure {
                        put(
                            LibraryFilter.valueOf(parts[0]),
                            CategoryViewport(
                                parts[1].toInt(),
                                parts[2].toInt(),
                                parts[3].ifEmpty {
                                    null
                                }
                            )
                        )
                    }
                }
            }
        }
    )
