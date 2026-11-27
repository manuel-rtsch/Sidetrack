package io.github.manuelrtsch.sidetrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A reorderable list cannot rank duplicates by position: crossing an identical row would rename
 * both of them, which replaces the moving row's node and, mid-drag, its gesture.
 */
class StableRowKeysTest {
    private val a = "spotify:track:a"
    private val b = "spotify:track:b"

    @Test fun `the same track twice gets two keys`() {
        val keys = StableRowKeys().keys(listOf(a, a))

        assertEquals(2, keys.toSet().size)
        assertTrue(keys[0].startsWith(a))
        assertTrue(keys[1].startsWith(a))
    }

    @Test fun `moving the second duplicate past the first keeps both keys`() {
        val keys = StableRowKeys()
        val before = keys.keys(listOf(a, a, b))

        keys.move(from = 1, to = 0)
        val after = keys.keys(listOf(a, a, b))

        // The entry that was second is now first and keeps the key it had.
        assertEquals(before[1], after[0])
        assertEquals(before[0], after[1])
        assertEquals(before[2], after[2])
    }

    @Test fun `moving an entry keeps its key when the list is re-read`() {
        val keys = StableRowKeys()
        val before = keys.keys(listOf(a, b, a))

        keys.move(from = 2, to = 0)

        // The data is now a, a, b: the moved second `a` is first and keeps its key.
        assertEquals(listOf(before[2], before[0], before[1]), keys.keys(listOf(a, a, b)))
    }

    @Test fun `an appended row gets a new key and the old ones stay`() {
        val keys = StableRowKeys()
        val before = keys.keys(listOf(a, b))

        val after = keys.keys(listOf(a, b, a))

        assertEquals(before, after.take(2))
        assertNotEquals(after[2], after[0])
        assertNotEquals(after[2], after[1])
    }

    @Test fun `a row removed from the middle does not rename the rows below it`() {
        val keys = StableRowKeys()
        val before = keys.keys(listOf(a, b, b))

        val after = keys.keys(listOf(a, b))

        assertEquals(listOf(before[0], before[1]), after)
    }

    @Test fun `the queue advancing renames nothing that is left`() {
        val keys = StableRowKeys()
        val before = keys.keys(listOf(a, b, b))

        // Playback consumed the head: the list is the same rows, one track shorter.
        val after = keys.keys(listOf(b, b))

        assertEquals(listOf(before[1], before[2]), after)
    }

    @Test fun `a row removed after a move keeps the keys of the rows that stay`() {
        val keys = StableRowKeys()
        keys.keys(listOf(a, b, b))
        // The second `b` moves to the head, as the queue reorders the data.
        keys.move(from = 2, to = 0)
        val before = keys.keys(listOf(b, a, b))

        val after = keys.keys(listOf(b, b))

        assertEquals(listOf(before[0], before[2]), after)
    }

    @Test fun `a taken identity comes back with the row it belongs to`() {
        val keys = StableRowKeys()
        val before = keys.keys(listOf(a, b, b))

        val taken = keys.take(1)
        assertEquals(listOf(before[0], before[2]), keys.keys(listOf(a, b)))

        keys.give(index = 1, id = taken, item = b)
        assertEquals(before, keys.keys(listOf(a, b, b)))
    }

    @Test fun `a row inserted in the middle only gets a new identity itself`() {
        val keys = StableRowKeys()
        val before = keys.keys(listOf(a, b))

        val after = keys.keys(listOf(a, a, b))

        assertEquals(before[0], after[0])
        assertNotEquals(before[0], after[1])
        assertNotEquals(before[1], after[1])
        assertEquals(before[1], after[2])
    }
}
