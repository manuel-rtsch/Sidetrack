package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.Album
import io.github.manuelrtsch.sidetrack.Artist
import io.github.manuelrtsch.sidetrack.AudioQuality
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
import io.github.manuelrtsch.sidetrack.data.ClientPlaylistWriter
import io.github.manuelrtsch.sidetrack.data.MediaCatalog
import io.github.manuelrtsch.sidetrack.data.PlaylistTransport
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * YouTube Music's read side behind Sidetrack's neutral catalog contracts.
 *
 * **The library and the writes need the account; nothing else does.** The catalog searches, opens
 * the pages its rows point at, and starts radio with no account at all. The liked songs, saved
 * albums and playlists, and every write behind them, answer `NotConnected` until a session carries
 * one — the capability set is what keeps the UI from asking too early.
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
    /**
     * The quality the settings ask for. Read per extraction rather than captured, because the
     * setting can change between one track and the next without a new session.
     */
    private val audioQuality: () -> AudioQuality = { AudioQuality.VeryHigh },
    private val api: () -> MusicApi?
) : MediaCatalog,
    ClientPlaylistWriter {
    override val capabilities: ServiceCapabilities = ServiceCapabilities.YouTubeMusic

    private val cursors = Mutex()

    /** One cursor per (query, scope), because each shelf in a search pages on its own token. */
    private val searches = Lru<SearchKey, Cursor<YouTubeRow>>(SEARCH_CURSORS)

    /** One cursor per album or playlist page, so re-opening a page does not re-walk it. */
    private val collections = Lru<String, CollectionCursor>(COLLECTION_CURSORS)

    /**
     * What the playlist writes run through. A write invalidates the page it changed, so re-opening
     * the playlist reads it again instead of showing the rows from before the edit.
     */
    override val playlistTransport: PlaylistTransport = object : PlaylistTransport {
        override suspend fun addToPlaylist(playlistId: String, itemId: String): Int? {
            write("add to this playlist") { it.addToPlaylist(playlistId, itemId) }
            forgetCollection(playlistId)
            // YouTube answers the edit with a status, not with the row's position: the caller keeps
            // its own index and Undo removes by entry id.
            return null
        }

        override suspend fun removeFromPlaylist(playlistId: String, itemId: String, index: Int?) {
            val entry = entryOf(playlistId, itemId, index)
                ?: throw ServiceException(
                    ServiceFailure.Unknown,
                    "YouTube Music has not printed this playlist entry yet. Open the playlist again and retry."
                )
            write("remove from this playlist") { it.removeFromPlaylist(playlistId, itemId, entry) }
            forgetCollection(playlistId)
        }

        override suspend fun renamePlaylist(playlistId: String, name: String) {
            write("rename this playlist") { it.renamePlaylist(playlistId, name) }
            forgetCollection(playlistId)
        }

        override suspend fun deletePlaylist(playlistId: String) {
            write("delete this playlist") { it.deletePlaylist(playlistId) }
            forgetCollection(playlistId)
        }
    }

    /**
     * Whether the playlist already holds the track. YouTube Music answers membership only through
     * the browse pages, so this walks the playlist's own continuation chain — the same one the page
     * reads use — and stops at the first page holding it. A playlist too long to finish walking
     * answers null: the check stays honest about what it saw, and the add proceeds as before.
     */
    override suspend fun playlistContains(playlist: MediaKey, item: MediaItem): Boolean? {
        if (playlist.type != MediaType.Playlist) return null
        val cursor = cursorFor(collections, playlist.id) { CollectionCursor() }
        return cursor.mutex.withLock {
            var calls = 0
            while (calls < MAX_MEMBERSHIP_CALLS) {
                val fresh = cursor.rows.page(cursor.rows.rows.size, CATALOG_PAGE_SIZE) { token ->
                    call("Couldn't check this playlist") {
                        client().collection(playlist.id, token)
                    }.tracks
                }
                if (fresh.any { it.videoId == item.id }) return@withLock true
                if (cursor.rows.done) return@withLock false
                calls++
            }
            null
        }
    }

    /**
     * The like endpoint doubles as the save state: YouTube Music's "liked songs" is the library, so a
     * saved track is a liked video. `isSaved` has no cheap answer — the service publishes no status
     * call — and null is the honest one: the library page the app already loaded is the state.
     */
    override suspend fun isSaved(item: MediaKey): Boolean? = null

    /** Following is a subscription, and there is no targeted read for one: the library reports it. */
    override suspend fun isFollowed(artist: MediaKey): Boolean? = null

    override suspend fun setSaved(item: MediaKey, saved: Boolean) {
        if (item.type !=
            MediaType.Track
        ) {
            throw ServiceException(ServiceFailure.NotAllowed, SAVES_TRACKS)
        }
        write(if (saved) "save this track" else "remove this track from your library") {
            it.setSaved(item.id, saved)
        }
        forgetLibrary()
    }

    override suspend fun setFollowed(artist: MediaKey, followed: Boolean) {
        write(if (followed) "follow this artist" else "stop following this artist") {
            it.setFollowed(artist.id, followed)
        }
        forgetLibrary()
    }

    override suspend fun createPlaylist(name: String, seed: List<MediaKey>): Playlist? {
        val id = write("create a playlist") { it.createPlaylist(name) } ?: return null
        // The page address is the playlist id with the `VL` a browse id needs; a created playlist has
        // no address until one is written down, so it is written down here in the same shape.
        val pageId = if (id.startsWith(PAGE_PREFIX)) id else PAGE_PREFIX + id
        seed.forEach { item -> write("add to this playlist") { it.addToPlaylist(pageId, item.id) } }
        return Playlist(
            id = pageId,
            name = name,
            owner = "",
            ownerId = null,
            artRes = 0,
            tracks = emptyList(),
            actions = PlaylistActions.ServerDecides,
            service = ServiceId.YouTubeMusic
        )
    }

    /** An artist page is one answer, not a chain: it is cached whole. */
    private val artists = Lru<String, YouTubeArtistPage>(ARTIST_PAGES)

    private val stations = Lru<String, Cursor<YouTubeTrack>>(STATION_CURSORS)

    /** One chain per library section: liked songs, playlists, albums and artists page apart. */
    private val librarySections = Lru<LibrarySection, Cursor<YouTubeRow>>(LIBRARY_CURSORS)

    /** The session this build has, or the failure the caller should report. */
    private fun client(): MusicApi = api()
        ?: throw ServiceException(ServiceFailure.NotConnected, "Connect YouTube Music in Settings")

    override suspend fun search(
        query: String,
        scopes: Set<SearchScope>,
        offset: Int,
        limit: Int
    ): SearchResults {
        val term = query.trim()
        if (term.isEmpty()) return SearchResults()
        val size = maxOf(limit, CATALOG_PAGE_SIZE)
        return SearchResults(
            tracks = rowsOf(term, SearchScope.Tracks, scopes, offset, size) {
                (it as? YouTubeRow.Song)?.track
            }
                .map(::toTrack),
            albums = rowsOf(term, SearchScope.Albums, scopes, offset, size) {
                (it as? YouTubeRow.AlbumRow)?.album
            }
                .map(::toAlbum),
            artists = rowsOf(term, SearchScope.Artists, scopes, offset, size) {
                (it as? YouTubeRow.ArtistRow)?.artist
            }
                .map(::toArtist),
            playlists = rowsOf(term, SearchScope.Playlists, scopes, offset, size) {
                (it as? YouTubeRow.PlaylistRow)?.playlist
            }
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
                call("Couldn't open this ${key.type.name.lowercase()}") {
                    client().collection(key.id, token)
                }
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
            creditKind = if (type ==
                CollectionType.Playlist
            ) {
                CollectionCredit.Owner
            } else {
                CollectionCredit.Artist
            },
            artRes = 0,
            items = rows.map {
                toTrack(it, albumId = key.id.takeIf { type == CollectionType.Album }.orEmpty())
            },
            artistId = head?.artistBrowseId,
            artUrl = head?.artUrl,
            totalItems = head?.trackCount ?: rows.size,
            hasMore = cursor.hasMore(rows.size, offset, size),
            // A playlist is liked rather than saved: only the rows inside one can carry a heart.
            saveable = false,
            // YouTube reports no per-playlist permissions. The edit is offered and the service
            // answers; a refusal becomes [ServiceFailure.NotAllowed] with what it said. Without the
            // account there is nothing to offer, and the set says so rather than going null: null
            // means "not a playlist".
            playlistActions = when {
                type != CollectionType.Playlist -> null
                hasAccount() -> PlaylistActions.ServerDecides
                else -> PlaylistActions.None
            },
            // The banner totals the whole playlist, so this one fact does not depend on the page
            // holding every row. An album banner names no running time, which leaves it null.
            totalDurationMs = totalDurationMsOf(head?.durationText)
        )
    }

    override suspend fun library(
        section: LibrarySection,
        offset: Int,
        limit: Int
    ): Page<LibraryEntry> {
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
            throw if (refused) {
                ServiceException(
                    ServiceFailure.AuthenticationExpired,
                    EXPIRED
                )
            } else {
                e
            }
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
                call("Couldn't open this artist's songs") {
                    client().collection(playlistId, token)
                }.tracks
            }
        }
        return Page(
            items = rows.map {
                toTrack(it)
            },
            hasMore = cursor.hasMore(rows.size, offset, size)
        )
    }

    override suspend fun radio(seed: MediaKey, offset: Int, limit: Int): Page<Track> {
        val station = stationFor(seed) ?: return Page()
        val size = maxOf(limit, CATALOG_PAGE_SIZE)
        val cursor = cursorFor(stations, station.playlistId) { Cursor(YouTubeTrack::videoId) }
        val rows = cursor.mutex.withLock {
            cursor.page(offset, size) { token ->
                call("Couldn't start this station") { client().radio(station, token) }
            }
        }
        return Page(
            items = rows.map { toTrack(it) },
            hasMore = cursor.hasMore(rows.size, offset, size)
        )
    }

    override suspend fun resolvePlaybackSource(item: MediaItem): PlaybackSource {
        val stream =
            call("Couldn't resolve this track") { client().resolve(item.id, audioQuality()) }
        // A SABR-only extraction hands back no URL. Offering the row and failing at the player
        // would read as a bug in playback; naming the reason here reads as what it is.
        val source = stream.source
            ?: throw ServiceException(ServiceFailure.TrackUnavailable, stream.refusal)
        // googlevideo URLs are signed and short-lived. Carrying the expiry is what lets a resume
        // after a long pause resolve again instead of replaying a URL the CDN now answers with a
        // 403 — which is indistinguishable from a track that was taken down.
        return stream.expiresInSeconds?.let {
            source.copy(expiresAtMs = System.currentTimeMillis() + it * 1_000L)
        } ?: source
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
            cursor.page(offset, limit) { token ->
                call("Couldn't search YouTube Music") { client().search(query, scope, token) }
            }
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
    private suspend fun <K, C> cursorFor(map: Lru<K, C>, key: K, create: () -> C): C =
        cursors.withLock {
            map[key] ?: create().also { map[key] = it }
        }

    /**
     * One write, with the account check every write needs in front of it.
     *
     * A visitor cannot like, subscribe or edit a playlist: YouTube refuses, and offering the button
     * only to fail would read as a bug in the app. [ServiceFailure.NotConnected] is what the UI says
     * when the account is missing, and it is the same answer the library gives.
     */
    private suspend fun <T> write(what: String, block: suspend (MusicApi) -> T): T {
        if (!hasAccount()) throw ServiceException(ServiceFailure.NotConnected, CONNECT_TO_WRITE)
        return call("Couldn't $what") { block(client()) }
    }

    /** The playlist entry id for one occurrence of [videoId], which is what a removal takes. */
    private suspend fun entryOf(playlistId: String, videoId: String, index: Int?): String? {
        val cursor = cursors.withLock { collections[playlistId] } ?: return null
        return cursor.mutex.withLock {
            val entries = cursor.rows.rows.filter { it.videoId == videoId }
            entries.getOrNull(index ?: entries.lastIndex)?.setVideoId
        }
    }

    /** Drop a page the write just changed, so opening it again reads the service's own answer. */
    private suspend fun forgetCollection(playlistId: String) {
        cursors.withLock { collections.remove(playlistId) }
    }

    /** The library's sections are cursors too: a like or a follow makes them stale. */
    private suspend fun forgetLibrary() {
        cursors.withLock { librarySections.clear() }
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

    private fun toTrack(row: YouTubeTrack, albumId: String = row.albumBrowseId.orEmpty()): Track =
        Track(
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
        actions = PlaylistActions.ServerDecides.takeIf { hasAccount() } ?: PlaylistActions.None,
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
        suspend fun page(
            offset: Int,
            limit: Int,
            fetch: suspend (String?) -> YouTubePage<T>
        ): List<T> {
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
        fun hasMore(returned: Int, offset: Int, limit: Int): Boolean =
            (!done && returned == limit) || offset + returned < rows.size
    }

    private class CollectionCursor {
        val mutex = Mutex()

        // A playlist can hold the same song twice, and those two rows are two entries: the entry id
        // tells them apart, while a continuation repeating a row repeats its entry too.
        val rows = Cursor<YouTubeTrack>(YouTubeTrack::entryKey)
        var head: YouTubeCollectionHead? = null

        fun hasMore(returned: Int, offset: Int, limit: Int): Boolean =
            rows.hasMore(returned, offset, limit)
    }

    private data class SearchKey(val query: String, val scope: SearchScope)

    private companion object {
        /** Cursors kept alive: enough for a few searches and a station without unbounded growth. */
        const val SEARCH_CURSORS = 8
        const val COLLECTION_CURSORS = 4
        const val ARTIST_PAGES = 8
        const val STATION_CURSORS = 4
        const val LIBRARY_CURSORS = 4

        /** A created playlist's id becomes a page address with the same prefix a listed one has. */
        const val PAGE_PREFIX = "VL"

        const val CONNECT_TO_WRITE =
            "Connect your YouTube Music account in Settings to save tracks and edit playlists."

        const val SAVES_TRACKS = "YouTube Music saves tracks; albums and playlists are not offered."

        /** A single call never walks the chain further than this, however far an offset asks. */
        const val MAX_PAGES_PER_CALL = 4

        /**
         * How many chain-walking calls one membership check makes. Each walks at most
         * [MAX_PAGES_PER_CALL] pages, so a playlist far longer than this answers "unknown" instead
         * of holding the tap while the whole list downloads.
         */
        const val MAX_MEMBERSHIP_CALLS = 8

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

        /**
         * A banner's prose running time — `1 hour, 44 minutes`, `45 minutes`, `2 hours`, and a short
         * album's `4 minutes, 50 seconds` — back into milliseconds. Null when the banner named no
         * time at all, which is what a row count without a total looks like.
         */
        fun totalDurationMsOf(text: String?): Long? {
            val value = text?.trim().orEmpty()
            if (value.isEmpty()) return null
            val hours = HOURS.find(value)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val minutes = MINUTES.find(value)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val seconds = SECONDS.find(value)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            if (hours == 0L && minutes == 0L && seconds == 0L) return null
            return (hours * 3_600L + minutes * 60L + seconds) * 1_000L
        }

        private val HOURS = Regex("""(\d+)\s+hours?""")

        private val MINUTES = Regex("""(\d+)\s+minutes?""")

        private val SECONDS = Regex("""(\d+)\s+seconds?""")
    }
}

/**
 * What makes two collection rows the same row. A page that prints an entry id (a playlist read as its
 * owner) is de-duplicated by that, so a song added twice stays twice; a page without one falls back
 * to the video, which is what every other collection has.
 */
private fun YouTubeTrack.entryKey(): String = videoId + "/" + setVideoId.orEmpty()

/** A map that forgets its least recently used entry, so cursors and pages cannot grow without end. */
private class Lru<K, V>(private val capacity: Int) : LinkedHashMap<K, V>(capacity, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean = size > capacity
}
