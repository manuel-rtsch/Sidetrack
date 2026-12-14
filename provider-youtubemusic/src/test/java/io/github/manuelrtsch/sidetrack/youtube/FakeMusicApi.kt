package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.SearchScope

/**
 * A [MusicApi] that answers with queued pages and counts what it was asked.
 *
 * Each call consumes the next queued answer, which is what makes the token chain observable: a test
 * can assert both what the catalog returned and which token it asked with.
 */
internal class FakeMusicApi : MusicApi {
    val searchPages = mutableListOf<YouTubePage<YouTubeRow>>()
    val collectionPages = mutableListOf<YouTubeCollectionPage>()
    val radioPages = mutableListOf<YouTubePage<YouTubeTrack>>()
    val libraryPages = mutableListOf<YouTubePage<YouTubeRow>>()
    var artistPage: YouTubeArtistPage? = null
    var stream: YouTubeStream? = null
    var failure: Exception? = null
    var resolved: String? = null

    val searchCalls = mutableListOf<Pair<SearchScope, String?>>()
    val collectionCalls = mutableListOf<Pair<String, String?>>()
    val radioCalls = mutableListOf<YouTubeStation>()
    val libraryCalls = mutableListOf<Pair<LibrarySection, String?>>()
    var artistCalls: Int = 0
        private set

    override suspend fun search(
        query: String,
        scope: SearchScope,
        continuation: String?
    ): YouTubePage<YouTubeRow> {
        failure?.let { throw it }
        searchCalls += scope to continuation
        return searchPages.removeFirstOrNull() ?: YouTubePage()
    }

    override suspend fun collection(
        browseId: String,
        continuation: String?
    ): YouTubeCollectionPage {
        failure?.let { throw it }
        collectionCalls += browseId to continuation
        return collectionPages.removeFirstOrNull() ?: YouTubeCollectionPage(null, YouTubePage())
    }

    override suspend fun artist(browseId: String): YouTubeArtistPage? {
        failure?.let { throw it }
        artistCalls++
        return artistPage
    }

    override suspend fun radio(
        station: YouTubeStation,
        continuation: String?
    ): YouTubePage<YouTubeTrack> {
        failure?.let { throw it }
        radioCalls += station
        return radioPages.removeFirstOrNull() ?: YouTubePage()
    }

    override suspend fun library(
        section: LibrarySection,
        continuation: String?
    ): YouTubePage<YouTubeRow> {
        failure?.let { throw it }
        libraryCalls += section to continuation
        return libraryPages.removeFirstOrNull() ?: YouTubePage()
    }

    val writes = mutableListOf<String>()

    /** One collection page carrying [tracks], for the writes that need the entry ids a page prints. */
    fun pageOf(vararg tracks: YouTubeTrack) =
        YouTubeCollectionPage(null, YouTubePage(tracks.toList()))

    override suspend fun setSaved(videoId: String, saved: Boolean) {
        failure?.let { throw it }
        writes += "saved $videoId=$saved"
    }

    override suspend fun setFollowed(channelId: String, followed: Boolean) {
        writes += "followed $channelId=$followed"
    }

    override suspend fun createPlaylist(title: String): String? {
        failure?.let { throw it }
        writes += "created $title"
        return "PLnew"
    }

    override suspend fun addToPlaylist(playlistId: String, videoId: String) {
        failure?.let { throw it }
        writes += "added $videoId to $playlistId"
    }

    override suspend fun removeFromPlaylist(
        playlistId: String,
        videoId: String,
        setVideoId: String
    ) {
        failure?.let { throw it }
        writes += "removed $videoId ($setVideoId) from $playlistId"
    }

    override suspend fun renamePlaylist(playlistId: String, title: String) {
        failure?.let { throw it }
        writes += "renamed $playlistId=$title"
    }

    override suspend fun deletePlaylist(playlistId: String) {
        failure?.let { throw it }
        writes += "deleted $playlistId"
    }

    var resolvedQuality: AudioQuality? = null

    override suspend fun resolve(videoId: String, quality: AudioQuality): YouTubeStream {
        resolved = videoId
        resolvedQuality = quality
        failure?.let { throw it }
        return stream
            ?: YouTubeStream(
                videoId,
                null,
                "none",
                null,
                null,
                null,
                "none",
                null,
                "no playable stream"
            )
    }

    override fun close() = Unit
}
