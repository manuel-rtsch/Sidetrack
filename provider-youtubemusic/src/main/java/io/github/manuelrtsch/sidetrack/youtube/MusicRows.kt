package io.github.manuelrtsch.sidetrack.youtube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The one renderer every YouTube Music list uses, read as the four things it can be.
 *
 * A search shelf, an album's track list and a playlist's rows are all `musicResponsiveListItemRenderer`
 * objects; what changes is the columns. Songs carry `artist • album • duration`, album rows carry
 * `Single • artist • 2025`, artist rows carry `Artist • 21M monthly audience`, and a collection page
 * puts the duration in a fixed column instead of the flex one. Reading the runs by what they link to
 * — a `UC…` channel is an artist, an `MPREb…` page is an album — survives all four shapes and does
 * not depend on column order, which is what YouTube reorders first when it experiments.
 */
internal object MusicRows {
    private const val ROW = "musicResponsiveListItemRenderer"
    private const val FLEX = "musicResponsiveListItemFlexColumnRenderer"
    private const val FIXED = "musicResponsiveListItemFixedColumnRenderer"

    /** Every list row in a shelf's `contents`, in order. */
    fun rows(node: JsonElement): List<JsonObject> = (node.path("contents") as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonObject)?.get(ROW) as? JsonObject }

    /**
     * A playable row. [album], [albumBrowseId] and [artist] are the page's own values, used when the
     * row does not repeat them: a track inside an album prints its title and artist, not its album.
     */
    fun track(
        row: JsonObject,
        album: String = "",
        albumBrowseId: String? = null,
        artist: String = ""
    ): YouTubeTrack {
        val columns = columns(row)
        val details = columns.drop(1).flatMap { MusicJson.detailRuns(it.path(FLEX, "text")) }
        val duration = durations(row, columns)
        val albumRun = details.firstOrNull { it.browseId?.startsWith(ALBUM_PREFIX) == true }
        val artistRun = details.firstOrNull { it.browseId?.startsWith(CHANNEL_PREFIX) == true }
        return YouTubeTrack(
            videoId = MusicJson.videoIdOf(row).orEmpty(),
            title = MusicJson.textOf(columns.firstOrNull()?.path(FLEX, "text")),
            artist = artistRun?.text ?: details.firstOrNull()?.text ?: artist,
            album = albumRun?.text ?: album,
            durationText = duration,
            artUrl = MusicJson.artUrlOf(row),
            artistBrowseId = artistRun?.browseId?.takeIf(String::isNotEmpty),
            albumBrowseId = albumRun?.browseId ?: albumBrowseId,
            // Only an owner's playlist page prints one; everywhere else the row has no entry to remove.
            setVideoId = MusicJson.stringValueOf(row, SET_VIDEO_ID)
        )
    }

    /** An album row or carousel card: its page id, its title, and the `Single • artist • 2025` detail. */
    fun album(row: JsonObject): YouTubeAlbum {
        val details = MusicJson.detailRuns(columns(row).getOrNull(1)?.path(FLEX, "text"))
        val artistRun = details.firstOrNull { it.browseId?.startsWith(CHANNEL_PREFIX) == true }
        val year =
            details.lastOrNull { MusicJson.yearOf(it.text) != 0 }?.let { MusicJson.yearOf(it.text) }
                ?: 0
        return YouTubeAlbum(
            browseId = MusicJson.browseIdOf(row).orEmpty(),
            title = MusicJson.textOf(columns(row).firstOrNull()?.path(FLEX, "text")),
            artist = artistRun?.text.orEmpty(),
            artistBrowseId = artistRun?.browseId,
            year = year,
            artUrl = MusicJson.artUrlOf(row)
        )
    }

    /** An artist row: a name and a `UC…` channel id. */
    fun artist(row: JsonObject): YouTubeArtist = YouTubeArtist(
        browseId = artistIdOf(row),
        name = MusicJson.textOf(columns(row).firstOrNull()?.path(FLEX, "text")),
        artUrl = MusicJson.artUrlOf(row)
    )

    /**
     * The channel an artist row stands for.
     *
     * A library artist's address is `MPLA` + its channel id (`MPLAUC…`, the page type YouTube calls
     * `MUSIC_PAGE_TYPE_LIBRARY_ARTIST`), and that address answers the library's own page for the
     * artist — a legacy header and a list of songs, not the artist page this app opens. The channel
     * id appended to the prefix is the same artist with the top songs and albums, so the row is
     * followed there. The prefix is only stripped where it means that: a bare channel id, or an
     * artist page addressed directly, is left as it arrived.
     */
    private fun artistIdOf(row: JsonObject): String {
        val id = MusicJson.browseIdOf(row).orEmpty()
        if (!id.startsWith(LIBRARY_ARTIST_PREFIX)) return id
        return CHANNEL_PREFIX + id.removePrefix(LIBRARY_ARTIST_PREFIX)
    }

    private const val LIBRARY_ARTIST_PREFIX = "MPLAUC"

    /** The playlist entry id a row carries, whichever renderer field holds it. */
    private const val SET_VIDEO_ID = "setVideoId"

    /** A playlist row: the owner links to a channel, so its name and id come from the same run. */
    fun playlist(row: JsonObject): YouTubePlaylist {
        val details = MusicJson.detailRuns(columns(row).getOrNull(1)?.path(FLEX, "text"))
        val ownerRun =
            details.firstOrNull { it.browseId?.startsWith(CHANNEL_PREFIX) == true }
                ?: details.firstOrNull()
        return YouTubePlaylist(
            browseId = MusicJson.browseIdOf(row).orEmpty(),
            title = MusicJson.textOf(columns(row).firstOrNull()?.path(FLEX, "text")),
            owner = ownerRun?.text.orEmpty(),
            ownerBrowseId = ownerRun?.browseId,
            artUrl = MusicJson.artUrlOf(row),
            trackCount = details.firstNotNullOfOrNull {
                SongCount.find(it.text)?.groupValues?.get(1)?.toIntOrNull()
            }
        )
    }

    /**
     * A grid album card: the same three values a list row carries, printed as `Album • artist • 2025`
     * in one subtitle line instead of flex columns.
     */
    fun albumCard(card: JsonObject): YouTubeAlbum {
        val details = MusicJson.detailRuns(card["subtitle"])
        val artistRun = details.firstOrNull { it.browseId?.startsWith(CHANNEL_PREFIX) == true }
        return YouTubeAlbum(
            browseId = cardPageId(card).orEmpty(),
            title = MusicJson.textOf(card["title"]),
            artist = artistRun?.text.orEmpty(),
            artistBrowseId = artistRun?.browseId,
            year =
                details.lastOrNull {
                    MusicJson.yearOf(it.text) != 0
                }?.let { MusicJson.yearOf(it.text) }
                    ?: 0,
            artUrl = MusicJson.artUrlOf(card)
        )
    }

    /**
     * A grid playlist card. Its address may be a browse endpoint or a `watchEndpoint` carrying only
     * the bare playlist id, which is the form library playlists come back in; the `VL` prefix is how
     * the page is addressed either way.
     */
    fun playlistCard(card: JsonObject): YouTubePlaylist {
        val details = MusicJson.detailRuns(card["subtitle"])
        // A library card often prints no owner at all: the account owns it, and the row would only
        // repeat the user's own name. Only a linked run is an owner, never a bare `Playlist` label.
        val ownerRun = details.firstOrNull { it.browseId?.startsWith(CHANNEL_PREFIX) == true }
        return YouTubePlaylist(
            browseId = cardPageId(card).orEmpty().ifEmpty {
                MusicJson.watchPlaylistIdOf(card)?.let { "VL$it" }.orEmpty()
            },
            title = MusicJson.textOf(card["title"]),
            owner = ownerRun?.text.orEmpty(),
            ownerBrowseId = ownerRun?.browseId,
            artUrl = MusicJson.artUrlOf(card),
            trackCount = details.firstNotNullOfOrNull {
                SongCount.find(it.text)?.groupValues?.get(1)?.toIntOrNull()
            }
        )
    }

    /** A carousel card, which keeps its text one object deeper than a list row does. */
    fun card(card: JsonObject): YouTubeAlbum = YouTubeAlbum(
        browseId = MusicJson.browseIdOf(card).orEmpty(),
        title = MusicJson.textOf(card["title"]),
        artist = MusicJson.textOf(card["subtitle"]),
        year = MusicJson.yearOf(MusicJson.textOf(card["subtitle"])),
        artUrl = MusicJson.artUrlOf(card)
    )

    /**
     * The page a card opens. A card puts its address on the title run when it is a link to a page
     * (albums, playlists) and only on the card when the whole card is the link; a library playlist
     * carries the `VL` page id on the title and a play action on the card, so the title comes first.
     */
    private fun cardPageId(card: JsonObject): String? = MusicJson.runs(card["title"])
        .firstNotNullOfOrNull { MusicJson.browseIdOf(it) }
        ?: MusicJson.browseIdOf(card)

    private val SongCount = Regex("""(\d+)\s+(?:track|song)s?""")

    /** The first duration the row prints, wherever it put it. */
    private fun durations(row: JsonObject, columns: List<JsonObject>): String? {
        val fixed = (row["fixedColumns"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .flatMap { MusicJson.detailRuns(it.path(FIXED, "text")) }
        return (fixed + columns.flatMap { MusicJson.detailRuns(it.path(FLEX, "text")) })
            .mapNotNull { run -> run.text.takeIf(MusicJson.DURATION::matches) }
            .firstOrNull()
    }

    private fun columns(row: JsonObject): List<JsonObject> =
        (row["flexColumns"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }

    private const val CHANNEL_PREFIX = "UC"

    private const val ALBUM_PREFIX = "MPREb"
}
