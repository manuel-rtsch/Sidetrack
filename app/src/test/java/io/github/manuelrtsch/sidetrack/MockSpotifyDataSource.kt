package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.SpotifyCatalog
import io.github.manuelrtsch.sidetrack.fixtures.FakeCatalog
import io.github.manuelrtsch.sidetrack.fixtures.catalogLibraryPage
import io.github.manuelrtsch.sidetrack.fixtures.catalogSearch

/**
 * The screenshot suite's account. Everything here is local, fixed data shaped like the gateway
 * response: the UI can be reviewed without a Spotify login, a native library, or a network.
 *
 * The catalogue rows are [FakeCatalog]'s, shared with the demo build; this side only decides how a
 * row sounds, which for a screenshot is a fixed length and no URI. The two shows are its own
 * because the demo build serves a different pair.
 */
object MockSpotifyDataSource : SpotifyCatalog {
    private val library = FakeCatalog.library("Aurora Vale") { row, artist ->
        Track(
            id = row.id,
            title = row.title,
            artist = artist,
            artistId = row.artistId,
            albumId = row.albumId,
            artRes = row.art,
            durationMs = row.seconds * 1000L,
            explicit = row.explicit
        )
    }

    val artists: List<Artist> = library.artists
    val albums: List<Album> = library.albums
    val playlists: List<Playlist> = library.playlists

    val shows: List<Show> = listOf(
        Show(
            "long_way_home",
            "The Long Way Home",
            "Northline Audio",
            R.drawable.cover_long_way_home,
            listOf(
                Episode(
                    "lw1",
                    "The Road Out of Town",
                    "The Long Way Home",
                    "long_way_home",
                    "12 Mar 2025",
                    R.drawable.cover_long_way_home,
                    2_442_000L,
                    description =
                        "A borrowed car, a paper map and the first town sign that does not " +
                            "point home.",
                    episodeNumber = 1
                ),
                Episode(
                    "lw2",
                    "A Room with One Window",
                    "The Long Way Home",
                    "long_way_home",
                    "19 Mar 2025",
                    R.drawable.cover_long_way_home,
                    2_118_000L,
                    description =
                        "One window, one chair, and a landlord who remembers every guest who " +
                            "never stayed.",
                    episodeNumber = 2
                ),
                Episode(
                    "lw3",
                    "The Ferry at Dusk",
                    "The Long Way Home",
                    "long_way_home",
                    "26 Mar 2025",
                    R.drawable.cover_long_way_home,
                    2_676_000L,
                    description =
                        "The last crossing of the day, recorded from the back of the boat.",
                    episodeNumber = 3
                ),
                Episode(
                    "lw4",
                    "Notes from the Coast Road",
                    "The Long Way Home",
                    "long_way_home",
                    "2 Apr 2025",
                    R.drawable.cover_long_way_home,
                    2_307_000L,
                    description =
                        "A walk along the coast road, recorded in one take before the weather " +
                            "turns.",
                    episodeNumber = 4
                ),
                Episode(
                    "lw5",
                    "The Last Bus",
                    "The Long Way Home",
                    "long_way_home",
                    "9 Apr 2025",
                    R.drawable.cover_long_way_home,
                    2_529_000L,
                    description =
                        "The last bus leaves before the town wakes up. This is what it sounds " +
                            "like from the back seat.",
                    episodeNumber = 5
                )
            ),
            description =
                "Stories from the roads between places, told by the people who keep moving."
        ),
        Show(
            "small_hours",
            "Small Hours",
            "Northline Audio",
            R.drawable.cover_small_hours,
            listOf(
                Episode(
                    "sh1",
                    "3:14 AM",
                    "Small Hours",
                    "small_hours",
                    "4 Feb 2025",
                    R.drawable.cover_small_hours,
                    1_842_000L,
                    description =
                        "A city at the hour when only the bakeries and the taxis are awake.",
                    episodeNumber = 1
                ),
                Episode(
                    "sh2",
                    "The Night Shift",
                    "Small Hours",
                    "small_hours",
                    "11 Feb 2025",
                    R.drawable.cover_small_hours,
                    1_976_000L,
                    description = "What the people who work while you sleep hear all night.",
                    episodeNumber = 2
                ),
                Episode(
                    "sh3",
                    "A Film We Nearly Made",
                    "Small Hours",
                    "small_hours",
                    "18 Feb 2025",
                    R.drawable.cover_small_hours,
                    2_035_000L,
                    description =
                        "The scenes that survived, and the ones that never left the editing " +
                            "room.",
                    episodeNumber = 3
                ),
                Episode(
                    "sh4",
                    "Room Tone",
                    "Small Hours",
                    "small_hours",
                    "25 Feb 2025",
                    R.drawable.cover_small_hours,
                    1_788_000L,
                    description =
                        "Silence is never really silent. A close listen to the spaces between " +
                            "recordings.",
                    episodeNumber = 4
                )
            ),
            description =
                "A late-night documentary show about the sounds and people of a city " +
                    "after dark."
        )
    )

    /** The default Liked Songs set, already saved in the mock account. */
    val liked: List<Track> = library.liked

    val recentlyPlayed: List<Track> = library.recentlyPlayed

    fun album(id: String): Album? = albums.firstOrNull { it.id == id }
    fun playlist(id: String): Playlist? = playlists.firstOrNull { it.id == id }
    fun show(id: String): Show? = shows.firstOrNull { it.id == id }
    override suspend fun artist(id: String): Artist? = artists.firstOrNull { it.id == id }
    fun track(id: String): Track? = albums.flatMap { it.tracks }.firstOrNull { it.id == id }

    override suspend fun collection(
        type: CollectionType,
        id: String,
        offset: Int,
        limit: Int
    ): Collection? = when (type) {
        CollectionType.Album -> album(id)?.let {
            val items = it.tracks.drop(offset).take(limit)
            Collection(
                type, id, it.title, "${it.artist} · ${it.year}", it.artRes, items, it.artistId,
                totalItems = it.tracks.size, hasMore = offset + items.size < it.tracks.size,
                credit = it.artist, year = it.year
            )
        }

        CollectionType.Playlist -> playlist(id)?.let {
            val items = it.tracks.drop(offset).take(limit)
            Collection(
                type, id, it.name, it.owner, it.artRes, items, it.ownerId,
                totalItems = it.tracks.size, hasMore = offset + items.size < it.tracks.size,
                credit = it.owner, creditKind = CollectionCredit.Owner
            )
        }

        CollectionType.Show -> show(id)?.let {
            // The real catalog returns episodes newest-first; the mock stores them oldest-first so
            // the fixtures read like a show's publishing order. Reverse here, not in the fixture,
            // so tests that walk `Show.episodes` keep their existing meaning.
            val episodes = it.episodes.reversed()
            val items = episodes.drop(offset).take(limit)
            Collection(
                type,
                id,
                it.name,
                it.publisher,
                it.artRes,
                items,
                totalItems = episodes.size,
                hasMore = offset + items.size < episodes.size,
                description = it.description,
                credit = it.publisher,
                creditKind = CollectionCredit.Publisher
            )
        }
    }

    override suspend fun topTracks(artist: Artist, offset: Int, limit: Int): Page<Track> {
        val all = albums.filter { it.id in artist.albumIds }.flatMap { it.tracks }
        return Page.of(all.drop(offset).take(limit), offset, limit, all.size)
    }

    fun topTracks(artist: Artist, limit: Int): List<Track> = albums.filter {
        it.id in
            artist.albumIds
    }.flatMap { it.tracks }.take(limit)

    override suspend fun albumsBy(artist: Artist, offset: Int, limit: Int): Page<Album> {
        val all = artist.albumIds.mapNotNull(::album)
        return Page.of(all.drop(offset).take(limit), offset, limit, all.size)
    }

    override suspend fun library(
        filter: LibraryFilter,
        offset: Int,
        limit: Int
    ): Page<LibraryEntry> = catalogLibraryPage(
        filter = filter,
        offset = offset,
        limit = limit,
        liked = liked,
        playlists = playlists,
        albums = albums,
        artists = artists,
        shows = shows
    )

    override suspend fun search(
        query: String,
        scopes: Set<SearchScope>,
        offset: Int,
        limit: Int
    ): SearchResults = catalogSearch(
        query = query,
        scopes = scopes,
        offset = offset,
        limit = limit,
        tracks = albums.flatMap { it.tracks },
        artists = artists,
        albums = albums,
        playlists = playlists,
        shows = shows
    )
}
