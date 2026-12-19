package io.github.manuelrtsch.sidetrack

import androidx.annotation.DrawableRes

/**
 * Text as it can safely travel through a navigation route.
 *
 * org.json's `optString` returns the literal string "null" for a JSON null, and Navigation's
 * `NavType.StringType` parses it back into a real null, so a route argument that does not allow
 * nulls fails verification while navigating and takes the process down.
 */
fun String?.mediaTextOrNull(): String? = this?.takeIf { it.isNotBlank() && it != "null" }

/** Service ids are route text with the same JSON-null trap as [mediaTextOrNull]. */
fun String?.mediaIdOrNull(): String? = mediaTextOrNull()

/** A saved album, playlist or show. Collections share one screen, so they share one shape. */
enum class CollectionType(val route: String, val mediaType: MediaType) {
    Album("album", MediaType.Album),
    Playlist("playlist", MediaType.Playlist),
    Show("show", MediaType.Show)
}

/**
 * Everything that can be played. Albums and playlists hold [Track]s, shows hold [Episode]s; the
 * queue and Now Playing never need to know which screen it came from.
 *
 * [key] is the identity. [id] and [uri] are service details kept for the service adapter and the
 * existing UI; new code should compare and persist [key].
 */
sealed interface MediaItem : LibraryEntry {
    /**
     * The item's chapters, in start order. Most items have none; only a track carries them today —
     * a service that has them (Jellyfin audiobooks) fills them from its own metadata, never from
     * the player's extractor.
     */
    val chapters: List<Chapter> get() = emptyList()

    override val key: MediaKey
    val service: ServiceId
    val id: String
    val title: String
    val creator: String
    val artistId: String?
    val artRes: Int
    val durationMs: Long
    val playable: Boolean
    val explicit: Boolean

    /** Canonical service URI for the real catalog; null for the local test fixtures. */
    val uri: String? get() = null

    /** Remote cover art for the real catalog; null for local fixtures and placeholder art. */
    val artUrl: String? get() = null
}

data class Track(
    override val id: String,
    override val title: String,
    val artist: String,
    override val artistId: String,
    val albumId: String,
    override val artRes: Int,
    override val durationMs: Long,
    override val explicit: Boolean = false,
    override val playable: Boolean = true,
    override val uri: String? = null,
    override val artUrl: String? = null,
    override val chapters: List<Chapter> = emptyList(),
    override val service: ServiceId = ServiceId.Local
) : MediaItem {
    override val creator: String get() = artist
    override val key: MediaKey get() = MediaKey(service, MediaType.Track, id)
}

/**
 * One chapter of a playable item: where it starts and what it is called.
 *
 * [endMs] is null by default because a chapter's end is the next chapter's start; the driver only
 * ever reads [startMs]. Chapters are derived metadata, so they are not part of [MediaKey].
 */
data class Chapter(val startMs: Long, val title: String, val endMs: Long? = null)

/**
 * The chapter [positionMs] sits in, or null when the position is before the first chapter or the
 * item has none. A chapter runs until the next one starts, so the last chapter spans to the end.
 */
fun List<Chapter>.chapterAt(positionMs: Long): Chapter? {
    var found: Chapter? = null
    for (chapter in this) {
        if (chapter.startMs <= positionMs) found = chapter else break
    }
    return found
}

/**
 * The start of the chapter before the one [positionMs] sits in, and null in the first chapter,
 * before the first chapter, or when the item has no chapters — there the queue's own previous,
 * restart rule included, takes over, so the very start of a book keeps the usual meaning of the
 * button.
 */
fun List<Chapter>.previousChapterStart(positionMs: Long): Long? {
    val current = chapterAt(positionMs) ?: return null
    val index = indexOf(current)
    return if (index == 0) null else this[index - 1].startMs
}

/**
 * The start of the chapter after the one [positionMs] sits in, and null on the last chapter —
 * there the queue's own next takes over, exactly as on the last track.
 */
fun List<Chapter>.nextChapterStart(positionMs: Long): Long? {
    val current = chapterAt(positionMs) ?: return null
    val index = indexOf(current)
    return this.getOrNull(index + 1)?.startMs
}

data class Episode(
    override val id: String,
    override val title: String,
    val show: String,
    val showId: String,
    val published: String,
    override val artRes: Int,
    override val durationMs: Long,
    val video: Boolean = false,
    override val uri: String? = null,
    override val artUrl: String? = null,
    /** Show notes, already plain text. The catalog may return HTML; [plainPodcastText] cleans it. */
    val description: String = "",
    /** The service's publishing number, when its metadata carries one. */
    val episodeNumber: Int? = null,
    override val explicit: Boolean = false,
    override val service: ServiceId = ServiceId.Local
) : MediaItem {
    override val creator: String get() = show
    override val artistId: String? get() = null
    override val playable: Boolean get() = !video
    override val key: MediaKey get() = MediaKey(service, MediaType.Episode, id)
}

data class Album(
    val id: String,
    val title: String,
    val artist: String,
    val artistId: String,
    val year: Int,
    @param:DrawableRes val artRes: Int,
    val tracks: List<Track>,
    val artUrl: String? = null,
    val trackCount: Int = tracks.size,
    val service: ServiceId = ServiceId.Local
) : LibraryEntry {
    override val key: MediaKey get() = MediaKey(service, MediaType.Album, id)
}

data class Playlist(
    val id: String,
    val name: String,
    val owner: String,
    val ownerId: String?,
    @param:DrawableRes val artRes: Int,
    val tracks: List<Track>,
    val artUrl: String? = null,
    val trackCount: Int = tracks.size,
    /** What the signed-in user may do to this playlist. The add-to-playlist picker filters on it. */
    val actions: PlaylistActions = PlaylistActions.None,
    val folder: String? = null,
    val service: ServiceId = ServiceId.Local,
    /**
     * How long the whole playlist runs, when the service reports it without paging every row.
     * Spotify has no such field on the playlist itself and librespot's playlist metadata carries
     * none either, so a row there stays null rather than paying for a full tracklist.
     */
    val durationMs: Long? = null
) : LibraryEntry {
    override val key: MediaKey get() = MediaKey(service, MediaType.Playlist, id)

    /** Compatibility view for callers that only need "can this playlist be edited at all". */
    val editable: Boolean get() = actions.canEditItems
}

data class Show(
    val id: String,
    val name: String,
    val publisher: String,
    @param:DrawableRes val artRes: Int,
    val episodes: List<Episode>,
    val artUrl: String? = null,
    val episodeCount: Int = episodes.size,
    val description: String = "",
    val service: ServiceId = ServiceId.Local
) : LibraryEntry {
    override val key: MediaKey get() = MediaKey(service, MediaType.Show, id)
}

data class Artist(
    val id: String,
    val name: String,
    @param:DrawableRes val artRes: Int,
    val albumIds: List<String>,
    val artUrl: String? = null,
    val albumCount: Int = albumIds.size,
    val service: ServiceId = ServiceId.Local
) : LibraryEntry {
    override val key: MediaKey get() = MediaKey(service, MediaType.Artist, id)
}

/**
 * Who a collection page credits above its rows: an album's artist, a playlist's owner, a show's
 * publisher, or the seed a generated station was started from.
 */
enum class CollectionCredit { Artist, Owner, Publisher, Seed }

/** One screen's worth of a collection, already resolved by the gateway. */
data class Collection(
    val type: CollectionType,
    val id: String,
    val title: String,
    /**
     * The providers' prose for this page. Pages do not read it: [credit], [year] and
     * [totalItems] are what the header renders, and this stays for the native bridge's payload
     * and as the last-resort text when a provider reports no facts at all.
     */
    val subtitle: String,
    val artRes: Int,
    val items: List<MediaItem>,
    val artistId: String? = null,
    val artUrl: String? = null,
    val totalItems: Int = items.size,
    val hasMore: Boolean = false,
    /** False for generated pages (a station without a backing playlist) that cannot be saved. */
    val saveable: Boolean = true,
    /** Show notes for a podcast collection; the other collection kinds do not have any. */
    val description: String = "",
    /** Null for albums and shows; a playlist reports what the signed-in user may change. */
    val playlistActions: PlaylistActions? = null,
    /** The artist, owner, publisher or station seed this page credits. */
    val credit: String = "",
    /** The album's release year, 0 when the provider reports none. */
    val year: Int = 0,
    /** What [credit] means, which decides the label the header puts in front of it. */
    val creditKind: CollectionCredit = CollectionCredit.Artist,
    val service: ServiceId = ServiceId.Local,
    /**
     * The page's total running time when a provider names it up front.
     *
     * It is never summed from [items]: a page holds one [CATALOG_PAGE_SIZE] batch and grows on Load
     * more, so a sum over what has arrived would read as the total and be wrong by pages. Null
     * means the service did not say; the header then leaves the fact out.
     */
    val totalDurationMs: Long? = null
) {
    val key: MediaKey get() = MediaKey(service, type.mediaType, id)
    val kind: MediaType get() = type.mediaType
}

/**
 * The playlist kind of [Collection]. Every provider pages a playlist's tracks and reports the same
 * facts about it, so the mapping lives here; only the id, names, artwork and action set are the
 * provider's own.
 */
fun playlistCollection(
    id: String,
    title: String,
    subtitle: String,
    items: List<MediaItem>,
    artUrl: String?,
    totalItems: Int,
    hasMore: Boolean,
    actions: PlaylistActions?,
    service: ServiceId,
    /** What the page credits; the subtitle doubles as the owner when a provider has no better. */
    credit: String = subtitle,
    totalDurationMs: Long? = null
): Collection = Collection(
    type = CollectionType.Playlist,
    id = id,
    title = title,
    subtitle = subtitle,
    credit = credit,
    creditKind = CollectionCredit.Owner,
    artRes = 0,
    items = items,
    artUrl = artUrl,
    totalItems = totalItems,
    hasMore = hasMore,
    saveable = false,
    playlistActions = actions,
    service = service,
    totalDurationMs = totalDurationMs
)

/**
 * The album kind of [Collection]. Providers that hold the album as one [Album] page its tracks
 * themselves and differ only in the page they already fetched, so the mapping from album facts to
 * a page lives here; Spotify builds the same shape from its own API objects instead.
 */
fun albumCollection(
    album: Album,
    items: List<MediaItem> = album.tracks,
    totalItems: Int = album.trackCount,
    hasMore: Boolean = false,
    service: ServiceId = album.service,
    totalDurationMs: Long? = null
): Collection = Collection(
    type = CollectionType.Album,
    id = album.id,
    title = album.title,
    subtitle = album.artist,
    credit = album.artist,
    year = album.year,
    artRes = album.artRes,
    items = items,
    artistId = album.artistId.takeIf { it.isNotEmpty() },
    artUrl = album.artUrl,
    totalItems = totalItems,
    hasMore = hasMore,
    saveable = true,
    service = service,
    totalDurationMs = totalDurationMs
)

/**
 * A radio station: its resolved tracks and, when the transport can report it, the playlist that
 * backs the station. Saving that playlist is how a station becomes a library playlist.
 */
data class Station(val tracks: List<Track>, val playlistId: String? = null)

/**
 * How many rows every catalog request and every on-screen list asks for. One batch size keeps
 * the list, the network and the local history in step: one page, then a Load more button.
 */
const val CATALOG_PAGE_SIZE = 32

/**
 * How many recent rows Home shows before the "Manage history" row. Deliberately smaller than a
 * catalog page: Home is a landing screen, and the full list has its own page.
 */
const val HOME_HISTORY_LIMIT = 16

/** How many playlist entries a provider scans at a time when it must find one by position. */
const val PLAYLIST_SCAN_PAGE_SIZE = 256

/** Artwork height providers request for rows; the UI never draws list covers larger than this. */
const val ARTWORK_MAX_HEIGHT = 600

/**
 * The square px size the artwork cache is asked for when the picture is not drawn as its own
 * row: the media session's large icon and the now-playing backdrop.
 *
 * One shared size means one fetch, one decode and one disk entry serve both — the backdrop is
 * blurred on API 31+, so it needs no more detail than the notification does.
 */
const val ARTWORK_CACHE_PX = 256

/** One page of a catalog list. [total] is null when the endpoint doesn't report it. */
data class Page<T>(
    val items: List<T> = emptyList(),
    val total: Int? = null,
    val hasMore: Boolean = false
) {
    companion object {
        fun <T> of(items: List<T>, offset: Int, limit: Int, total: Int? = null): Page<T> = Page(
            items = items,
            total = total,
            hasMore = if (total != null) offset + items.size < total else items.size >= limit
        )

        /**
         * A window an endpoint paged itself: [offset] and [total] are the server's own statement of
         * where this page sits, not a window Sidetrack asked for, so "is there more" is read off
         * them rather than off a requested limit.
         */
        fun <T> windowed(items: List<T>, offset: Int, total: Int): Page<T> = Page(
            items = items,
            total = total,
            hasMore = offset + items.size < total
        )
    }

    /** The same window with every row mapped. Paging is the endpoint's, so the window is kept. */
    fun <R> mapRows(transform: (T) -> R): Page<R> = Page(items.map(transform), total, hasMore)
}

/** Widens a page to the one entry type a library screen holds. */
fun <T : LibraryEntry> Page<T>.asEntries(): Page<LibraryEntry> = mapRows { it }

data class SearchResults(
    val tracks: List<Track> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val shows: List<Show> = emptyList()
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty() &&
        playlists.isEmpty() &&
        shows.isEmpty()
}

/**
 * The library's categories, in the order the category row draws them.
 *
 * The order is the app's, not the provider's: the first cell is always the flat list of tracks
 * (Liked Songs here, Tracks in search), then the shelves a listener uses every day. Search's row
 * follows it cell for cell, so stepping between the two screens never moves a category under the
 * user's cursor.
 *
 * [Audiobooks] is the service-aware last cell: a service that fills it (Jellyfin) draws it in the
 * Shows slot's place — see [categoryRow].
 */
enum class LibraryFilter {
    LikedSongs,
    Playlists,
    Albums,
    Artists,
    Shows,
    Audiobooks
}

/** The provider-side section a library category reads from. */
fun LibraryFilter.section(): LibrarySection = when (this) {
    LibraryFilter.LikedSongs -> LibrarySection.Liked
    LibraryFilter.Playlists -> LibrarySection.Playlists
    LibraryFilter.Albums -> LibrarySection.Albums
    LibraryFilter.Artists -> LibrarySection.Artists
    LibraryFilter.Shows -> LibrarySection.Shows
    LibraryFilter.Audiobooks -> LibrarySection.Audiobooks
}

/**
 * The category cells the row draws for a service, in row order, from the filters it supports:
 * Audiobooks appears only where the service fills it, and where it does, it takes the Shows
 * slot's place — no service has both, and the row keeps its cells without reflowing.
 */
fun Set<LibraryFilter>.categoryRow(): List<LibraryFilter> = LibraryFilter.entries.filter {
    it in this || (it == LibraryFilter.Shows && LibraryFilter.Audiobooks !in this)
}

/**
 * Search's five categories, in the same order as [LibraryFilter]: the flat result set, playlists,
 * albums, artists, shows. Both rows are drawn in declaration order, so the two lists are one
 * decision and `CategoryOrderTest` keeps them from drifting apart.
 */
enum class SearchScope {
    Tracks,
    Playlists,
    Albums,
    Artists,
    Shows
}

/**
 * Toggles one category of the search scope, but always keeps at least one: an empty set has no
 * result list to show, and the native catalog would read it as "search everything".
 */
fun toggledSearchScopes(current: Set<SearchScope>, scope: SearchScope): Set<SearchScope> = when {
    scope !in current -> current + scope
    current.size > 1 -> current - scope
    else -> current
}

enum class RepeatMode {
    Off,
    Context,
    Track
    ;

    fun next(): RepeatMode = when (this) {
        Off -> Context
        Context -> Track
        Track -> Off
    }
}

enum class AudioQuality(val bitrateKbps: Int) {
    Normal(96),
    High(160),
    VeryHigh(320)
    ;

    fun next(): AudioQuality = entries[(ordinal + 1) % entries.size]
}

/**
 * The ceiling to ask a server for: High leaves the choice to the server so an existing lossless
 * stream is not capped, while Normal and Max use the enum's ceilings.
 */
val AudioQuality.serverBitrateKbps: Int?
    get() = when (this) {
        AudioQuality.High -> null
        else -> bitrateKbps
    }
