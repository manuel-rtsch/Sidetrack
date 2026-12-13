package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource

/** One page of an InnerTube answer: the rows it carried, and the token that continues it. */
data class YouTubePage<T>(val items: List<T> = emptyList(), val continuation: String? = null)

/**
 * One playable row a YouTube Music shelf answered with.
 *
 * The renderer holds no duration in milliseconds, only the text it shows, so [durationText] stays as
 * text until the mapping layer turns it into a number: a catalog that guessed seconds upstream of
 * the provider contract would be the wrong place to be wrong.
 *
 * [artistBrowseId] and [albumBrowseId] are the row's own links, when it has them: the artist run and
 * the album run each carry a `browseEndpoint`, and without them a track row could only offer a name
 * where the app expects an id it can navigate to.
 *
 * [setVideoId] is the playlist entry's own id, which is not the video: a playlist can hold the same
 * video twice, and YouTube removes one of them by this id. It only arrives on a playlist page read as
 * the owner, so a row outside a playlist has none.
 */
data class YouTubeTrack(
    val videoId: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationText: String? = null,
    val artUrl: String? = null,
    val artistBrowseId: String? = null,
    val albumBrowseId: String? = null,
    val setVideoId: String? = null
)

/** An album shelf row or carousel entry. [browseId] is the `MPREb…` address of its page. */
data class YouTubeAlbum(
    val browseId: String,
    val title: String,
    val artist: String = "",
    val artistBrowseId: String? = null,
    val year: Int = 0,
    val artUrl: String? = null,
    val trackCount: Int? = null
)

/** An artist row or page header. [browseId] is the `UC…` channel id. */
data class YouTubeArtist(val browseId: String, val name: String, val artUrl: String? = null)

/** A playlist row. [browseId] is the `VLPL…` address that opens its page. */
data class YouTubePlaylist(
    val browseId: String,
    val title: String,
    val owner: String = "",
    val ownerBrowseId: String? = null,
    val artUrl: String? = null,
    val trackCount: Int? = null
)

/** The banner above a collection's rows. A continuation page carries rows only, so this is null there. */
data class YouTubeCollectionHead(
    val title: String,
    val subtitle: String = "",
    val artist: String = "",
    val artUrl: String? = null,
    val artistBrowseId: String? = null,
    val trackCount: Int? = null,
    /** The running time the banner prints — `1 hour, 44 minutes` — which carries no milliseconds. */
    val durationText: String? = null
)

data class YouTubeCollectionPage(
    val head: YouTubeCollectionHead?,
    val tracks: YouTubePage<YouTubeTrack>
)

/**
 * One artist's page: the header, the short top-song list, the album carousels, and the station the
 * page's own radio button starts. That button is the only place YouTube names an artist's station —
 * the queue endpoint takes a playlist id, and no formula turns a channel id into one.
 *
 * [songsPlaylistId] is the artist's whole catalogue, as opposed to the five-song shortlist above: the
 * "Top songs" heading itself links to a `VLOLAK5uy…` playlist that holds every song the service
 * carries for this artist. An artist page that does not print one has a shortlist as its catalogue.
 */
data class YouTubeArtistPage(
    val artist: YouTubeArtist,
    val topTracks: List<YouTubeTrack> = emptyList(),
    val albums: List<YouTubeAlbum> = emptyList(),
    val radio: YouTubeStation? = null,
    val songsPlaylistId: String? = null
)

/**
 * A station to queue: the playlist YouTube builds it as, the row it was seeded with, and the params
 * some stations demand. A track's station is a formula (`RDAMVM` + video id); an artist's is only
 * whatever its radio button pointed at.
 */
data class YouTubeStation(
    val playlistId: String,
    val videoId: String? = null,
    val params: String? = null
)

/** The four kinds of row a search shelf can carry, one per scope. */
sealed interface YouTubeRow {
    data class Song(val track: YouTubeTrack) : YouTubeRow
    data class AlbumRow(val album: YouTubeAlbum) : YouTubeRow
    data class ArtistRow(val artist: YouTubeArtist) : YouTubeRow
    data class PlaylistRow(val playlist: YouTubePlaylist) : YouTubeRow
}

/** What one extraction found: either a [source] Media3 can start, or the reason it could not. */
data class YouTubeStream(
    val videoId: String,
    val source: PlaybackSource?,
    val transport: String,
    val mimeType: String?,
    val codecs: String?,
    val bitrate: Int?,
    val clientName: String,
    val expiresInSeconds: Long?,
    val note: String = ""
) {
    /** Why this stream cannot be played, for the failure the catalog reports instead. */
    val refusal: String get() = note.ifBlank {
        "YouTube Music returned no playable stream for this track"
    }
}

/**
 * The reads the adapter needs from YouTube Music.
 *
 * This interface is the seam that makes the provider testable: the mapping layer and the catalog are
 * written against it, and `InnerTubeMusicApi` is the only implementation that touches the network or
 * InnerTubeX. Everything that is hard to assert — the renderer walks, the extraction — therefore has
 * a fake on one side and a live opt-in test on the other.
 *
 * Every read that a shelf can continue takes the [continuation] token it answered with: YouTube
 * Music never pages by offset, so the catalog keeps the token chain and this layer just follows it.
 */
interface MusicApi : AutoCloseable {
    /** One shelf of a search, in the scope [scope] selects. */
    suspend fun search(
        query: String,
        scope: SearchScope,
        continuation: String? = null
    ): YouTubePage<YouTubeRow>

    /**
     * One page of an album's or a playlist's rows. [continuation] fetches the next page of the same
     * page; the header only arrives with the first answer, which is why it is nullable.
     */
    suspend fun collection(browseId: String, continuation: String? = null): YouTubeCollectionPage

    /** An artist's header, top songs and albums. The page does not continue: it is one answer. */
    suspend fun artist(browseId: String): YouTubeArtistPage?

    /** One page of a station's queue, which is what the app calls radio. */
    suspend fun radio(
        station: YouTubeStation,
        continuation: String? = null
    ): YouTubePage<YouTubeTrack>

    /**
     * One page of the signed-in account's own library. The section decides what the rows are — songs,
     * albums, artists or playlists — and [continuation] follows the same token chain as every other
     * read. A section the service does not have answers emptily.
     */
    suspend fun library(
        section: LibrarySection,
        continuation: String? = null
    ): YouTubePage<YouTubeRow>

    /**
     * The writes. Every one of them needs the account — YouTube answers a visitor's like or playlist
     * edit with a refusal, not with a quiet no-op — so the catalog offers them only while one is
     * connected, and each throws [io.github.manuelrtsch.sidetrack.data.ServiceException] naming why
     * when the service refuses.
     */
    suspend fun setSaved(videoId: String, saved: Boolean)

    suspend fun setFollowed(channelId: String, followed: Boolean)

    /** Creates a private playlist and answers its id, or null when the service named none. */
    suspend fun createPlaylist(title: String): String?

    suspend fun addToPlaylist(playlistId: String, videoId: String)

    /** [setVideoId] is the entry, not the video: see [YouTubeTrack.setVideoId]. */
    suspend fun removeFromPlaylist(playlistId: String, videoId: String, setVideoId: String)

    suspend fun renamePlaylist(playlistId: String, title: String)

    suspend fun deletePlaylist(playlistId: String)

    /** One extraction, at the quality the settings ask for. */
    suspend fun resolve(videoId: String, quality: AudioQuality = AudioQuality.High): YouTubeStream

    /** Releases the client, its connection pool and the player-config cache. */
    override fun close()
}
