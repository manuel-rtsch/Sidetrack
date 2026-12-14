package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.QueueRepository
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueRepositoryTest {
    private val tracks = listOf(
        track("a"),
        track("b"),
        track("c"),
        track("d")
    )

    @Test fun `a collection tap records the page it started from`() {
        val queue = QueueRepository(Random(1))
        val album = MediaKey(ServiceId.Spotify, MediaType.Album, "album-1")
        queue.play(tracks, 1, album)

        assertEquals(album, queue.snapshot.origin)
    }

    @Test fun `a single picked track has no origin`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 1, MediaKey(ServiceId.Spotify, MediaType.Album, "album-1"))
        queue.playNow(track("z"))

        assertNull(queue.snapshot.origin)
    }

    @Test fun `stopping clears the origin with the queue`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 1, MediaKey(ServiceId.Spotify, MediaType.Album, "album-1"))
        queue.stop()

        assertNull(queue.snapshot.origin)
    }

    @Test fun `a row tap on the page keeps the page the queue came from`() {
        val queue = QueueRepository(Random(1))
        val playlist = MediaKey(ServiceId.Spotify, MediaType.Playlist, "pl-1")
        queue.play(tracks, 0, playlist)
        queue.playNow(tracks[2])

        assertEquals(playlist, queue.snapshot.origin)
        assertEquals(tracks, queue.snapshot.context)
    }

    @Test fun `a row tap from another screen drops a page it does not belong to`() {
        val queue = QueueRepository(Random(1))
        val playlist = MediaKey(ServiceId.Spotify, MediaType.Playlist, "pl-1")
        queue.play(tracks, 0, playlist)
        queue.playNow(track("z"))

        // No page owns this queue any more, so its tile must show Play instead of Pause.
        assertNull(queue.snapshot.origin)
        assertEquals(listOf("z"), queue.snapshot.context.map { it.id })
    }

    @Test fun `a row tap on a page records that page as the origin`() {
        val queue = QueueRepository(Random(1))
        val playlist = MediaKey(ServiceId.Spotify, MediaType.Playlist, "pl-1")
        queue.play(tracks, 0, MediaKey(ServiceId.Spotify, MediaType.Album, "album-1"))

        queue.playNow(tracks[2], playlist)

        // The queue tail is still the user's, but the page the track was tapped on is what the
        // library should mark as playing.
        assertEquals(playlist, queue.snapshot.origin)
        // The picked occurrence leaves the tail; the rest of the user's queue stays.
        assertEquals(listOf("b", "d"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `tapping the playing row again adopts its page without a queue change`() {
        val queue = QueueRepository(Random(1))
        val playlist = MediaKey(ServiceId.Spotify, MediaType.Playlist, "pl-1")
        queue.play(tracks, 1)
        val before = queue.snapshot

        queue.playNow(tracks[1], playlist)

        assertEquals(playlist, queue.snapshot.origin)
        assertEquals(before.copy(origin = playlist), queue.snapshot)
    }

    @Test fun `moving through the queue keeps the origin it was started from`() {
        val queue = QueueRepository(Random(1))
        val album = MediaKey(ServiceId.Spotify, MediaType.Album, "album-1")
        queue.play(tracks, 0, album)
        queue.next(auto = true)

        assertEquals(album, queue.snapshot.origin)
    }

    @Test fun `play from a row replaces the queue and records the previous item`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.play(tracks, 2)

        assertEquals("c", queue.snapshot.current?.id)
        assertEquals(listOf("d"), queue.snapshot.upcoming.map { it.id })
        // The rows above the tap become the way back, most recent first: b, then a.
        assertEquals(listOf("b", "a"), queue.snapshot.history.map { it.id })
    }

    @Test fun `replaying the current item does not duplicate history`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 1)
        queue.play(tracks, 1)

        assertEquals("b", queue.snapshot.current?.id)
        // The row above b is the way back; b itself must not be added twice.
        assertEquals(listOf("a"), queue.snapshot.history.map { it.id })
    }

    @Test fun `play now keeps the assembled tail and sends the interrupted item to history`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.playNow(track("z"))

        assertEquals("z", queue.snapshot.current?.id)
        assertEquals(listOf("b", "c", "d"), queue.snapshot.upcoming.map { it.id })
        assertEquals(listOf("a"), queue.snapshot.history.map { it.id })
        assertEquals(listOf("z"), queue.snapshot.context.map { it.id })
    }

    @Test fun `play now on the current item changes nothing`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 1)
        val before = queue.snapshot

        queue.playNow(tracks[1])

        assertEquals(before, queue.snapshot)
    }

    @Test fun `play now from an empty queue leaves the tail alone`() {
        val queue = QueueRepository(Random(1))
        queue.playNow(track("z"))

        assertEquals("z", queue.snapshot.current?.id)
        assertTrue(queue.snapshot.upcoming.isEmpty())
        assertTrue(queue.snapshot.history.isEmpty())
    }

    @Test fun `play first puts the interrupted item at the head of history`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 1)

        queue.playNow(track("z"))

        assertEquals("z", queue.snapshot.current?.id)
        assertEquals(listOf("c", "d"), queue.snapshot.upcoming.map { it.id })
        // b did play, so it is what Previous returns to; the page's earlier row stays behind it.
        assertEquals(listOf("b", "a"), queue.snapshot.history.map { it.id })
    }

    @Test fun `a row tap inside the page keeps the context so repeat still replays the album`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)

        queue.playNow(tracks[2])

        assertEquals(listOf("a", "b", "c", "d"), queue.snapshot.context.map { it.id })
    }

    @Test fun `play first on the current item changes nothing`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 1)
        val before = queue.snapshot

        queue.playNow(tracks[1])

        assertEquals(before, queue.snapshot)
    }

    @Test fun `play first moves an occurrence already in the tail instead of playing it twice`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)

        queue.playNow(tracks[2])

        assertEquals("c", queue.snapshot.current?.id)
        assertEquals(listOf("b", "d"), queue.snapshot.upcoming.map { it.id })
        assertEquals(listOf("a"), queue.snapshot.history.map { it.id })
    }

    @Test fun `play first keeps the unshuffled backup so shuffle off restores the tail`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.toggleShuffle()

        queue.playNow(track("z"))
        queue.toggleShuffle()

        assertEquals("z", queue.snapshot.current?.id)
        assertEquals(listOf("b", "c", "d"), queue.snapshot.upcoming.map { it.id })
        assertEquals(listOf("a"), queue.snapshot.history.map { it.id })
    }

    @Test fun `play first from an empty queue starts a queue of one`() {
        val queue = QueueRepository(Random(1))

        queue.playNow(track("z"))

        assertEquals("z", queue.snapshot.current?.id)
        assertEquals(listOf("z"), queue.snapshot.context.map { it.id })
        assertTrue(queue.snapshot.upcoming.isEmpty())
    }

    @Test fun `restore adopts a process-wide snapshot`() {
        val queue = QueueRepository(Random(1))
        val snapshot = queue.play(tracks, 1)

        val restored = QueueRepository(Random(2)).restore(snapshot)

        assertEquals("b", restored.current?.id)
        assertEquals(listOf("c", "d"), restored.upcoming.map { it.id })
    }

    @Test fun `add to queue appends`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.addToQueue(track("z"))

        assertEquals(listOf("b", "c", "d", "z"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `adding several items appends them in order`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.addToQueue(listOf(track("x"), track("y")))

        assertEquals(listOf("b", "c", "d", "x", "y"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `items added while shuffled stay in the queue when shuffle is switched off`() {
        val queue = QueueRepository(Random(7))
        queue.play(tracks, 0)
        queue.setShuffle(true)

        queue.addToQueue(listOf(track("x"), track("y")))
        queue.setShuffle(false)

        assertEquals(listOf("b", "c", "d", "x", "y"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `next moves the current item into history`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)

        queue.next(auto = false)

        assertEquals("b", queue.snapshot.current?.id)
        assertEquals(listOf("a"), queue.snapshot.history.map { it.id })
        assertEquals(listOf("c", "d"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `previous restarts inside the threshold and rewinds outside it`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.next(auto = false)
        assertEquals("b", queue.snapshot.current?.id)

        queue.previous(4_000L)
        assertEquals("b", queue.snapshot.current?.id)

        queue.previous(1_000L)
        assertEquals("a", queue.snapshot.current?.id)
        assertEquals(listOf("b", "c", "d"), queue.snapshot.upcoming.map { it.id })
        assertTrue(queue.snapshot.history.isEmpty())
    }

    @Test fun `shuffle play starts on a page row and queues every other row`() {
        val queue = QueueRepository(Random(3))
        val album = MediaKey(ServiceId.Spotify, MediaType.Album, "album-1")

        queue.playShuffled(tracks, album)

        val snapshot = queue.snapshot
        assertEquals(album, snapshot.origin)
        assertTrue("Shuffle play sets the mode it starts in", snapshot.shuffle)
        assertEquals(tracks, snapshot.context)
        assertEquals("the rest of the page is the tail", tracks.size - 1, snapshot.upcoming.size)
        assertEquals(
            "every row starts once and none is queued twice",
            tracks.map { it.id }.toSet(),
            (listOfNotNull(snapshot.current) + snapshot.upcoming).map { it.id }.toSet()
        )
        assertEquals(
            tracks.size,
            (listOfNotNull(snapshot.current) + snapshot.upcoming).map { it.id }.distinct().size
        )
    }

    @Test fun `shuffle play turns off to the page's own order`() {
        val queue = QueueRepository(Random(5))
        queue.playShuffled(tracks)
        val current = queue.snapshot.current?.id

        queue.setShuffle(false)

        assertEquals(
            "the page returns in its own order, minus the row that is playing",
            tracks.filter { it.id != current }.map { it.id },
            queue.snapshot.upcoming.map { it.id }
        )
    }

    @Test fun `shuffle play on the page that is playing picks another row`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 1)
        val playing = queue.snapshot.current?.id

        queue.playShuffled(tracks)

        // Resuming the same row would make Shuffle Play a no-op on the album it is pressed on.
        assertTrue("picked a different row", queue.snapshot.current?.id != playing)
        assertEquals(
            "only the page's rows are queued",
            tracks.size,
            1 + queue.snapshot.upcoming.size
        )
    }

    @Test fun `shuffle play moves the interrupted item to history`() {
        val queue = QueueRepository(Random(2))
        queue.playItem(track("z"))

        queue.playShuffled(tracks)

        assertEquals(listOf("z"), queue.snapshot.history.map { it.id })
    }

    @Test fun `shuffle only reorders upcoming and restores it when switched off`() {
        val queue = QueueRepository(Random(7))
        queue.play(tracks, 0)
        val original = queue.snapshot.upcoming.map { it.id }

        queue.toggleShuffle()
        assertTrue(queue.snapshot.shuffle)
        assertEquals("a", queue.snapshot.current?.id)
        assertEquals(original.toSet(), queue.snapshot.upcoming.map { it.id }.toSet())

        queue.toggleShuffle()
        assertEquals(original, queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `adopting the same shuffle state does not reorder the tail`() {
        val queue = QueueRepository(Random(7))
        queue.play(tracks, 0)

        queue.setShuffle(true)
        val shuffled = queue.snapshot.upcoming.map { it.id }
        queue.setShuffle(true)

        assertEquals(shuffled, queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `adopting shuffle off restores the original tail`() {
        val queue = QueueRepository(Random(7))
        queue.play(tracks, 0)
        val original = queue.snapshot.upcoming.map { it.id }

        queue.setShuffle(true)
        queue.setShuffle(false)

        assertEquals(original, queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `repeat off stops at the end of the queue`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks.take(2), 0)

        queue.next(auto = true)
        queue.next(auto = true)

        assertNull(queue.snapshot.current)
    }

    @Test fun `repeat context replays the collection when the queue runs out`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks.take(2), 0)
        queue.setRepeat(RepeatMode.Context)

        queue.next(auto = true)
        queue.next(auto = true)

        assertEquals("a", queue.snapshot.current?.id)
        assertEquals(listOf("b"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `repeat track leaves the current item in place`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.setRepeat(RepeatMode.Track)

        queue.next(auto = true)

        assertEquals("a", queue.snapshot.current?.id)
        assertEquals(listOf("b", "c", "d"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `jump to an upcoming item keeps the skipped items queued behind it`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)

        queue.jumpTo(1)

        assertEquals("c", queue.snapshot.current?.id)
        assertEquals(listOf("a"), queue.snapshot.history.map { it.id })
        assertEquals(listOf("b", "d"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `jump under shuffle leaves the picked track out of the backup`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.setShuffle(true)
        val picked = queue.snapshot.upcoming.first()

        queue.jumpTo(0)
        queue.setShuffle(false)

        assertEquals(picked.id, queue.snapshot.current?.id)
        assertEquals(listOf("a"), queue.snapshot.history.map { it.id })
        assertTrue(queue.snapshot.upcoming.none { it.id == picked.id })
    }

    @Test fun `removing history only drops the chosen item`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.next(auto = false)
        queue.next(auto = false)

        queue.removeHistory(track("a"))

        assertEquals(listOf("b"), queue.snapshot.history.map { it.id })
    }

    @Test fun `removed history can be restored at its old position`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.next(auto = false)
        queue.next(auto = false)

        queue.removeHistory(track("b"))
        queue.restoreHistory(index = 0, item = track("b"))

        assertEquals(listOf("b", "a"), queue.snapshot.history.map { it.id })
    }

    @Test fun `moving an upcoming item reorders only the tail`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)

        queue.moveUpcoming(from = 2, to = 0)

        assertEquals("a", queue.snapshot.current?.id)
        assertEquals(listOf("d", "b", "c"), queue.snapshot.upcoming.map { it.id })
        assertTrue(queue.snapshot.history.isEmpty())
    }

    @Test fun `moving an upcoming item clamps to the tail and ignores a no-op`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)

        queue.moveUpcoming(from = 0, to = 99)
        assertEquals(listOf("c", "d", "b"), queue.snapshot.upcoming.map { it.id })

        queue.moveUpcoming(from = 1, to = 1)
        queue.moveUpcoming(from = 9, to = 0)
        assertEquals(listOf("c", "d", "b"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `cancelling a manual reorder keeps shuffle and its backup`() {
        val queue = QueueRepository(Random(7))
        queue.play(tracks, 0)
        queue.setShuffle(true)
        val before = queue.snapshot.upcoming.map { it.id }
        val backup = queue.snapshot.shuffleBackup?.map { it.id }

        queue.moveUpcoming(from = 0, to = 2)
        queue.moveUpcoming(from = 2, to = 0)

        assertTrue(queue.snapshot.shuffle)
        assertEquals(before, queue.snapshot.upcoming.map { it.id })
        assertEquals(backup, queue.snapshot.shuffleBackup?.map { it.id })
    }

    @Test fun `finishing a manual reorder turns shuffle off and keeps the chosen order`() {
        val queue = QueueRepository(Random(7))
        queue.play(tracks, 0)
        queue.setShuffle(true)

        queue.moveUpcoming(from = 0, to = 2)
        val arranged = queue.snapshot.upcoming.map { it.id }
        queue.finishReorder()

        assertTrue(!queue.snapshot.shuffle)
        assertNull(queue.snapshot.shuffleBackup)
        assertEquals(arranged, queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `removing one duplicate leaves the others alone`() {
        val queue = QueueRepository(Random(1))
        queue.play(listOf(track("a"), track("b"), track("b"), track("c")), 0)

        val removed = queue.removeUpcoming(1)

        assertEquals(1, removed)
        assertEquals(listOf("b", "c"), queue.snapshot.upcoming.map { it.id })

        queue.restoreRemovedUpcoming(1, track("b"))
        assertEquals(listOf("b", "b", "c"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `jumping to one duplicate uses the occurrence index`() {
        val queue = QueueRepository(Random(1))
        queue.play(listOf(track("a"), track("b"), track("b"), track("c")), 0)

        queue.jumpTo(1)

        assertEquals("b", queue.snapshot.current?.id)
        // The copy that was not picked is still queued, and so is the track after the pick.
        assertEquals(listOf("b", "c"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `stop clears the current item, upcoming, history and context`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        queue.next(auto = false)

        queue.stop()

        assertNull(queue.snapshot.current)
        assertTrue(queue.snapshot.upcoming.isEmpty())
        assertTrue(queue.snapshot.history.isEmpty())
        assertTrue(queue.snapshot.context.isEmpty())
        assertNull(queue.snapshot.shuffleBackup)
    }

    @Test fun `previous at the first item restarts instead of rewinding`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)

        queue.previous(1_000L)

        assertEquals("a", queue.snapshot.current?.id)
        assertEquals(listOf("b", "c", "d"), queue.snapshot.upcoming.map { it.id })
        assertTrue(queue.snapshot.history.isEmpty())
    }

    @Test fun `an unplayable item does not replace the queue`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)
        val before = queue.snapshot

        queue.play(listOf(track("x").copy(playable = false)), 0)

        assertEquals(before, queue.snapshot)
    }

    @Test fun `history is bounded to the most recent sixteen items`() {
        val queue = QueueRepository(Random(1))
        val many = (1..25).map { track("t$it") }
        queue.play(many, 0)

        repeat(24) { queue.next(auto = false) }

        assertEquals(16, queue.snapshot.history.size)
        assertEquals("t9", queue.snapshot.history.last().id)
    }

    @Test fun `clearing upcoming leaves shuffle off`() {
        val queue = QueueRepository(Random(7))
        queue.play(tracks, 0)
        queue.setShuffle(true)

        queue.clearUpcoming()

        assertTrue(!queue.snapshot.shuffle)
        assertNull(queue.snapshot.shuffleBackup)
    }

    @Test fun `clearing upcoming can be undone`() {
        val queue = QueueRepository(Random(1))
        queue.play(tracks, 0)

        val removed = queue.clearUpcoming()
        assertTrue(queue.snapshot.upcoming.isEmpty())

        queue.restoreUpcoming(removed)
        assertEquals(listOf("b", "c", "d"), queue.snapshot.upcoming.map { it.id })
    }

    @Test fun `extending a collection queues the pages behind the loaded one`() {
        val queue = QueueRepository(Random(1))
        val page = tracks.take(2)
        queue.play(page, 0)

        queue.extendContext(page, tracks)

        assertEquals(listOf("b", "c", "d"), queue.snapshot.upcoming.map { it.id })
        // Repeat-context loops the whole collection, not the page it started from.
        assertEquals(listOf("a", "b", "c", "d"), queue.snapshot.context.map { it.id })
    }

    @Test fun `extending a collection twice does not queue the page twice`() {
        val queue = QueueRepository(Random(1))
        val page = tracks.take(2)
        queue.play(page, 0)

        queue.extendContext(page, tracks)
        val once = queue.snapshot
        queue.extendContext(page, tracks)

        assertEquals(once, queue.snapshot)
    }

    @Test fun `a page that lands after the user moved on is dropped`() {
        val queue = QueueRepository(Random(1))
        val page = tracks.take(2)
        queue.play(page, 0)
        queue.playNow(track("z"))

        queue.extendContext(page, tracks)

        assertEquals("z", queue.snapshot.current?.id)
        // The tail the user already had survives, and the stale page never joins it.
        assertEquals(listOf("b"), queue.snapshot.upcoming.map { it.id })
        assertEquals(listOf("z"), queue.snapshot.context.map { it.id })
    }

    @Test fun `a shuffled collection grows both the tail and its unshuffled backup`() {
        val queue = QueueRepository(Random(1))
        val page = tracks.take(2)
        queue.toggleShuffle()
        queue.play(page, 0)

        queue.extendContext(page, tracks)
        queue.toggleShuffle()

        assertEquals(listOf("b", "c", "d"), queue.snapshot.upcoming.map { it.id })
    }

    private fun track(id: String) = Track(
        id = id,
        title = "Track $id",
        artist = "Artist",
        artistId = "artist",
        albumId = "album",
        artRes = 0,
        durationMs = 180_000L
    )
}
