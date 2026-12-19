package io.github.manuelrtsch.sidetrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The chapter arithmetic the transport buttons ride on: which chapter a position sits in, where
 * the next and previous chapter starts are, and where the buttons must fall through to the queue.
 */
class ChapterTest {
    private val chapters = listOf(
        Chapter(0L, "One"),
        Chapter(60_000L, "Two"),
        Chapter(120_000L, "Three")
    )

    @Test fun `the position decides the chapter, and a chapter runs to the next one`() {
        assertEquals("One", chapters.chapterAt(0L)?.title)
        assertEquals("One", chapters.chapterAt(59_999L)?.title)
        assertEquals("Two", chapters.chapterAt(60_000L)?.title)
        assertEquals("Three", chapters.chapterAt(999_999L)?.title)
    }

    @Test fun `a position before the first chapter sits in no chapter`() {
        assertNull(chapters.chapterAt(-1L))
        assertNull(listOf(Chapter(30_000L, "Late")).chapterAt(0L))
        // An item without chapters never steps: the caller falls through to the queue.
        assertNull(emptyList<Chapter>().chapterAt(50_000L))
    }

    @Test fun `next steps to the next chapter start and stops at the last one`() {
        assertEquals(60_000L, chapters.nextChapterStart(0L))
        assertEquals(120_000L, chapters.nextChapterStart(60_000L))
        // On the last chapter there is nothing to step to: the queue's next takes over.
        assertNull(chapters.nextChapterStart(120_000L))
        assertNull(chapters.nextChapterStart(-1L))
    }

    @Test fun `previous steps back a chapter, and the first chapter falls through`() {
        // In the first chapter there is nothing to step back to: the queue's own previous, restart
        // rule included, takes over.
        assertNull(chapters.previousChapterStart(0L))
        assertNull(chapters.previousChapterStart(59_999L))
        // Inside the second chapter, previous returns to the first chapter's start.
        assertEquals(0L, chapters.previousChapterStart(60_000L))
        assertEquals(0L, chapters.previousChapterStart(119_000L))
        // Inside the last chapter, previous returns to the chapter before it.
        assertEquals(60_000L, chapters.previousChapterStart(120_000L))
        // Before the first chapter the queue's own previous takes over too.
        assertNull(chapters.previousChapterStart(-1L))
        assertNull(emptyList<Chapter>().previousChapterStart(50_000L))
    }
}
