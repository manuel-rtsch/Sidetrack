package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.SearchScope
import kotlinx.serialization.json.JsonElement

/**
 * Walks the shelf a YouTube Music search answers with.
 *
 * One request answers with one shelf, in the scope the request's filter selected, so a page is a
 * list of a single [YouTubeRow] kind plus the token that continues it. The shelf is found by renderer
 * name rather than by path: it sits in `tabbedSearchResultsRenderer → tabRenderer → sectionListRenderer`
 * today, and has sat elsewhere before.
 */
internal object MusicSearchTree {
    fun page(root: JsonElement, scope: SearchScope): YouTubePage<YouTubeRow> {
        val shelf = MusicJson.listContainer(root) ?: return YouTubePage()
        val rows = MusicRows.rows(shelf)
        val items = rows.mapNotNull { row ->
            when (scope) {
                SearchScope.Tracks -> YouTubeRow.Song(MusicRows.track(row)).takeIf {
                    it.track.videoId.isNotEmpty()
                }

                SearchScope.Albums -> YouTubeRow.AlbumRow(MusicRows.album(row)).takeIf {
                    it.album.browseId.isNotEmpty()
                }

                SearchScope.Artists -> YouTubeRow.ArtistRow(MusicRows.artist(row)).takeIf {
                    it.artist.browseId.isNotEmpty()
                }

                SearchScope.Playlists -> YouTubeRow.PlaylistRow(MusicRows.playlist(row)).takeIf {
                    it.playlist.browseId.isNotEmpty()
                }

                SearchScope.Shows -> null
            }
        }
        return YouTubePage(items, MusicJson.continuationOf(shelf))
    }
}
