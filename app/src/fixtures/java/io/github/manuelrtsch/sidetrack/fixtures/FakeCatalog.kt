package io.github.manuelrtsch.sidetrack.fixtures

import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track

/**
 * The fake library the screenshot suite and the demo build both serve: every id, title, cover and
 * list order, and nothing about how a track sounds.
 *
 * Two readers differ in exactly that. The screenshot suite serves a fixed length with no URI,
 * because nothing behind it plays; the demo build hands each row a real Spotify track and that
 * track's own length, so its transport, seek and end-of-track paths are the production ones. They
 * also name the trio differently: the recorded search is pinned to "bowie", so the demo build calls
 * it "Bowie Vale" where the screenshots keep "Aurora Vale". [library] takes the name and the
 * factory, so neither reader restates the catalogue.
 *
 * This file is compiled into both the `demo` and the `test` source set (see `app/build.gradle.kts`),
 * which is why it may not reference either one's helpers.
 */
object FakeCatalog {
    /** The trio both readers serve, under two names. */
    const val TRIO_ID = "aurora"

    /** The sixth artist and album, kept for the demo build only: the screenshot floors predate it. */
    private const val NORTHLIGHT_ID = "northlight"

    /**
     * One catalogue track, minus how it sounds. [seconds] is the screenshot suite's fixed length;
     * the demo build ignores it and returns a donor's real length instead.
     */
    class Row(
        val id: String,
        val title: String,
        val artistId: String,
        val albumId: String,
        val art: Int,
        val seconds: Int,
        val explicit: Boolean = false
    )

    class ArtistRow(val id: String, val name: String, val art: Int, val albumIds: List<String>)

    class AlbumRow(
        val id: String,
        val title: String,
        val artistId: String,
        val year: Int,
        val art: Int,
        val tracks: List<Row>
    )

    class PlaylistRow(val id: String, val name: String, val art: Int, val trackIds: List<String>)

    /** What [library] hands back, including the two lists every reader also serves. */
    class Library(
        val artists: List<Artist>,
        val albums: List<Album>,
        val playlists: List<Playlist>,
        val liked: List<Track>,
        val recentlyPlayed: List<Track>
    )

    private fun t(
        id: String,
        title: String,
        artistId: String,
        albumId: String,
        art: Int,
        seconds: Int,
        explicit: Boolean = false
    ) = Row(id, title, artistId, albumId, art, seconds, explicit)

    private val nightSignals = listOf(
        t("ns1", "Afterglow", TRIO_ID, "night_signals", R.drawable.cover_night_signals, 227),
        t("ns2", "Static Bloom", TRIO_ID, "night_signals", R.drawable.cover_night_signals, 194),
        t("ns3", "Midnight Radio", TRIO_ID, "night_signals", R.drawable.cover_night_signals, 243),
        t("ns4", "Paper Moon", TRIO_ID, "night_signals", R.drawable.cover_night_signals, 211),
        t(
            "ns5",
            "Low Tide",
            TRIO_ID,
            "night_signals",
            R.drawable.cover_night_signals,
            258,
            explicit = true
        ),
        t("ns6", "Neon Rooms", TRIO_ID, "night_signals", R.drawable.cover_night_signals, 202),
        t("ns7", "Slow Motion", TRIO_ID, "night_signals", R.drawable.cover_night_signals, 236),
        t("ns8", "Satellite", TRIO_ID, "night_signals", R.drawable.cover_night_signals, 188),
        t("ns9", "Wide Awake", TRIO_ID, "night_signals", R.drawable.cover_night_signals, 219),
        t("ns10", "Last Light", TRIO_ID, "night_signals", R.drawable.cover_night_signals, 271)
    )

    private val glassHours = listOf(
        t("gh1", "Glass Hours", TRIO_ID, "glass_hours", R.drawable.cover_glass_hours, 245),
        t("gh2", "Amber", TRIO_ID, "glass_hours", R.drawable.cover_glass_hours, 201),
        t("gh3", "Held Open", TRIO_ID, "glass_hours", R.drawable.cover_glass_hours, 230),
        t("gh4", "The Quiet Part", TRIO_ID, "glass_hours", R.drawable.cover_glass_hours, 218),
        t("gh5", "Half a Mile", TRIO_ID, "glass_hours", R.drawable.cover_glass_hours, 256),
        t("gh6", "Window Seat", TRIO_ID, "glass_hours", R.drawable.cover_glass_hours, 192),
        t("gh7", "Soft Landing", TRIO_ID, "glass_hours", R.drawable.cover_glass_hours, 274),
        t("gh8", "Glass Hours (Reprise)", TRIO_ID, "glass_hours", R.drawable.cover_glass_hours, 133)
    )

    private val coastline = listOf(
        t("co1", "Coastline", "mira", "coastline", R.drawable.cover_coastline, 232),
        t("co2", "Saltwater", "mira", "coastline", R.drawable.cover_coastline, 207),
        t("co3", "Blue Hour", "mira", "coastline", R.drawable.cover_coastline, 248),
        t("co4", "North Wind", "mira", "coastline", R.drawable.cover_coastline, 196),
        t("co5", "Open Water", "mira", "coastline", R.drawable.cover_coastline, 263),
        t("co6", "Every Harbour", "mira", "coastline", R.drawable.cover_coastline, 224),
        t("co7", "Drift", "mira", "coastline", R.drawable.cover_coastline, 181),
        t("co8", "Coming Home", "mira", "coastline", R.drawable.cover_coastline, 286)
    )

    private val roomsWeLeft = listOf(
        t("rw1", "Rooms We Left", "static", "rooms_we_left", R.drawable.cover_rooms_we_left, 239),
        t("rw2", "Hallway Light", "static", "rooms_we_left", R.drawable.cover_rooms_we_left, 204),
        t(
            "rw3",
            "Furniture",
            "static",
            "rooms_we_left",
            R.drawable.cover_rooms_we_left,
            217,
            explicit = true
        ),
        t("rw4", "A Door, Ajar", "static", "rooms_we_left", R.drawable.cover_rooms_we_left, 251),
        t(
            "rw5",
            "Everything We Kept",
            "static",
            "rooms_we_left",
            R.drawable.cover_rooms_we_left,
            268
        ),
        t("rw6", "Keys", "static", "rooms_we_left", R.drawable.cover_rooms_we_left, 185),
        t("rw7", "After the Lease", "static", "rooms_we_left", R.drawable.cover_rooms_we_left, 233),
        t("rw8", "Empty House", "static", "rooms_we_left", R.drawable.cover_rooms_we_left, 297)
    )

    private val goldenHour = listOf(
        t("go1", "Golden Hour", "ivy", "golden_hour", R.drawable.cover_golden_hour, 221),
        t("go2", "Marigold", "ivy", "golden_hour", R.drawable.cover_golden_hour, 198),
        t("go3", "Long Shadows", "ivy", "golden_hour", R.drawable.cover_golden_hour, 242),
        t("go4", "Honey", "ivy", "golden_hour", R.drawable.cover_golden_hour, 209),
        t("go5", "Porch Song", "ivy", "golden_hour", R.drawable.cover_golden_hour, 257),
        t("go6", "Warm Front", "ivy", "golden_hour", R.drawable.cover_golden_hour, 188),
        t(
            "go7",
            "Before the Streetlights",
            "ivy",
            "golden_hour",
            R.drawable.cover_golden_hour,
            236
        ),
        t("go8", "Still Daylight", "ivy", "golden_hour", R.drawable.cover_golden_hour, 265)
    )

    private val softFocus = listOf(
        t("sf1", "Soft Focus", "lumen", "soft_focus", R.drawable.cover_soft_focus, 214),
        t("sf2", "Pastel Static", "lumen", "soft_focus", R.drawable.cover_soft_focus, 199),
        t("sf3", "Lavender", "lumen", "soft_focus", R.drawable.cover_soft_focus, 238),
        t("sf4", "Low Resolution", "lumen", "soft_focus", R.drawable.cover_soft_focus, 226),
        t("sf5", "Silver Lining", "lumen", "soft_focus", R.drawable.cover_soft_focus, 247),
        t("sf6", "A Little Blur", "lumen", "soft_focus", R.drawable.cover_soft_focus, 183),
        t("sf7", "Daylight Savings", "lumen", "soft_focus", R.drawable.cover_soft_focus, 252),
        t("sf8", "Out of Frame", "lumen", "soft_focus", R.drawable.cover_soft_focus, 269)
    )

    private val northlight = listOf(
        t("nl1", "Cold Front", NORTHLIGHT_ID, "northlight", R.drawable.cover_northlight, 231),
        t("nl2", "Signal Fire", NORTHLIGHT_ID, "northlight", R.drawable.cover_northlight, 205),
        t("nl3", "Low Beam", NORTHLIGHT_ID, "northlight", R.drawable.cover_northlight, 247),
        t("nl4", "First Light", NORTHLIGHT_ID, "northlight", R.drawable.cover_northlight, 213)
    )

    private val artistRows = listOf(
        ArtistRow(
            TRIO_ID,
            "Aurora Vale",
            R.drawable.cover_aurora_vale,
            listOf("night_signals", "glass_hours")
        ),
        ArtistRow("mira", "Mira Sol", R.drawable.cover_mira_sol, listOf("coastline")),
        ArtistRow(
            "static",
            "The Static Coast",
            R.drawable.cover_static_coast,
            listOf("rooms_we_left")
        ),
        ArtistRow("ivy", "Ivy & Ash", R.drawable.cover_ivy_ash, listOf("golden_hour")),
        ArtistRow("lumen", "Lumen Park", R.drawable.cover_lumen_park, listOf("soft_focus")),
        ArtistRow(NORTHLIGHT_ID, "Northlight", R.drawable.cover_northlight, listOf("northlight"))
    )

    private val albumRows = listOf(
        AlbumRow(
            "night_signals",
            "Night Signals",
            TRIO_ID,
            2024,
            R.drawable.cover_night_signals,
            nightSignals
        ),
        AlbumRow(
            "glass_hours",
            "Glass Hours",
            TRIO_ID,
            2022,
            R.drawable.cover_glass_hours,
            glassHours
        ),
        AlbumRow("coastline", "Coastline", "mira", 2023, R.drawable.cover_coastline, coastline),
        AlbumRow(
            "rooms_we_left",
            "Rooms We Left",
            "static",
            2024,
            R.drawable.cover_rooms_we_left,
            roomsWeLeft
        ),
        AlbumRow(
            "golden_hour",
            "Golden Hour",
            "ivy",
            2021,
            R.drawable.cover_golden_hour,
            goldenHour
        ),
        AlbumRow("soft_focus", "Soft Focus", "lumen", 2025, R.drawable.cover_soft_focus, softFocus),
        AlbumRow(
            "northlight",
            "Northlight",
            NORTHLIGHT_ID,
            2025,
            R.drawable.cover_northlight,
            northlight
        )
    )

    private val playlistRows = listOf(
        PlaylistRow(
            "late_night",
            "Late Night Drive",
            R.drawable.cover_late_night_drive,
            listOf("ns1", "ns6", "co3", "rw2", "sf4", "ns8", "gh6", "co7")
        ),
        PlaylistRow(
            "sunday_morning",
            "Sunday Morning",
            R.drawable.cover_sunday_morning,
            listOf("go1", "go4", "gh2", "co1", "go7", "sf5", "gh7")
        ),
        PlaylistRow(
            "focus",
            "Focus / No Words",
            R.drawable.cover_focus_no_words,
            listOf("sf1", "sf2", "sf6", "gh8", "co7", "rw6", "ns4")
        ),
        PlaylistRow(
            "kitchen_radio",
            "Kitchen Radio",
            R.drawable.cover_kitchen_radio,
            listOf("go2", "co2", "ns9", "go5", "gh3", "co5", "rw1")
        ),
        PlaylistRow(
            "after_hours",
            "After Hours",
            R.drawable.cover_after_hours,
            listOf("ns2", "sf7", "rw4", "co6", "gh5", "go8")
        ),
        PlaylistRow(
            "slow_sundays",
            "Slow Sundays",
            R.drawable.cover_slow_sundays,
            listOf("go3", "co4", "sf6", "ns7", "rw7", "nl3")
        )
    )

    /** The playlists the screenshot suite was baselined against; the demo build serves them all. */
    private const val SHARED_PLAYLISTS = 4

    private val likedIds =
        listOf("ns1", "ns4", "co1", "co3", "rw2", "go1", "go6", "sf3", "gh4", "ns8")

    private val recentIds = listOf("ns1", "co3", "rw2", "go1", "sf3", "ns6", "gh2", "co7", "rw6")

    /**
     * The catalogue as models. [trio] is the trio's display name; [track] turns a row into a
     * [Track], which is the one thing the two readers disagree on; [withDemoOnlyContent] adds the
     * artist, album and two playlists only the demo build serves, so the screenshot baselines keep
     * the library they were recorded against.
     */
    fun library(
        trio: String,
        withDemoOnlyContent: Boolean = false,
        track: (row: Row, artist: String) -> Track
    ): Library {
        val artists = artistRows
            .filter { withDemoOnlyContent || it.id != NORTHLIGHT_ID }
            .map { Artist(it.id, nameOf(it.id, trio), it.art, it.albumIds) }
        val albums = albumRows
            .filter { withDemoOnlyContent || it.artistId != NORTHLIGHT_ID }
            .map { row ->
                Album(
                    id = row.id,
                    title = row.title,
                    artist = nameOf(row.artistId, trio),
                    artistId = row.artistId,
                    year = row.year,
                    artRes = row.art,
                    tracks = row.tracks.map { track(it, nameOf(it.artistId, trio)) }
                )
            }
        val tracks = albums.flatMap { it.tracks }.associateBy { it.id }
        val playlists = playlistRows
            .let { if (withDemoOnlyContent) it else it.take(SHARED_PLAYLISTS) }
            .map { row ->
                Playlist(
                    id = row.id,
                    name = row.name,
                    owner = "You",
                    ownerId = null,
                    artRes = row.art,
                    tracks = row.trackIds.map { id ->
                        requireNotNull(tracks[id]) { "unknown track $id" }
                    }
                )
            }
        return Library(
            artists = artists,
            albums = albums,
            playlists = playlists,
            liked = likedIds.map { id -> requireNotNull(tracks[id]) { "unknown track $id" } },
            recentlyPlayed = recentIds.map { id ->
                requireNotNull(tracks[id]) { "unknown track $id" }
            }
        )
    }

    /** The trio answers to two names; every other artist has one. */
    private fun nameOf(artistId: String, trio: String): String = if (artistId ==
        TRIO_ID
    ) {
        trio
    } else {
        artistRows.first { it.id == artistId }.name
    }
}
