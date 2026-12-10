package io.github.manuelrtsch.sidetrack

import hrln.interactive.sidekit.design.theme.SidekitColors
import io.github.manuelrtsch.sidetrack.core.TileTone
import io.github.manuelrtsch.sidetrack.core.transportToggleTone
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Containers spend their colour on state, so the vocabulary has to stay small enough to read:
 * neutral while idle, one green while engaged, grey while disabled. A second "on" tone is how an
 * engaged Shuffle once became a lighter grey than an idle one.
 */
class TileToneTest {
    private val colors = SidekitColors()

    @Test
    fun `a container spends its colour on state, not on being pressable`() {
        assertEquals(colors.surfaceA3, TileTone.Neutral.colour(colors))
        assertEquals(colors.successA1, TileTone.Active.colour(colors))
        assertEquals(colors.surfaceA2, TileTone.Muted.colour(colors))
    }

    @Test
    fun `the play commit and an engaged toggle share the app's one green`() {
        assertEquals(TileTone.Active.colour(colors), TileTone.Play.colour(colors))
    }

    @Test
    fun `Home's queue anchor is the one container that wears the accent`() {
        assertEquals(colors.primaryA1, TileTone.Accent.colour(colors))
    }

    @Test
    fun `a transport toggle is green when engaged and neutral when off`() {
        assertEquals(TileTone.Active, transportToggleTone(active = true))
        assertEquals(TileTone.Neutral, transportToggleTone(active = false))
    }
}
