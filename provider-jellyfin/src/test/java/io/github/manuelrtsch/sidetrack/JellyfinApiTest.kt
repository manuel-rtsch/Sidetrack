package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.Chapter
import io.github.manuelrtsch.sidetrack.data.JellyfinKind
import io.github.manuelrtsch.sidetrack.data.PlaylistEntry
import io.github.manuelrtsch.sidetrack.data.jellyfinMusicProfile
import io.github.manuelrtsch.sidetrack.data.resolvePlaylistEntry
import io.github.manuelrtsch.sidetrack.data.toHint
import io.github.manuelrtsch.sidetrack.data.toItem
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.SearchHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the SDK-to-neutral mapping and the music device profile. No server and no `Context`: the
 * generated models are plain data classes, so a hand-written DTO is enough.
 */
class JellyfinApiTest {
    /**
     * `GET /Items/{trackId}/Images/Primary` answers 404 on 12.4: a track has no picture of its own
     * and the server reports the album's tag beside the album id. Pointing the row at its own id
     * left every track — artist top tracks, album pages, the queue, the notification — on the album
     * placeholder while the album header above them showed the same cover.
     */
    @Test fun `a track without its own image borrows the album's artwork`() {
        val track = BaseItemDto(
            id = uuid("11111111-1111-1111-1111-111111111111"),
            type = BaseItemKind.AUDIO,
            name = "Night Signals",
            albumId = uuid("22222222-2222-2222-2222-222222222222"),
            album = "Signals",
            imageTags = emptyMap(),
            albumPrimaryImageTag = "tag-album"
        ).toItem()

        assertEquals("tag-album", track.imageTag)
        assertEquals("22222222-2222-2222-2222-222222222222", track.imageItemId)
        assertEquals("22222222-2222-2222-2222-222222222222", track.artItemId)
    }

    @Test fun `a track with its own image keeps asking for itself`() {
        val track = BaseItemDto(
            id = uuid("11111111-1111-1111-1111-111111111111"),
            type = BaseItemKind.AUDIO,
            name = "Night Signals",
            albumId = uuid("22222222-2222-2222-2222-222222222222"),
            imageTags = mapOf(ImageType.PRIMARY to "tag-own"),
            albumPrimaryImageTag = "tag-album"
        ).toItem()

        assertEquals("tag-own", track.imageTag)
        assertEquals("11111111-1111-1111-1111-111111111111", track.artItemId)
    }

    @Test fun `a search hint keeps the artwork item id it points at`() {
        val hint = SearchHint(
            itemId = uuid("55555555-5555-5555-5555-555555555555"),
            id = uuid("55555555-5555-5555-5555-555555555555"),
            name = "Night Signals",
            type = BaseItemKind.AUDIO,
            albumId = uuid("22222222-2222-2222-2222-222222222222"),
            albumArtist = "Aurora Vale",
            artists = listOf("Aurora Vale"),
            runTimeTicks = 180_000_000L,
            primaryImageTag = "hint-tag",
            thumbImageItemId = "66666666-6666-6666-6666-666666666666"
        ).toHint()

        assertEquals(JellyfinKind.Audio, hint.kind)
        assertEquals("hint-tag", hint.imageTag)
        assertEquals("66666666-6666-6666-6666-666666666666", hint.imageItemId)
        assertEquals("22222222-2222-2222-2222-222222222222", hint.albumId)
    }

    @Test fun `a search hint falls back to the thumbnail tag the server sends`() {
        val hint = SearchHint(
            itemId = uuid("55555555-5555-5555-5555-555555555555"),
            id = uuid("55555555-5555-5555-5555-555555555555"),
            name = "Night Signals",
            type = BaseItemKind.AUDIO,
            artists = listOf("Aurora Vale"),
            thumbImageTag = "thumb-tag",
            thumbImageItemId = "66666666-6666-6666-6666-666666666666"
        ).toHint()

        assertEquals("thumb-tag", hint.imageTag)
        assertEquals("66666666-6666-6666-6666-666666666666", hint.imageItemId)
    }

    @Test fun `the music profile advertises direct play and states a bitrate ceiling`() {
        val capped = jellyfinMusicProfile(96_000)
        assertEquals(96_000, capped.maxStreamingBitrate)
        assertEquals(96_000, capped.maxStaticMusicBitrate)
        assertEquals(true, capped.directPlayProfiles.any { it.container == "flac" })
        assertEquals(true, capped.directPlayProfiles.any { it.container == "mp3" })
        // Audiobook containers must direct-play: a transcode fallback is an unseekable stream.
        // m4b must be a wildcard-codec match: books carry aac or mp3 audio inside the container.
        assertEquals(
            true,
            capped.directPlayProfiles.any {
                it.container == "m4b" &&
                    it.audioCodec == ""
            }
        )
        assertEquals("mp3", capped.transcodingProfiles.single().container)

        // "High" leaves the cap to the server, but the profile still states a ceiling (D4).
        val uncapped = jellyfinMusicProfile(null)
        assertEquals(1_411_200, uncapped.maxStreamingBitrate)
        assertNull(uncapped.musicStreamingTranscodingBitrate)
    }

    @Test fun `quality maps the way Navidrome's does`() {
        assertEquals(AudioQuality.Normal.bitrateKbps, AudioQuality.Normal.serverBitrateKbps)
        assertNull(AudioQuality.High.serverBitrateKbps)
        assertEquals(AudioQuality.VeryHigh.bitrateKbps, AudioQuality.VeryHigh.serverBitrateKbps)
    }

    /**
     * The removal scan used to stop after 500 entries and then remove by the *media item id*, which
     * removes nothing — or, on a collision, the wrong entry. A playlist longer than one page could
     * not be edited from its tail at all. This walks 1,200 entries with two pages of 200 in front.
     */
    @Test fun `a playlist entry past the first pages is still found`() = runTest {
        val entries = List(1_200) { PlaylistEntry(entryId = "entry-$it", itemId = "item-$it") }
        val requested = mutableListOf<Int>()

        val resolved =
            resolvePlaylistEntry(itemId = "item-1150", index = null, pageSize = 200) {
                    start,
                    limit
                ->
                requested += start
                entries.drop(start).take(limit)
            }

        assertEquals("entry-1150", resolved)
        // Six pages to reach it, then one empty page: a page that is exactly full cannot be told
        // from the last one, so the scan has to ask once more. Only an unnamed removal gets there —
        // a named row returns from the page that holds it.
        assertEquals(listOf(0, 200, 400, 600, 800, 1000, 1200), requested)
    }

    @Test fun `the row the caller named decides which duplicate is removed`() = runTest {
        val entries = listOf(
            PlaylistEntry("entry-a1", "item-a"),
            PlaylistEntry("entry-b", "item-b"),
            PlaylistEntry("entry-a2", "item-a")
        )

        assertEquals(
            "entry-a1",
            resolvePlaylistEntry("item-a", index = 0, pageSize = 200) { _, _ ->
                entries
            }
        )
        assertEquals(
            "entry-a2",
            resolvePlaylistEntry("item-a", index = 2, pageSize = 200) { _, _ ->
                entries
            }
        )
    }

    @Test fun `without an index the last match wins, because an append leaves its copy at the end`() =
        runTest {
            val entries = listOf(
                PlaylistEntry("entry-a1", "item-a"),
                PlaylistEntry("entry-b", "item-b"),
                PlaylistEntry("entry-a2", "item-a")
            )

            assertEquals(
                "entry-a2",
                resolvePlaylistEntry("item-a", index = null, pageSize = 200) {
                        _,
                        _
                    ->
                    entries
                }
            )
        }

    @Test fun `a stale index is not trusted, and a missing item resolves to nothing`() = runTest {
        val entries = listOf(
            PlaylistEntry("entry-a1", "item-a"),
            PlaylistEntry("entry-b", "item-b")
        )

        // index 1 now holds item-b, so the named row no longer describes item-a.
        assertEquals(
            "entry-a1",
            resolvePlaylistEntry("item-a", index = 1, pageSize = 200) { _, _ ->
                entries
            }
        )
        assertNull(
            resolvePlaylistEntry("item-gone", index = null, pageSize = 200) { _, _ ->
                entries
            }
        )
    }

    /**
     * An `AudioBook` reads as the kind it is heard as: a track. The dedicated Audiobooks category
     * and the Tracks search scope both list them through the same track-shaped path.
     */
    @Test fun `an audiobook maps onto the audio kind so it plays like a track`() {
        val book = BaseItemDto(
            id = uuid("88888888-8888-8888-8888-888888888888"),
            type = BaseItemKind.AUDIO_BOOK,
            name = "Perry Rhodan Neo 393: Sternendämmerung"
        ).toItem()

        assertEquals(JellyfinKind.Audio, book.kind)
    }

    /**
     * Chapters are item metadata: `GET /Items?includeItemTypes=AudioBook` answers none unless
     * `fields=Chapters` is asked (measured on 12.4), so the list queries carry the field and the
     * mapping turns `ChapterInfo` into the neutral chapter in ticks-to-milliseconds and start order.
     */
    @Test fun `chapters map from ticks in start order with no title when unnamed`() {
        // `imageDateModified` is required by the generated model but the mapping reads ticks and
        // names alone, so it is a placeholder here.
        val book = BaseItemDto(
            id = uuid("88888888-8888-8888-8888-888888888888"),
            type = BaseItemKind.AUDIO_BOOK,
            name = "Perry Rhodan Neo 393: Sternendämmerung",
            chapters = listOf(
                ChapterInfo(
                    startPositionTicks = 600_000_000L,
                    name = "Track 02",
                    imageDateModified = LocalDateTime.of(2024, 1, 1, 0, 0)
                ),
                ChapterInfo(
                    startPositionTicks = 0L,
                    name = "Track 01",
                    imageDateModified = LocalDateTime.of(2024, 1, 1, 0, 0)
                ),
                ChapterInfo(
                    startPositionTicks = 1_200_000_000L,
                    imageDateModified = LocalDateTime.of(2024, 1, 1, 0, 0)
                )
            )
        ).toItem()

        assertEquals(
            listOf(
                Chapter(0L, "Track 01"),
                Chapter(60_000L, "Track 02"),
                Chapter(120_000L, "")
            ),
            book.chapters
        )
    }

    @Test fun `an item without chapters carries none`() {
        val track = BaseItemDto(
            id = uuid("11111111-1111-1111-1111-111111111111"),
            type = BaseItemKind.AUDIO,
            name = "Night Signals"
        ).toItem()

        assertTrue(track.chapters.isEmpty())
    }

    @Test fun `an unknown item kind is not mistaken for a music type`() {
        val item = BaseItemDto(
            id = uuid("77777777-7777-7777-7777-777777777777"),
            type = BaseItemKind.MOVIE,
            name = "A film"
        ).toItem()

        assertEquals(JellyfinKind.Other, item.kind)
        assertNotNull(item.id)
    }

    private fun uuid(value: String): UUID = UUID.fromString(value)
}
