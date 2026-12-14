package io.github.manuelrtsch.sidetrack.ui

import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.rememberMediaRowMetrics
import io.github.manuelrtsch.sidetrack.core.search

/**
 * The second line of a media row: at most two facts, the one that matters most in this list first.
 *
 * [primary] is the row's own subject when the list needs it (an album's artist, a playlist's
 * owner); [secondary] is the fact that disambiguates it (the year, the item count). A list that
 * already names the subject — an artist's own page — drops it and promotes the next fact instead,
 * which is why the split is data and not a format string.
 */
data class RowSubtextText(val primary: String, val secondary: String = "") {
    val text: String get() = listOf(primary, secondary).filter {
        it.isNotBlank()
    }.joinToString(" · ")

    val isBlank: Boolean get() = primary.isBlank() && secondary.isBlank()
}

/**
 * Builds a row subtext from candidates in priority order. Blank candidates are skipped and only
 * the first two survive, so every row keeps one line and the page and its rows agree on order.
 */
fun rowSubtext(vararg parts: String?): RowSubtextText {
    val kept = parts.mapNotNull { it?.takeIf { part -> part.isNotBlank() } }.take(2)
    return RowSubtextText(kept.getOrNull(0).orEmpty(), kept.getOrNull(1).orEmpty())
}

/** Where an album row sits decides whether its artist is already the page's subject. */
enum class AlbumRowContext {
    /** Library, search and picker lists: the row names the artist, then the year. */
    List,

    /** An artist's own page: the artist is in the header, so the row starts at the year. */
    ArtistPage
}

@Composable
fun RowSubtext(text: RowSubtextText, modifier: Modifier = Modifier) {
    if (text.isBlank) return
    SidekitText(
        text.text,
        modifier,
        style = rememberMediaRowMetrics().secondaryStyle,
        color = SidekitTheme.colors.surfaceA6,
        maxLines = 1
    )
}

@Composable
internal fun albumRowSubtext(
    album: Album,
    context: AlbumRowContext = AlbumRowContext.List
): RowSubtextText {
    val year = album.year.takeIf { it > 0 }?.toString()
    val count = itemCount(album.trackCount, R.plurals.info_tracks)
    return when (context) {
        AlbumRowContext.List -> rowSubtext(album.artist, year, count)
        AlbumRowContext.ArtistPage -> rowSubtext(year, count)
    }
}

@Composable
internal fun artistRowSubtext(artist: Artist): RowSubtextText =
    rowSubtext(itemCount(artist.albumCount, R.plurals.info_albums))

@Composable
internal fun playlistRowSubtext(playlist: Playlist): RowSubtextText = rowSubtext(
    playlist.owner,
    itemCount(playlist.trackCount, R.plurals.info_tracks)
)

@Composable
internal fun showRowSubtext(show: Show): RowSubtextText = rowSubtext(
    show.publisher,
    itemCount(show.episodeCount, R.plurals.info_episodes)
)

/** A track or episode names its creator; screens with a better context replace this. */
fun mediaRowSubtext(item: MediaItem): RowSubtextText = rowSubtext(item.creator)

@Composable
private fun itemCount(count: Int, @PluralsRes plural: Int): String? {
    if (count <= 0) return null
    val resources = LocalContext.current.resources
    return resources.getQuantityString(plural, count, count)
}
