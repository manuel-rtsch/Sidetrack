package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.library.moveLibraryOrder
import io.github.manuelrtsch.sidetrack.library.orderLibraryItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The order mask is applied after the provider has answered. A row the user has placed keeps its
 * slot; a row they have not stays with the known row it followed in provider order, so a newly
 * saved track does not sink to the bottom just because it was not in the mask.
 */
class LibraryOrderTest {
    private val source = listOf("a", "b", "c", "d", "e")

    @Test
    fun `an empty mask leaves provider order untouched`() {
        assertSame(source, orderLibraryItems(source, emptyList()))
    }

    @Test
    fun `a full mask reorders exactly`() {
        assertEquals(
            listOf("c", "a", "e", "b", "d"),
            orderLibraryItems(source, listOf("c", "a", "e", "b", "d"))
        )
    }

    @Test
    fun `a partially known mask keeps unknowns with their provider predecessor`() {
        // b followed a, d and e followed c: moving c and a moves those groups too.
        assertEquals(
            listOf("c", "d", "e", "a", "b"),
            orderLibraryItems(source, listOf("c", "a"))
        )
    }

    @Test
    fun `unknown rows before the first known row stay at the head`() {
        assertEquals(
            listOf("x", "c", "d", "e", "a", "b"),
            orderLibraryItems(listOf("x", "a", "b", "c", "d", "e"), listOf("c", "a"))
        )
    }

    @Test
    fun `unknown rows between known rows follow the row they came after`() {
        val mixed = listOf("a", "x", "b", "y", "c")

        assertEquals(
            listOf("c", "b", "y", "a", "x"),
            orderLibraryItems(mixed, listOf("c", "b", "a"))
        )
    }

    @Test
    fun `a stale mask key is ignored`() {
        assertEquals(
            listOf("b", "a"),
            orderLibraryItems(listOf("a", "b"), listOf("gone", "b", "a"))
        )
    }

    @Test
    fun `a duplicate mask key does not duplicate a row`() {
        assertEquals(
            listOf("a", "b"),
            orderLibraryItems(listOf("a", "b"), listOf("a", "a", "b", "a"))
        )
    }

    @Test
    fun `move clamps like the list and keeps every key`() {
        val keys = listOf("a", "b", "c", "d")

        assertEquals(listOf("d", "a", "b", "c"), moveLibraryOrder(keys, from = 3, to = 0))
        assertEquals(listOf("a", "c", "d", "b"), moveLibraryOrder(keys, from = 1, to = 99))
        assertEquals(keys, moveLibraryOrder(keys, from = 9, to = 0))
    }
}
