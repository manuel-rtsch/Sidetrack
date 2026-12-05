package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.Collection
import io.github.manuelrtsch.sidetrack.CollectionCredit
import io.github.manuelrtsch.sidetrack.CollectionType
import io.github.manuelrtsch.sidetrack.LibraryEntry
import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.Page
import io.github.manuelrtsch.sidetrack.Playlist
import io.github.manuelrtsch.sidetrack.PlaylistActions
import io.github.manuelrtsch.sidetrack.SearchResults
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * YouTube Music's read side behind Sidetrack's neutral catalog contracts.
 *
 * **No library, no account.** The catalog searches, opens the pages its rows point at, and starts
 * radio. Everything that would need a signed-in user — liked songs, saved playlists, writes — is
 * absent, and [ServiceCapabilities.YouTubeMusic] says so, which is what keeps the UI from offering it.
 *
 * **Paging is a token chain, not an offset.** YouTube Music never answers "the rows after this
 * offset": it answers a page plus a token that continues it. A [Cursor] therefore keeps everything
 * fetched so far and the token that follows them, so an offset inside the window is served from
 * memory and an offset past it walks the chain forward. The cursors are dropped when the adapter
 * closes, which is the same moment the session's visitor data stops meaning anything.
 *
 * Playback is real: a video id resolves to a `PlaybackSource` on every play, so a queue entry whose
 * URL expired an hour ago still starts.
 */
class YouTubeMusicCatalog(
    /**
     * Whether this session carries an account. The library is the one read that only means
     * something for a signed-in user: an anonymous session asks YouTube for "my library" and would
     * get a visitor's empty answer, which the UI would print as if the account had nothing in it.
     */
    private val hasAccount: () -> Boolean = { false },
    /**
     * Called when a read that needed the account comes back refused, and answers whether the stored
     * credential was cleared. Clearing it turns the session into the anonymous one, which is why this
     * runs once: the failure is reported as an expiry only when there was something to expire, and a
     * second call after it reads an empty library instead of failing again.
     */
    private val onAccountExpired: () -> Boolean = { false },
    private val api: () -> MusicApi?
) : MediaCatalog {
    override val capabilities: ServiceCapabilities = ServiceCapabilities.YouTubeMusic

    private val cursors = Mutex()

    /** One cursor per (query, scope), because each shelf in a search pages on its own token. */
    private val searches = Lru<SearchKey, Cursor<YouTubeRow>>(SEARCH_CURSORS)

    /** One cursor per album or playlist page, so re-opening a page does not re-walk it. */
    private val collections = Lru<String, CollectionCursor>(COLLECTION_CURSORS)

    /** An artist page is one answer, not a chain: it is cached whole. */
    private val artists = Lru<String, YouTubeArtistPage>(ARTIST_PAGES)

    private val stations = Lru<String, Cursor<YouTubeTrack>>(STATION_CURSORS)

    /** One chain per library section: liked songs, playlists, albums and artists page apart. */
    private val librarySections = Lru<LibrarySection, Cursor<YouTubeRow>>(LIBRARY_CURSORS)

    /** The session this build has, or the failure the caller should report. */
    private fun client(): MusicApi = api()
        ?: throw ServiceException(ServiceFailure.NotConnected, "Connect YouTube Music in Settings")

    override suspend fun search(query: String, scopes: Set<SearchScope>, offset: Int, limit: Int): SearchResults {
        val term = query.trim()
        if (term.isEmpty()) return SearchResults()
        val size = maxOf(limit, CATALOG_PAGE_SIZE)
        return SearchResults(
            tracks = rowsOf(term, SearchScope.Tracks, scopes, offset, size) { (it as? YouTubeRow.Song)?.track }
                .map(::toTrack),
            albums = rowsOf(term, SearchScope.Albums, scopes, offset, size) { (it as? YouTubeRow.AlbumRow)?.album }
                .map(::toAlbum),
            artists = rowsOf(term, SearchScope.Artists, scopes, offset, size) { (it as? YouTubeRow.ArtistRow)?.artist }
                .map(::toArtist),
            playlists = rowsOf(term, SearchScope.Playlists, scopes, offset, size) { (it as? YouTubeRow.PlaylistRow)?.playlist }
                .map(::toPlaylist)
        )
    }

    override suspend fun collection(key: MediaKey, offset: Int, limit: Int): Collection? {
        val type = when (key.type) {
            MediaType.Album -> CollectionType.Album
            MediaType.Playlist -> CollectionType.Playlist
            else -> return null
        }
        val size = maxOf(limit, CATALOG_PAGE_SIZE)
        val cursor = cursorFor(collections, key.id) { CollectionCursor() }
        val rows = cursor.mutex.withLock {
            cursor.rows.page(offset, size) { token ->
                call("Couldn't open this ${key.type.name.lowercase()}") { client().collection(key.id, token) }
                    .also { page -> page.head?.let { cursor.head = it } }
                    .tracks
            }
        }
        val head = cursor.head
        return Collection(
            type = type,
            id = key.id,
            title = head?.title.orEmpty(),
            subtitle = head?.subtitle.orEmpty(),
            // The banner names the artist only on an album; a playlist has no owner in it.
            credit = head?.artist.orEmpty(),
            year = MusicJson.yearOf(head?.subtitle),
            creditKind = if (type == CollectionType.Playlist) CollectionCredit.Owner else CollectionCredit.Artist,
            artRes = 0,
            items = rows.map { toTrack(it, albumId = key.id.takeIf { type == CollectionType.Album }.orEmpty()) },
            artistId = head?.artistBrowseId,
            artUrl = head?.artUrl,
            totalItems = head?.trackCount ?: rows.size,
            hasMore = cursor.hasMore(rows.size, offset, size),
            // Nothing on this branch can save or edit a collection: there is no account, and the
            // writes it would take are Slice C.
            saveable = false,
            playlistActions = PlaylistActions.None.takeIf { type == CollectionType.Playlist }
        )
    }

    override suspend fun library(section: LibrarySection, offset: Int, limit: Int): Page<LibraryEntry> {
        if (!hasAccount()) return Page()
        val size = maxOf(limit, CATALOG_PAGE_SIZE)
        val cursor = cursorFor(librarySections, section) { Cursor(::rowId) }
        val rows = try {
            cursor.mutex.withLock {
                cursor.page(offset, size) { token ->
                    call("Couldn't open your library") { client().library(section, token) }
                }
            }
        } catch (e: ServiceException) {
            // A cookie YouTube no longer accepts is not a failed request: it is an account that has
            // to be connected again. Forget it here so the next screen says so once.
            val refused = e.failure == ServiceFailure.AuthenticationExpired && onAccountExpired()
            throw if (refused) ServiceException(ServiceFailure.AuthenticationExpired, EXPIRED) else e
        }
        val items = rows.mapNotNull { row ->
            when (row) {
                is YouTubeRow.Song -> toTrack(row.track)
                is YouTubeRow.AlbumRow -> toAlbum(row.album)
                is YouTubeRow.ArtistRow -> toArtist(row.artist)
                is YouTubeRow.PlaylistRow -> toPlaylist(row.playlist)
            }
        }
        return Page(items = items, hasMore = cursor.hasMore(rows.size, offset, size))
    }

    override suspend fun artist(key: MediaKey): Artist? {
        val page = artistPage(key.id) ?: return null
        return Artist(
            id = key.id,
            name = page.artist.name,
            artRes = 0,
            albumIds = page.albums.map { it.browseId },
            artUrl = page.artist.artUrl,
            albumCount = page.albums.size,
            service = ServiceId.YouTubeMusic
        )
    }

    override suspend fun albums(artist: MediaKey, offset: Int, limit: Int): Page<Album> {
        val albums = artistPage(artist.id)?.albums.orEmpty().map(::toAlbum)
        val slice = albums.drop(offset).take(limit)
        return Page(items = slice, total = albums.size, hasMore = offset + slice.size < albums.size)
    }

    override suspend fun topTracks(artist: MediaKey, offset: Int, limit: Int): Page<Track> {
        // The artist page prints a shortlist of five songs, never the whole catalogue, so this page
        // ends where the shelf does; [artistSongs] is what "All songs" opens.
        val tracks = artistPage(artist.id)?.topTracks.orEmpty().map(::toTrack)
        val slice = tracks.drop(offset).take(limit)
        return Page(items = slice, total = tracks.size, hasMore = offset + slice.size < tracks.size)
    }

    /**
     * The artist's whole catalogue: the shortlist's heading links to a `VLOLAK5uy…` playlist, and that
     * playlist is an ordinary collection page, so it pages on the same token chain as an album.
     * An artist whose page names no such playlist answers emptily rather than repeating [topTracks].
     */
    override suspend fun artistSongs(artist: MediaKey, offset: Int, limit: Int): Page<Track> {
        val playlistId = artistPage(artist.id)?.songsPlaylistId ?: return Page()
        val size = maxOf(limit, CATALOG_PAGE_SIZE)
        val cursor = cursorFor(collections, playlistId) { CollectionCursor() }
        val rows = cursor.mutex.withLock {
            cursor.rows.page(offset, size) { token ->
                call("Couldn't open this artist's songs") { client().collection(playlistId, token) }.tracks
            }
        }
        return Page(items = rows.map { toTrack(it) }, hasMore = cursor.hasMore(rows.size, offset, size))
    }

    override suspend fun radio(seed: MediaKey, offset: Int, limit: Int): Page<Track> {
        val station = stationFor(seed) ?: return Page()
        val size = maxOf(limit, CATALOG_PAGE_SIZE)
        val cursor = cursorFor(stations, station.playlistId) { Cursor(YouTubeTrack::videoId) }
        val rows = cursor.mutex.withLock {
            cursor.page(offset, size) { token -> call("Couldn't start this station") { client().radio(station, token) } }
        }
        return Page(
            items = rows.map { toTrack(it) },
            hasMore = cursor.hasMore(rows.size, offset, size)
        )
    }

    override suspend fun resolvePlaybackSource(item: MediaItem): PlaybackSource {
        val stream = call("Couldn't resolve this track") { client().resolve(item.id) }
        // A SABR-only extraction hands back no URL. Offering the row and failing at the player
        // would read as a bug in playback; naming the reason here reads as what it is.
        return stream.source ?: throw ServiceException(ServiceFailure.TrackUnavailable, stream.refusal)
    }

    /** One scope's rows, paged on that scope's own token chain. */
    private suspend fun <T> rowsOf(
        query: String,
        scope: SearchScope,
        scopes: Set<SearchScope>,
        offset: Int,
        limit: Int,
        pick: (YouTubeRow) -> T?
    ): List<T> {
        if (scope !in scopes) return emptyList()
        val cursor = cursorFor(searches, SearchKey(query, scope)) { Cursor(::rowId) }
        val rows = cursor.mutex.withLock {
            cursor.page(offset, limit) { token -> call("Couldn't search YouTube Music") { client().search(query, scope, token) } }
        }
        return rows.mapNotNull(pick)
    }

    /** An artist page, fetched once and remembered: its carousels are most of the answer. */
    private suspend fun artistPage(browseId: String): YouTubeArtistPage? {
        cursors.withLock { artists[browseId] }?.let { return it }
        val page = call("Couldn't open this artist") { client().artist(browseId) } ?: return null
        cursors.withLock { artists[browseId] = page }
        return page
    }

    /** The cursor for [key], created once and remembered inside a small LRU. */
    private suspend fun <K, C> cursorFor(map: Lru<K, C>, key: K, create: () -> C): C = cursors.withLock {
        map[key] ?: create().also { map[key] = it }
    }

    /** One place where a request failure becomes a provider-neutral category. */
    private suspend fun <T> call(message: String, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ServiceException) {
        throw e
    } catch (e: Exception) {
        throw ServiceException(ServiceFailure.Network, message, e)
    }

    /**
     * The station a seed asks for. A track's is the mix YouTube names after it; an artist's is the
     * playlist its page's radio button points at, which is why the artist has to be looked up.
     */
    private suspend fun stationFor(seed: MediaKey): YouTubeStation? = when (seed.type) {
        MediaType.Track -> YouTubeStation(TRACK_STATION + seed.id, seed.id)
        MediaType.Artist -> artistPage(seed.id)?.radio
        else -> null
    }

    /** What makes two rows the same row, so a repeated continuation entry cannot show twice. */
    private fun rowId(row: YouTubeRow): String = when (row) {
        is YouTubeRow.Song -> row.track.videoId
        is YouTubeRow.AlbumRow -> row.album.browseId
        is YouTubeRow.ArtistRow -> row.artist.browseId
        is YouTubeRow.PlaylistRow -> row.playlist.browseId
    }

    private fun toTrack(row: YouTubeTrack, albumId: String = row.albumBrowseId.orEmpty()): Track = Track(
        id = row.videoId,
        title = row.title,
        artist = row.artist,
        // A row links to its artist when YouTube knows one; the name is the identity it always has.
        artistId = row.artistBrowseId ?: row.artist,
        albumId = albumId,
        artRes = 0,
        durationMs = durationMsOf(row.durationText),
        playable = true,
        artUrl = row.artUrl,
        service = ServiceId.YouTubeMusic
    )

    private fun toAlbum(album: YouTubeAlbum): Album = Album(
        id = album.browseId,
        title = album.title,
        artist = album.artist,
        artistId = album.artistBrowseId.orEmpty(),
        year = album.year,
        artRes = 0,
        // An album row is a link, not a tracklist: the rows arrive when the page is opened.
        tracks = emptyList(),
        artUrl = album.artUrl,
        trackCount = album.trackCount ?: 0,
        service = ServiceId.YouTubeMusic
    )

    private fun toArtist(artist: YouTubeArtist): Artist = Artist(
        id = artist.browseId,
        name = artist.name,
        artRes = 0,
        // The row names an artist and nothing else; the discography arrives with the page.
        albumIds = emptyList(),
        artUrl = artist.artUrl,
        service = ServiceId.YouTubeMusic
    )

    private fun toPlaylist(playlist: YouTubePlaylist): Playlist = Playlist(
        id = playlist.browseId,
        name = playlist.title,
        owner = playlist.owner,
        ownerId = playlist.ownerBrowseId,
        artRes = 0,
        tracks = emptyList(),
        artUrl = playlist.artUrl,
        trackCount = playlist.trackCount ?: 0,
        actions = PlaylistActions.None,
        service = ServiceId.YouTubeMusic
    )

    /** The rows fetched so far for one chain, and the token that follows them. */
    private class Cursor<T>(private val id: (T) -> String = { it.toString() }) {
        val mutex = Mutex()
        val rows = mutableListOf<T>()

        /** Everything already kept, because YouTube's paging repeats rows it has already sent. */
        private val seen = mutableSetOf<String>()
        var continuation: String? = null
        var started = false
        var done = false

        /**
         * Rows [offset] until [limit], walking the chain forward only as far as it must.
         *
         * `rows.size < offset + limit` rather than `<=` on purpose: a shelf that answers exactly the
         * window asked for may still have a token, and the caller has to be able to ask for one more.
         */
        suspend fun page(offset: Int, limit: Int, fetch: suspend (String?) -> YouTubePage<T>): List<T> {
            var fetched = 0
            while (!done && rows.size < offset + limit && fetched < MAX_PAGES_PER_CALL) {
                val answer = fetch(continuation.takeIf { started })
                started = true
                fetched++
                // A continuation is a ranked stream, not a window: the same row can arrive twice,
                // and a list that shows it twice is a list that paged wrong.
                rows += answer.items.filter { seen.add(id(it).ifEmpty { "-" }) }
                continuation = answer.continuation
                if (answer.continuation == null || answer.items.isEmpty()) done = true
            }
            return rows.drop(offset).take(limit)
        }

        /** True when the window asked for is filled but the chain still has somewhere to go. */
        fun hasMore(returned: Int, offset: Int, limit: Int): Boolean = (!done && returned == limit) || offset + returned < rows.size
    }

    private class CollectionCursor {
        val mutex = Mutex()
        val rows = Cursor<YouTubeTrack>(YouTubeTrack::videoId)
        var head: YouTubeCollectionHead? = null

        fun hasMore(returned: Int, offset: Int, limit: Int): Boolean = rows.hasMore(returned, offset, limit)
    }

    private data class SearchKey(val query: String, val scope: SearchScope)

    private companion object {
        /** Cursors kept alive: enough for a few searches and a station without unbounded growth. */
        const val SEARCH_CURSORS = 8
        const val COLLECTION_CURSORS = 4
        const val ARTIST_PAGES = 8
        const val STATION_CURSORS = 4
        const val LIBRARY_CURSORS = 4

        /** A single call never walks the chain further than this, however far an offset asks. */
        const val MAX_PAGES_PER_CALL = 4

        /** The playlist id prefix YouTube uses for the mix it builds around a track. */
        const val TRACK_STATION = "RDAMVM"

        const val EXPIRED =
            "YouTube Music no longer accepts this account. Connect it again in Settings; everything else keeps working."

        /**
         * `m:ss` or `h:mm:ss` back into milliseconds. A row that omits the duration becomes 0,
         * which the player reads as "unknown" instead of "already over".
         */
        fun durationMsOf(text: String?): Long {
            val parts = text?.trim()?.split(':') ?: return 0L
            if (parts.size !in 2..3) return 0L
            val numbers = parts.map { it.toLongOrNull() ?: return 0L }
            return numbers.fold(0L) { total, part -> total * 60 + part } * 1_000
        }
    }
}

/** A map that forgets its least recently used entry, so cursors and pages cannot grow without end. */
private class Lru<K, V>(private val capacity: Int) : LinkedHashMap<K, V>(capacity, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean = size > capacity
}
