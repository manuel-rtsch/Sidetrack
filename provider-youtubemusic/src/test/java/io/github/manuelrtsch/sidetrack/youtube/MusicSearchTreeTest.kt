package io.github.manuelrtsch.sidetrack.youtube

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the renderer walk the provider depends on.
 *
 * The fixture is a hand-cut copy of the shape a music search answers with, not a recorded
 * response, so it keeps saying what the parser expects rather than what YouTube happened to send
 * on the day it was captured. The live shape is the opt-in `InnerTubeMusicApiIntegrationTest`.
 */
class MusicSearchTreeTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `reads title, artist, album and duration from the flex columns`() {
        val tracks = MusicSearchTree.tracks(json.parseToJsonElement(SHELF))

        assertEquals(1, tracks.size)
        val track = tracks.single()
        assertEquals("ROYGBIV", track.title)
        assertEquals("Boards of Canada", track.artist)
        assertEquals("Music Has the Right to Children", track.album)
        assertEquals("4:06", track.durationText)
        assertEquals("dQw4w9WgXcQ", track.videoId)
    }

    @Test
    fun `drops rows with no video id and keeps the first of a duplicate`() {
        val tracks = MusicSearchTree.tracks(json.parseToJsonElement(TWO_ROWS_ONE_UNPLAYABLE))

        assertEquals(listOf("first"), tracks.map(YouTubeTrack::videoId))
    }

    @Test
    fun `unescapes the entities YouTube puts in a run`() {
        val track = MusicSearchTree.tracks(json.parseToJsonElement(ESCAPED_ARTIST)).single()

        assertEquals("Simon & Garfunkel", track.artist)
        assertEquals("The Boxer", track.title)
    }

    @Test
    fun `honours the limit`() {
        val tracks = MusicSearchTree.tracks(json.parseToJsonElement(TWO_ROWS_ONE_UNPLAYABLE), limit = 1)

        assertEquals(1, tracks.size)
    }

    @Test
    fun `reads the continuation token, and finds none when the shelf ended`() {
        assertEquals("next-page", MusicSearchTree.continuation(json.parseToJsonElement(SHELF)))
        assertNull(MusicSearchTree.continuation(json.parseToJsonElement(TWO_ROWS_ONE_UNPLAYABLE)))
    }

    @Test
    fun `survives a response that is not a search at all`() {
        assertTrue(MusicSearchTree.tracks(json.parseToJsonElement("""{"contents":{}}""")).isEmpty())
    }

    private companion object {
        const val SHELF = """
        {
          "contents": {
            "sectionListRenderer": {
              "contents": [{
                "musicShelfRenderer": {
                  "contents": [{
                    "musicResponsiveListItemRenderer": {
                      "playlistItemData": { "videoId": "dQw4w9WgXcQ" },
                      "flexColumns": [
                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [
                          { "text": "ROYGBIV" }
                        ] } } },
                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [
                          { "text": "Boards of Canada" },
                          { "text": " • " },
                          { "text": "Music Has the Right to Children" },
                          { "text": " • " },
                          { "text": "4:06" }
                        ] } } }
                      ]
                    }
                  }],
                  "continuations": [{ "nextContinuationData": { "continuationCommand": { "token": "next-page" } } }]
                }
              }]
            }
          }
        }
        """

        const val ESCAPED_ARTIST = """
        {
          "musicResponsiveListItemRenderer": {
            "playlistItemData": { "videoId": "boxer" },
            "flexColumns": [
              { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "The Boxer" }] } } },
              { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [
                { "text": "Simon &amp; Garfunkel" },
                { "text": " & " },
                { "text": "3:07" }
              ] } } }
            ]
          }
        }
        """

        const val TWO_ROWS_ONE_UNPLAYABLE = """
        {
          "musicResponsiveListItemRenderer": {
            "playlistItemData": { "videoId": "first" },
            "flexColumns": [
              { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "One" }] } } },
              { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "An artist" }] } } }
            ]
          },
          "also": {
            "musicResponsiveListItemRenderer": {
              "flexColumns": [
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Two" }] } } }
              ]
            }
          },
          "and": {
            "musicResponsiveListItemRenderer": {
              "playlistItemData": { "videoId": "first" },
              "flexColumns": [
                { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "One again" }] } } }
              ]
            }
          }
        }
        """
    }
}
