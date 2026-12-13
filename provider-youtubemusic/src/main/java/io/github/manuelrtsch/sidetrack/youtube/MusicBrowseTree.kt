package io.github.manuelrtsch.sidetrack.youtube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Walks the pages a search row points at: an album or playlist, an artist, and the queue `next`
 * builds around a track.
 *
 * The three answers have almost nothing in common. A collection page is a header plus one shelf of
 * the same rows a search uses; an artist page is an immersive header plus a short top-song shelf plus
 * carousels of cards; a radio queue is a `playlistPanelRenderer` and its `playlistPanelVideoRenderer`
 * rows. Sharing the row reading ([MusicRows]) is what keeps them from being three copies of one walk.
 */
internal object MusicBrowseTree {
    private const val HEADER = "musicResponsiveHeaderRenderer"
    private const val IMMERSIVE = "musicImmersiveHeaderRenderer"
    private const val SHELF = "musicShelfRenderer"
    private const val CAROUSEL = "musicCarouselShelfRenderer"
    private const val CARD = "musicTwoRowItemRenderer"
    private const val QUEUE_ROW = "playlistPanelVideoRenderer"

    /**
     * An album's or a playlist's rows. [continuation] answers with rows only, so [YouTubeCollectionPage.head]
     * is null there: the catalog keeps the header it read on the first page.
     */
    fun collectionPage(root: JsonElement): YouTubeCollectionPage {
        val head = headOf(root)
        val shelf = MusicJson.listContainer(root)
        val tracks = shelf?.let { shelfRows(it, head) }.orEmpty()
        val continuation = shelf?.let(MusicJson::continuationOf) ?: MusicJson.continuationOf(root)
        return YouTubeCollectionPage(head = head, tracks = YouTubePage(tracks, continuation))
    }

    /** An artist's header, its top-song shortlist, its whole catalogue and every album carousel. */
    fun artistPage(root: JsonElement, browseId: String): YouTubeArtistPage? {
        val header =
            MusicJson.firstAt(root, IMMERSIVE) ?: MusicJson.firstAt(root, HEADER) ?: return null
        val name = MusicJson.textOf(header["title"]).ifEmpty { return null }
        val topShelf = MusicJson.firstAt(root, SHELF)
        val topTracks = topShelf
            ?.let { shelf ->
                MusicRows.rows(shelf).map { MusicRows.track(it) }.filter { it.videoId.isNotEmpty() }
            }
            .orEmpty()
        return YouTubeArtistPage(
            artist = YouTubeArtist(
                browseId = browseId,
                name = name,
                artUrl = MusicJson.artUrlOf(header)
            ),
            topTracks = topTracks,
            albums = albumsOf(root),
            radio = radioOf(header),
            songsPlaylistId = topShelf?.let(::songsPlaylistOf)
        )
    }

    /**
     * The artist's whole catalogue is the playlist its "Top songs" heading links to. Nothing else on
     * the page names it, and the shelf itself is only ever a shortlist, so the heading is the one
     * place the `VLOLAK5uy…` address appears.
     */
    private fun songsPlaylistOf(shelf: JsonObject): String? = MusicJson.linkedRun(shelf["title"])
        ?.browseId
        ?.takeIf { it.startsWith(PLAYLIST_PAGE) }

    /** The queue `next` answers with: what a radio station is in this app. */
    fun radioPage(root: JsonElement): YouTubePage<YouTubeTrack> {
        val panel = MusicJson.queueContainer(root) ?: return YouTubePage()
        val rows = MusicJson.objectsAt(panel, QUEUE_ROW).mapNotNull { row ->
            val videoId =
                row["videoId"].asText()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            YouTubeTrack(
                videoId = videoId,
                title = MusicJson.textOf(row["title"]),
                artist = MusicJson.textOf(row["shortBylineText"]),
                durationText = MusicJson.textOf(row["lengthText"]).takeIf {
                    MusicJson.DURATION.matches(it)
                },
                artUrl = directThumbnail(row)
            )
        }
        return YouTubePage(rows, MusicJson.continuationOf(panel))
    }

    /**
     * The banner over a collection. `straplineTextOne` is the artist on an album and absent on a
     * playlist, which is also how the two tell themselves apart when a browse id is ambiguous.
     */
    private fun headOf(root: JsonElement): YouTubeCollectionHead? {
        val header = MusicJson.firstAt(root, HEADER) ?: return null
        val title = MusicJson.textOf(header["title"])
        if (title.isEmpty()) return null
        val counts = MusicJson.textOf(header["secondSubtitle"])
        return YouTubeCollectionHead(
            title = title,
            subtitle = MusicJson.textOf(header["subtitle"]),
            artist = MusicJson.textOf(header["straplineTextOne"]),
            artUrl = MusicJson.artUrlOf(header),
            artistBrowseId = MusicJson.linkedRun(header["straplineTextOne"])?.browseId,
            trackCount = TRACK_COUNT.find(counts)?.groupValues?.get(1)?.toIntOrNull(),
            // The same line that names the row count names the running time: `17 tracks • 1 hour,
            // 44 minutes`. It is prose rather than a duration glyph, so it stays text until the
            // mapping layer turns it into milliseconds.
            durationText = TOTAL_DURATION.find(counts)?.value
        )
    }

    /** Album rows do not repeat their album, so the header supplies the name and the browse id. */
    private fun shelfRows(shelf: JsonObject, head: YouTubeCollectionHead?): List<YouTubeTrack> =
        MusicRows.rows(shelf)
            .map { row ->
                MusicRows.track(row, album = head?.title.orEmpty(), artist = head?.artist.orEmpty())
            }
            .filter { it.videoId.isNotEmpty() }

    /**
     * The station an artist page starts, taken from its own radio button. Nothing else on the page
     * names it: the queue endpoint wants a playlist id, and this is the only place YouTube prints one.
     * The button also carries the seed video and a `params` the station needs, so all three travel.
     */
    private fun radioOf(header: JsonElement): YouTubeStation? {
        val watch = MusicJson.firstAt(
            header,
            "startRadioButton"
        ).path("buttonRenderer", "navigationEndpoint", "watchEndpoint")
        val playlistId =
            watch.path("playlistId").asText()?.takeIf(String::isNotEmpty) ?: return null
        return YouTubeStation(
            playlistId = playlistId,
            videoId = watch.path("videoId").asText(),
            params = watch.path("params").asText()
        )
    }

    /** Every carousel card that opens an album page; the rest are playlists, videos and mixes. */
    private fun albumsOf(root: JsonElement): List<YouTubeAlbum> =
        MusicJson.objectsAt(root, CAROUSEL)
            .flatMap { MusicJson.objectsAt(it, CARD) }
            .map(MusicRows::card)
            .filter { it.browseId.startsWith(ALBUM_PAGE) && it.title.isNotEmpty() }
            .distinctBy { it.browseId }

    /** A queue row's thumbnail is a plain `thumbnails` array, not a `musicThumbnailRenderer`. */
    private fun directThumbnail(row: JsonObject): String? =
        (row.path("thumbnail", "thumbnails") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .maxByOrNull { it["width"].asText()?.toIntOrNull() ?: 0 }
            ?.get("url")
            .asText()

    private val TRACK_COUNT = Regex("""(\d+)\s+(?:track|song)s?""")

    /**
     * The banner's running time, which prints as prose rather than as a duration glyph: `1 hour, 44
     * minutes`, `45 minutes`, `2 hours`, and on a short album `4 minutes, 50 seconds`.
     */
    private val TOTAL_DURATION = Regex(
        """\d+\s+hours?(?:,\s*\d+\s+minutes?)?|\d+\s+minutes?(?:,\s*\d+\s+seconds?)?|\d+\s+seconds?"""
    )

    private const val ALBUM_PAGE = "MPREb"

    /** A playlist page address; an artist's own catalogue is one, an album's is not. */
    private const val PLAYLIST_PAGE = "VL"
}
