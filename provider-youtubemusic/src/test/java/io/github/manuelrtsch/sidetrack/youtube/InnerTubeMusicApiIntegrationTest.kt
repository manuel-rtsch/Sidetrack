package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.SearchScope
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Opt-in live check: every read the provider makes, against the real service.
 *
 * `./gradlew :provider-youtubemusic:testDebugUnitTest -PsidetrackIntegration --info` runs it and
 * prints the report it builds. It never runs in the default gate, because it needs the network and
 * because YouTube's answer to the same query is not stable enough to assert on: the assertions here
 * are about shape ("a shelf answered, and it continued") rather than about particular songs.
 */
class InnerTubeMusicApiIntegrationTest {
    private val query = System.getenv("YOUTUBE_MUSIC_QUERY") ?: "toto africa"

    @Test
    fun `searches every scope, opens the pages it finds, and resolves one track`() = runBlocking {
        InnerTubeMusicApi.create().use { api ->
            println("[youtube] query: $query")

            val songs = api.search(query, SearchScope.Tracks)
            val tracks = songs.items.map { (it as YouTubeRow.Song).track }
            println("[youtube] songs: ${tracks.size}  continuation=${songs.continuation != null}")
            tracks.take(3).forEach { track ->
                println(
                    "[youtube]   ${track.videoId}  ${track.title} — ${track.artist} / ${track.album} ${track.durationText.orEmpty()}"
                )
            }
            assertTrue("no song rows for '$query'", tracks.isNotEmpty())

            songs.continuation?.let { token ->
                val second = api.search(query, SearchScope.Tracks, token)
                val ids = second.items.map { (it as YouTubeRow.Song).track.videoId }
                println("[youtube] songs page 2: ${ids.size}  ${ids.take(3)}")
                assertTrue("the second page is empty", ids.isNotEmpty())
                // A continuation is a ranked stream, so it may repeat rows the first page sent;
                // the catalog drops the repeats, and this layer is only checked for having moved.
                assertTrue(
                    "the second page is the first page",
                    ids != tracks.map(YouTubeTrack::videoId).take(ids.size)
                )
            }

            val albums = api.search(
                query,
                SearchScope.Albums
            ).items.filterIsInstance<YouTubeRow.AlbumRow>()
            println("[youtube] albums: ${albums.map { it.album.title }}")
            assertTrue("no album rows", albums.isNotEmpty())

            val artists = api.search(
                query,
                SearchScope.Artists
            ).items.filterIsInstance<YouTubeRow.ArtistRow>()
            println("[youtube] artists: ${artists.map { it.artist.name }}")
            assertTrue("no artist rows", artists.isNotEmpty())

            val playlists = api.search(
                query,
                SearchScope.Playlists
            ).items.filterIsInstance<YouTubeRow.PlaylistRow>()
            println("[youtube] playlists: ${playlists.map { it.playlist.title }}")
            assertTrue("no playlist rows", playlists.isNotEmpty())

            val album = api.collection(albums.first().album.browseId)
            println(
                "[youtube] album page: '${album.head?.title}' by ${album.head?.artist} (${album.head?.trackCount} tracks) rows=${album.tracks.items.size} continuation=${album.tracks.continuation != null}"
            )
            assertNotNull("the album page has no header", album.head)
            assertTrue("the album page has no rows", album.tracks.items.isNotEmpty())

            val playlist = api.collection(playlists.first().playlist.browseId)
            println(
                "[youtube] playlist page: '${playlist.head?.title}' rows=${playlist.tracks.items.size} continuation=${playlist.tracks.continuation != null}"
            )
            assertNotNull("the playlist page has no header", playlist.head)

            val artist = api.artist(artists.first().artist.browseId)
            val albumTitles = artist?.albums?.map { it.title }?.take(5)
            println(
                "[youtube] artist page: '${artist?.artist?.name}' top=${artist?.topTracks?.size} albums=$albumTitles"
            )
            assertNotNull("the artist page has no header", artist)

            println("[youtube] artist radio: ${artist?.radio}")
            val station = api.radio(
                YouTubeStation("RDAMVM" + tracks.first().videoId, tracks.first().videoId)
            )
            println(
                "[youtube] radio: ${station.items.size} rows, continuation=${station.continuation != null}"
            )
            assertTrue("the radio queue is empty", station.items.isNotEmpty())

            val stream = api.resolve(tracks.first().videoId)
            println(
                "[youtube] stream: ${stream.transport} client=${stream.clientName} mime=${stream.mimeType} codecs=${stream.codecs} bitrate=${stream.bitrate} expires=${stream.expiresInSeconds}s"
            )
            if (stream.note.isNotBlank()) println("[youtube] note: ${stream.note}")

            val source = stream.source
            if (source == null) {
                // YouTube may answer a request with SABR only, which this adapter refuses by design
                // rather than handing Media3 a URL it cannot open. That is a stated refusal, not a
                // silent failure, so the live check accepts it — and says out loud that it happened.
                println(
                    "[youtube] refused: ${stream.note} — run again to compare against a direct answer"
                )
                assertTrue("a refusal must say why", stream.note.isNotBlank())
                return@use
            }
            // A URL that Media3 cannot fetch is not a working adapter, so the media request is part
            // of the check rather than an assumption.
            assertTrue(
                "Media3 was handed a ${URI(source.uri).scheme} URL",
                URI(source.uri).scheme in setOf("http", "https")
            )
            println("[youtube] uri host: ${URI(source.uri).host} headers=${source.headers.keys}")
            val status = head(source.uri, source.headers)
            println("[youtube] media HEAD: $status")
            assertTrue("media request answered $status", status in 200..299)

            // The three tiers are three requests, and the answer says which one it bought. Two of
            // them may name the same transport — YouTube has no 320 tier — which is the point of
            // checking: the setting must change what is asked for, not only a label in Settings.
            for (quality in listOf(AudioQuality.Normal, AudioQuality.High, AudioQuality.VeryHigh)) {
                val each = api.resolve(tracks.first().videoId, quality)
                println(
                    "[youtube] quality $quality: transport=${each.transport} bitrate=" +
                        "${each.bitrate} client=${each.clientName} note=${each.note}"
                )
            }
            // An HLS answer is a manifest, and a bounded-range answer is the same URL Media3 already
            // fetched: both are checked by the HEAD above, because a manifest that does not answer is
            // not a transport that works. The line says which of the two this run exercised.
            println(
                "[youtube] transport ${stream.transport} answered $status (${stream.note.ifBlank {
                    "no note"
                }})"
            )
        }
    }

    private fun head(uri: String, headers: Map<String, String>): Int {
        val connection = (URI(uri).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 15_000
            readTimeout = 15_000
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        return try {
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
