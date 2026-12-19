package io.github.manuelrtsch.sidetrack.core

import android.content.res.Resources
import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.RepeatMode
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.search.includedSearchScopes

/**
 * The words for core's display vocabulary. `:core` names the category (`LibraryFilter.Albums`);
 * the app owns the sentence, because a translation is a property of the UI and not of the domain.
 *
 * Keep the properties here, not at each call site, so a category cannot be called "Albums" on the
 * library row and "Album" on a notice.
 */

val LibraryFilter.label: UiText
    get() = UiText.of(
        when (this) {
            LibraryFilter.LikedSongs -> R.string.category_liked_songs
            LibraryFilter.Playlists -> R.string.category_playlists
            LibraryFilter.Albums -> R.string.category_albums
            LibraryFilter.Artists -> R.string.category_followed_artists
            LibraryFilter.Shows -> R.string.category_shows
            LibraryFilter.Audiobooks -> R.string.category_audiobooks
        }
    )

/**
 * What the Library's Order mode names. Liked Songs and Artists drop their qualifiers: the mode
 * title already says what is being done, and the shorter noun keeps it on the header line.
 */
val LibraryFilter.orderTitle: UiText
    get() = UiText.of(
        when (this) {
            LibraryFilter.LikedSongs -> R.string.category_songs
            LibraryFilter.Playlists -> R.string.category_playlists
            LibraryFilter.Albums -> R.string.category_albums
            LibraryFilter.Artists -> R.string.category_artists
            LibraryFilter.Shows -> R.string.category_shows
            LibraryFilter.Audiobooks -> R.string.category_audiobooks
        }
    )

val LibraryFilter.empty: UiText
    get() = UiText.of(
        when (this) {
            LibraryFilter.LikedSongs -> R.string.library_liked_songs_empty
            LibraryFilter.Playlists -> R.string.library_playlists_empty
            LibraryFilter.Albums -> R.string.library_albums_empty
            LibraryFilter.Artists -> R.string.library_artists_empty
            LibraryFilter.Shows -> R.string.library_shows_empty
            LibraryFilter.Audiobooks -> R.string.library_audiobooks_empty
        }
    )

/** The loading line is a whole sentence per category: translating a lowercased label is not safe. */
val LibraryFilter.loading: UiText
    get() = UiText.of(
        when (this) {
            LibraryFilter.LikedSongs -> R.string.library_liked_songs_loading
            LibraryFilter.Playlists -> R.string.library_playlists_loading
            LibraryFilter.Albums -> R.string.library_albums_loading
            LibraryFilter.Artists -> R.string.library_artists_loading
            LibraryFilter.Shows -> R.string.library_shows_loading
            LibraryFilter.Audiobooks -> R.string.library_audiobooks_loading
        }
    )

val LibraryFilter.loadFailed: UiText
    get() = UiText.of(
        when (this) {
            LibraryFilter.LikedSongs -> R.string.library_liked_songs_load_failed
            LibraryFilter.Playlists -> R.string.library_playlists_load_failed
            LibraryFilter.Albums -> R.string.library_albums_load_failed
            LibraryFilter.Artists -> R.string.library_artists_load_failed
            LibraryFilter.Shows -> R.string.library_shows_load_failed
            LibraryFilter.Audiobooks -> R.string.library_audiobooks_load_failed
        }
    )

val LibraryFilter.more: UiText
    get() = UiText.of(
        when (this) {
            LibraryFilter.LikedSongs -> R.string.library_liked_songs_more
            LibraryFilter.Playlists -> R.string.more_playlists
            LibraryFilter.Albums -> R.string.more_albums
            LibraryFilter.Artists -> R.string.more_artists
            LibraryFilter.Shows -> R.string.more_shows
            LibraryFilter.Audiobooks -> R.string.more_audiobooks
        }
    )

val SearchScope.label: UiText
    get() = UiText.of(
        when (this) {
            SearchScope.Tracks -> R.string.category_tracks
            SearchScope.Artists -> R.string.category_artists
            SearchScope.Albums -> R.string.category_albums
            SearchScope.Playlists -> R.string.category_playlists
            SearchScope.Shows -> R.string.category_shows
        }
    )

fun SearchScope.noResults(query: String): UiText = UiText.of(
    when (this) {
        SearchScope.Tracks -> R.string.search_tracks_empty
        SearchScope.Artists -> R.string.search_artists_empty
        SearchScope.Albums -> R.string.search_albums_empty
        SearchScope.Playlists -> R.string.search_playlists_empty
        SearchScope.Shows -> R.string.search_shows_empty
    },
    query
)

val SearchScope.more: UiText
    get() = UiText.of(
        when (this) {
            SearchScope.Tracks -> R.string.more_tracks
            SearchScope.Artists -> R.string.more_artists
            SearchScope.Albums -> R.string.more_albums
            SearchScope.Playlists -> R.string.more_playlists
            SearchScope.Shows -> R.string.more_shows
        }
    )

val RepeatMode.label: UiText
    get() = UiText.of(
        when (this) {
            RepeatMode.Off -> R.string.repeat_off
            RepeatMode.Context -> R.string.repeat_context
            RepeatMode.Track -> R.string.repeat_track
        }
    )

val AudioQuality.label: UiText
    get() = UiText.of(
        when (this) {
            AudioQuality.Normal -> R.string.audio_quality_normal
            AudioQuality.High -> R.string.audio_quality_high
            AudioQuality.VeryHigh -> R.string.audio_quality_max
        }
    )

/**
 * The line under "Search in", naming what the next search reads. The resolver is a parameter so
 * the function stays pure and testable without a Compose host.
 */
internal fun searchScopeSummary(
    supported: Set<SearchScope>,
    chosen: Set<SearchScope>,
    resources: Resources,
    label: (SearchScope) -> String
): String {
    val picked = includedSearchScopes(supported, chosen)
    val leftOut = SearchScope.entries.filter { it in supported && it !in chosen }
    return when {
        supported.isEmpty() -> resources.getString(R.string.search_scope_nothing)

        picked.size == supported.size -> resources.getString(R.string.search_scope_everything)

        picked.isEmpty() -> resources.getString(R.string.search_scope_nothing)

        picked.size == 1 -> label(picked.single())

        leftOut.size == 1 -> resources.getString(
            R.string.search_scope_all_but,
            label(leftOut.single())
        )

        else -> picked.joinToString(resources.getString(R.string.list_separator), transform = label)
    }
}
