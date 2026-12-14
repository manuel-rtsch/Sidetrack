package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.KnownServices
import io.github.manuelrtsch.sidetrack.data.SpotifyLibraryWriter
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaLibraryWriter
import io.github.manuelrtsch.sidetrack.data.serviceChoice
import io.github.manuelrtsch.sidetrack.playback.PlaybackEngine
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import io.github.manuelrtsch.sidetrack.test.spotify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicServiceTest {
    @Test fun `the picker offers every service this build can provision`() {
        assertEquals(
            listOf(
                ServiceId.Device,
                ServiceId.Jellyfin,
                ServiceId.Navidrome,
                ServiceId.NextcloudMusic,
                ServiceId.Plex,
                ServiceId.Subsonic,
                ServiceId.Spotify,
                ServiceId.YouTubeMusic
            ),
            KnownServices.map { it.id }
        )
        // The label comes from the provider's own constant, so the picker cannot drift from it.
        assertEquals("Spotify", KnownServices.first { it.id == ServiceId.Spotify }.displayName)
        assertEquals("Navidrome", KnownServices.first { it.id == ServiceId.Navidrome }.displayName)
        assertEquals(
            "Nextcloud Music",
            KnownServices.first {
                it.id == ServiceId.NextcloudMusic
            }.displayName
        )
        assertEquals("Subsonic", KnownServices.first { it.id == ServiceId.Subsonic }.displayName)
        assertEquals("Jellyfin", KnownServices.first { it.id == ServiceId.Jellyfin }.displayName)
        assertEquals("Local library", KnownServices.first { it.id == ServiceId.Device }.displayName)
        assertEquals(
            "YouTube Music",
            KnownServices.first {
                it.id == ServiceId.YouTubeMusic
            }.displayName
        )
        // The picker groups by where the music lives — device, self-hosted, managed — and each
        // group reads A–Z. Within a group the labels sort by what the row renders.
        val groups = listOf(
            listOf(ServiceId.Device),
            listOf(
                ServiceId.Jellyfin,
                ServiceId.Navidrome,
                ServiceId.NextcloudMusic,
                ServiceId.Plex,
                ServiceId.Subsonic
            ),
            listOf(ServiceId.Spotify, ServiceId.YouTubeMusic)
        )
        groups.forEach { group ->
            val labels = KnownServices.filter { it.id in group }.map { it.displayName }
            assertEquals(labels.sortedBy { it.lowercase() }, labels)
        }
        assertNull(serviceChoice(ServiceId("unknown")))
    }

    @Test fun `the picker offers Jellyfin once its runtime can sign in`() {
        val choice = serviceChoice(ServiceId.Jellyfin)
        assertEquals("Jellyfin", choice?.displayName)
        assertEquals(ServiceId.Jellyfin, choice?.id)
    }

    @Test fun `the picker offers Plex with a browser sign-in`() {
        val choice = serviceChoice(ServiceId.Plex)
        assertEquals("Plex", choice?.displayName)
        assertEquals(ServiceId.Plex, choice?.id)
    }

    @Test fun `Spotify does not yet advertise playlist creation until its transport lands`() {
        assertTrue(!ServiceCapabilities.All.supportsPlaylistCreate)
    }

    @Test fun `Spotify catalog adapter maps neutral sections and keys`() = runTest {
        val catalog = SpotifyMediaCatalog(MockSpotifyDataSource)

        val liked = catalog.library(LibrarySection.Liked, 0, 5)
        assertTrue(liked.items.isNotEmpty())
        assertTrue(liked.items.all { it is Track })

        val album = catalog.collection(MediaKey.spotify(MediaType.Album, "night_signals"), 0, 5)!!
        assertEquals(MediaType.Album, album.kind)
        assertEquals("Night Signals", album.title)

        val artist = catalog.artist(MediaKey.spotify(MediaType.Artist, "aurora"))!!
        assertEquals("Aurora Vale", artist.name)

        val albums = catalog.albums(artist.key, 0, 5)
        assertTrue(albums.items.any { it.id == "night_signals" })

        val search = catalog.search("aurora", setOf(SearchScope.Tracks), 0, 5)
        assertTrue(search.tracks.isNotEmpty())
    }

    @Test fun `Spotify writer adapter maps neutral saves and playlist edits`() = runTest {
        val writer = RecordingWriter()
        val adapter = SpotifyMediaLibraryWriter(writer)
        val track = Track(
            id = "t1",
            title = "Track",
            artist = "Artist",
            artistId = "a1",
            albumId = "al1",
            artRes = 0,
            durationMs = 1_000L,
            uri = "spotify:track:t1"
        )

        adapter.setSaved(track.key, true)
        adapter.setSaved(MediaKey.spotify(MediaType.Album, "al1"), true)
        adapter.setFollowed(MediaKey.spotify(MediaType.Artist, "a1"), true)
        adapter.addToPlaylist(MediaKey.spotify(MediaType.Playlist, "p1"), track)
        adapter.removeFromPlaylist(MediaKey.spotify(MediaType.Playlist, "p1"), track)

        assertEquals(listOf("t1" to true), writer.savedTracks)
        assertEquals(listOf(CollectionType.Album to ("al1" to true)), writer.savedCollections)
        assertEquals(listOf("a1" to true), writer.followedArtists)
        assertEquals(listOf("p1" to "spotify:track:t1"), writer.added)
        assertEquals(listOf("p1" to "spotify:track:t1"), writer.removed)
    }

    private class RecordingWriter : SpotifyLibraryWriter {
        val savedTracks = mutableListOf<Pair<String, Boolean>>()
        val savedCollections = mutableListOf<Pair<CollectionType, Pair<String, Boolean>>>()
        val followedArtists = mutableListOf<Pair<String, Boolean>>()
        val added = mutableListOf<Pair<String, String>>()
        val removed = mutableListOf<Pair<String, String>>()

        override suspend fun isTrackSaved(id: String): Boolean? = null
        override suspend fun isSaved(type: CollectionType, id: String): Boolean? = null
        override suspend fun isArtistFollowed(id: String): Boolean? = null

        override suspend fun setTrackSaved(id: String, saved: Boolean) {
            savedTracks += id to saved
        }

        override suspend fun setSaved(type: CollectionType, id: String, saved: Boolean) {
            savedCollections += type to (id to saved)
        }

        override suspend fun setArtistFollowed(id: String, followed: Boolean) {
            followedArtists += id to followed
        }

        override suspend fun addToPlaylist(playlistId: String, uri: String): Int? {
            added += playlistId to uri
            return 0
        }

        override suspend fun removeFromPlaylist(playlistId: String, uri: String) {
            removed += playlistId to uri
        }
    }
}
