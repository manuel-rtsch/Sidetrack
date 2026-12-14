package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.core.ReadingScreen
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.resolve
import io.github.manuelrtsch.sidetrack.settings.reflowLicence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bundled licence is drawn by [ReadingScreen], which makes one paragraph per blank-line block.
 * [reflowLicence] undoes the file's 76-column hard wrapping and nothing else: a word of the licence
 * may not change, and an indented block keeps its line breaks.
 */
class ReflowLicenceTest {

    @Test
    fun `a hard-wrapped paragraph becomes one line`() {
        val text = "  The GNU General Public License is a free, copyleft license for\n" +
            "software and other kinds of works.\n" +
            "\n" +
            "  The licenses for most software are designed\n" +
            "to take away your freedom to share."

        assertEquals(
            "The GNU General Public License is a free, copyleft license for " +
                "software and other kinds of works.\n" +
                "\n" +
                "The licenses for most software are designed to take away your freedom to share.",
            reflowLicence(text)
        )
    }

    @Test
    fun `an indented block keeps its line breaks`() {
        // The notice templates in "How to Apply": the breaks are structure, so joining them would
        // merge a placeholder into the sentence above it.
        val template =
            "    <one line to give the program's name and a brief idea of what it does.>\n" +
                "    Copyright (C) <year>  <name of author>"

        assertEquals(template, reflowLicence(template))
    }

    @Test
    fun `headings and single lines are left alone`() {
        assertEquals(
            "Preamble\n\n  15. Disclaimer of Warranty.",
            reflowLicence("Preamble\n\n  15. Disclaimer of Warranty.")
        )
    }

    @Test
    fun `the shipped licence keeps every word`() {
        val file = moduleDir().resolve("src/main/res/raw/licence_gpl_3_0.txt").readText()
        val before = file.split(Regex("\\s+")).filter(String::isNotEmpty)
        val after = reflowLicence(file).split(Regex("\\s+")).filter(String::isNotEmpty)

        assertEquals(before, after)
        assertTrue("the licence text is not empty", after.size > 3000)
    }

    /** The app module directory, whether the test runs from `app/` or the repository root. */
    private fun moduleDir() = listOf(java.io.File("."), java.io.File("..", "app"))
        .firstOrNull { it.resolve("src/main/res/raw").isDirectory }
        ?: error("cannot find app/ from ${java.io.File(".").absolutePath}")
}
