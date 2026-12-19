package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.LibrarySection
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The account's own library, shelf by shelf.
 *
 * Each section is one browse address and one container, and the two kinds of container are not
 * interchangeable: liked songs and library artists answer a `musicShelfRenderer` of list rows, saved
 * albums and playlists answer a `gridRenderer` of cards. The section therefore decides which walk
 * runs, rather than the tree guessing from whatever it finds first.
 *
 * The addresses are the ones the web player itself uses when the library menu is opened; they are
 * the only stable naming YouTube has for "the signed-in user's own things".
 */
internal object MusicLibraryTree {
    private const val SHELF = "musicShelfRenderer"
    private const val SHELF_CONTINUATION = "musicShelfContinuation"
    private const val GRID = "gridRenderer"
    private const val GRID_CONTINUATION = "gridContinuation"
    private const val CARD = "musicTwoRowItemRenderer"

    /** The browse address of a section, or null for a section this service does not have. */
    fun browseIdOf(section: LibrarySection): String? = when (section) {
        LibrarySection.Liked -> LIKED_SONGS
        LibrarySection.Playlists -> LIKED_PLAYLISTS
        LibrarySection.Albums -> LIKED_ALBUMS
        LibrarySection.Artists -> LIBRARY_ARTISTS
        LibrarySection.Shows -> null
        LibrarySection.Audiobooks -> null
    }

    fun page(root: JsonElement, section: LibrarySection): YouTubePage<YouTubeRow> = when (section) {
        LibrarySection.Liked, LibrarySection.Artists -> shelf(root, section)
        LibrarySection.Albums, LibrarySection.Playlists -> grid(root, section)
        LibrarySection.Shows, LibrarySection.Audiobooks -> YouTubePage()
    }

    /** Liked songs and library artists: the list rows a search shelf also uses. */
    private fun shelf(root: JsonElement, section: LibrarySection): YouTubePage<YouTubeRow> {
        val shelf =
            MusicJson.firstAt(root, SHELF) ?: MusicJson.firstAt(root, SHELF_CONTINUATION)
                ?: return YouTubePage()
        val items = MusicRows.rows(shelf).mapNotNull { row ->
            when (section) {
                LibrarySection.Liked -> YouTubeRow.Song(MusicRows.track(row)).takeIf {
                    it.track.videoId.isNotEmpty()
                }

                else -> YouTubeRow.ArtistRow(MusicRows.artist(row)).takeIf {
                    it.artist.browseId.isNotEmpty()
                }
            }
        }
        return YouTubePage(items, MusicJson.continuationOf(shelf))
    }

    /** Saved albums and playlists: two-row cards, where the address may be a watch playlist id. */
    private fun grid(root: JsonElement, section: LibrarySection): YouTubePage<YouTubeRow> {
        val grid =
            MusicJson.firstAt(root, GRID) ?: MusicJson.firstAt(root, GRID_CONTINUATION)
                ?: return YouTubePage()
        val cards = (grid["items"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.get(CARD) as? JsonObject }
        val items = cards.mapNotNull { card ->
            when (section) {
                LibrarySection.Albums -> YouTubeRow.AlbumRow(MusicRows.albumCard(card)).takeIf {
                    it.album.browseId.isNotEmpty()
                }

                else -> YouTubeRow.PlaylistRow(MusicRows.playlistCard(card)).takeIf {
                    it.playlist.browseId.isNotEmpty()
                }
            }
        }
        return YouTubePage(items, MusicJson.continuationOf(grid))
    }

    private const val LIKED_SONGS = "FEmusic_liked_videos"
    private const val LIKED_PLAYLISTS = "FEmusic_liked_playlists"
    private const val LIKED_ALBUMS = "FEmusic_liked_albums"
    private const val LIBRARY_ARTISTS = "FEmusic_library_corpus_track_artists"
}
