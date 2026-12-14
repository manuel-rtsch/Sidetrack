package io.github.manuelrtsch.sidetrack.demo

import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Show
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.fixtures.FakeCatalog

/**
 * Real tracks used only as playback sources, with their real durations so the progress bar and
 * the seek target stay truthful. Album covers, titles and artists are never taken from them.
 */
private val donors: List<Pair<String, Long>> = listOf(
    "spotify:track:2GrbfjJz9M1kbplDKslSor" to 177_000L, // Allston Night Owl
    "spotify:track:3ehAmD8XuuiMtsbCZ11KLO" to 170_000L, // OneEightFour
    "spotify:track:42aLGgbb3mTnaOQlmTENQK" to 166_000L, // Copley Beat
    "spotify:track:3fqWXWJ87N4LT1672uckKV" to 133_000L, // Three Stories
    "spotify:track:4gsLnkfjfUh2SOS0oBAxVs" to 179_000L, // Boston Landing
    "spotify:track:1qWNN5RES6RU4MYsc94GUJ" to 138_000L, // Elmore Heights
    "spotify:track:78BDfJsWGCN1cLtm2GI2AG" to 146_000L, // Greylock
    "spotify:track:5JCk3XTYSDi64wQny585ZG" to 159_000L, // Kid Kodi
    "spotify:track:3HxvvXFOubtLQNfRdOuQBT" to 184_000L, // Pedalrider
    "spotify:track:0oVkdajWjheO7lEyjQfH2P" to 185_000L, // Walking Shoes
    "spotify:track:1W9iPwwvMKgfIabAhxLmgl" to 134_000L, // Rodney Skopes
    "spotify:track:1oukfqeqx27nKVOy7a6fsU" to 158_000L // The Yards
)

/** An eight-hour ambient track: an episode's real length must outlast any recording. */
private const val EPISODE_DONOR = "spotify:track:6NohJPZI27aOchSS6uWXQm"

private var nextDonor = 0

private fun donor(): Pair<String, Long> = donors[nextDonor++ % donors.size].also {
    if (nextDonor == Int.MAX_VALUE) nextDonor = 0
}

private fun e(
    id: String,
    title: String,
    show: String,
    showId: String,
    published: String,
    art: Int,
    durationMs: Long
) = Episode(id, title, show, showId, published, art, durationMs, uri = EPISODE_DONOR)

private val showList = listOf(
    Show(
        "long_way_home",
        "Bowie Vale Sessions",
        "Northline Audio",
        R.drawable.cover_long_way_home,
        listOf(
            e(
                "lw1",
                "The Road Out of Town",
                "Bowie Vale Sessions",
                "long_way_home",
                "12 Mar 2025",
                R.drawable.cover_long_way_home,
                2_442_000L
            ),
            e(
                "lw2",
                "A Room with One Window",
                "Bowie Vale Sessions",
                "long_way_home",
                "19 Mar 2025",
                R.drawable.cover_long_way_home,
                2_118_000L
            ),
            e(
                "lw3",
                "The Ferry at Dusk",
                "Bowie Vale Sessions",
                "long_way_home",
                "26 Mar 2025",
                R.drawable.cover_long_way_home,
                2_676_000L
            ),
            e(
                "lw4",
                "Notes from the Coast Road",
                "Bowie Vale Sessions",
                "long_way_home",
                "2 Apr 2025",
                R.drawable.cover_long_way_home,
                2_307_000L
            ),
            e(
                "lw5",
                "The Last Bus",
                "Bowie Vale Sessions",
                "long_way_home",
                "9 Apr 2025",
                R.drawable.cover_long_way_home,
                2_529_000L
            )
        )
    )
) + sharedShows(EPISODE_DONOR)

/** The catalogue rows are [FakeCatalog]'s, shared with the screenshot suite. */
private val library = FakeCatalog.library(trio = "Bowie Vale", withDemoOnlyContent = true) {
        row,
        artist
    ->
    val (uri, durationMs) = donor()
    Track(
        id = row.id,
        title = row.title,
        artist = artist,
        artistId = row.artistId,
        albumId = row.albumId,
        artRes = row.art,
        durationMs = durationMs,
        explicit = row.explicit,
        playable = true,
        uri = uri
    )
}

private val FICTIONAL_LIBRARY = DemoLibrary(
    artists = library.artists,
    albums = library.albums,
    playlists = library.playlists,
    shows = showList,
    liked = library.liked,
    recents = library.recentlyPlayed
)

/**
 * The demo build's backup content set: fully fictional, with a real Spotify URI per item.
 *
 * [RealPack] is served by default; `-PdemoPack=fictional` builds this one instead. It needs no
 * real titles, so it stays useful when the real pack is re-picked or a video must not name any
 * artist. Playback still runs through librespot with the signed-in account, so every URI is a
 * real, playable track: recordings are muted, and the URIs keep the transport, seek and
 * end-of-track paths the production ones.
 *
 * The screenshot suite's device-build fixture, deliberately neutral — no personal library, no
 * real title in the video. The recorded search is pinned to "bowie", so the invented artist and
 * a show carry that word and all four search sections appear.
 */
object FictionalPack : PackedCatalog(FICTIONAL_LIBRARY)
