package io.github.manuelrtsch.sidetrack.playback

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.search

/** A non-focusable label that makes the tail and shuffle state visible at a glance. */
@Composable
internal fun QueueSectionHeader(count: Int, shuffled: Boolean, modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    val label = buildString {
        append(resources.getQuantityString(R.plurals.queue_up_next_tracks, count, count))
        if (shuffled && count > 1) append(resources.getString(R.string.queue_shuffled))
    }
    // Same heading as Home, Library, search and album/playlist sections: uppercase, small, muted.
    SectionLabel(label, modifier.fillMaxWidth())
}
