package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource

/**
 * The YouTube Music catalog against a faked API: what a row becomes, how the token chain pages, what
 * the catalog refuses to claim, and how a request failure reaches the UI.
 *
 * Everything here is the part that would otherwise only be observable on a phone with a network. The
 * paging tests matter most: YouTube Music pages by continuation token, so an offset is not a
 * parameter, it is a walk the catalog has to remember having done.
 */
internal abstract class YouTubeMusicCatalogTestBase {
    protected val api = FakeMusicApi()
    protected val catalog = YouTubeMusicCatalog { api }

    /** The same fake, read as a session that carries an account: the library needs one. */
    protected val accountLibrary = YouTubeMusicCatalog(hasAccount = { true }, api = { api })

    protected val row = YouTubeTrack(
        videoId = "dQw4w9WgXcQ",
        title = "ROYGBIV",
        artist = "Boards of Canada",
        album = "Music Has the Right to Children",
        durationText = "4:06",
        artUrl = "https://lh3.googleusercontent.com/cover",
        artistBrowseId = "UCboards",
        albumBrowseId = "MPREbroys"
    )

    protected fun track() = Track(
        id = "dQw4w9WgXcQ",
        title = "ROYGBIV",
        artist = "Boards of Canada",
        artistId = "Boards of Canada",
        albumId = "",
        artRes = 0,
        durationMs = 246_000L,
        service = ServiceId.YouTubeMusic
    )

    protected fun stream(url: String?, note: String = "") = YouTubeStream(
        videoId = "dQw4w9WgXcQ",
        source = url?.let { PlaybackSource(id = "dQw4w9WgXcQ", uri = it) },
        transport = if (url == null) "none" else "direct",
        mimeType = "audio/webm",
        codecs = "opus",
        bitrate = 146_000,
        clientName = "VISIONOS",
        expiresInSeconds = 21_600,
        note = note
    )

    /** The failure the UI would map to copy, or a failed assertion when nothing was thrown. */
    protected suspend fun serviceFailure(block: suspend () -> Unit): ServiceException {
        try {
            block()
        } catch (e: ServiceException) {
            return e
        }
        throw AssertionError("expected a ServiceException")
    }

    /** The duration mapping is the catalog's own, so it is checked through the public read. */
    protected suspend fun durationOf(text: String?): Long {
        api.searchPages.clear()
        api.searchPages += YouTubePage(listOf(YouTubeRow.Song(row.copy(durationText = text))))
        return catalog.search(
            "roygbiv+$text",
            setOf(SearchScope.Tracks),
            0,
            20
        ).tracks.single().durationMs
    }
}
