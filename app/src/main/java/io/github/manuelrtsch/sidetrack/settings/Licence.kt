package io.github.manuelrtsch.sidetrack.settings

import androidx.annotation.RawRes
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ReadingScreen

/**
 * One row of the Licences page: what Sidetrack ships, under which licence, and — where the app can
 * carry it — the licence text itself.
 *
 * [text] is what the GPL asks of an interactive program: a way to read a copy of the licence on the
 * device. Only the licence every entry here is judged against is bundled; a third-party MIT notice
 * is one paragraph, and its holder's repository is the copy that counts.
 */
internal data class Licence(
    val software: String,
    val licence: String,
    val text: LicenceText? = null
)

/** A licence whose full text ships with the app, as a `res/raw` resource read on a [ReadingScreen]. */
internal enum class LicenceText(@RawRes val raw: Int) { Gpl3(R.raw.licence_gpl_3_0) }

/**
 * The bundled licence text as paragraphs a phone can read, without changing a word of it.
 *
 * The file is the licence verbatim, hard-wrapped for a 76-column terminal, and [ReadingScreen]
 * draws one paragraph per blank-line block. A wrapped paragraph is joined back into one line — that
 * is the whole of the change: no reflow, because the next screen width is not this function's to
 * know. A block whose lines are *indented* under the first is left alone, because there the breaks
 * are structure and not wrapping: the title block, the copyright box, and the notice templates in
 * "How to Apply", where a lost line break would merge a placeholder into the sentence above it.
 */
internal fun reflowLicence(text: String): String = text
    .trim('\n', '\r')
    .split(Regex("\\n\\s*\\n"))
    .joinToString("\n\n") { block ->
        val lines = block.lines().map(String::trimEnd).filter(String::isNotBlank)
        val indentedUnderFirst = lines.drop(1).any { it.startsWith(" ") }
        if (lines.size > 1 && !indentedUnderFirst) {
            lines.joinToString(" ") { it.trim() }
        } else {
            lines.joinToString("\n")
        }
    }

/**
 * Everything Sidetrack ships, in the order it is read. Sidetrack itself comes first because the
 * GPL's notice has to be visible where the app talks about its licence, and the GPL-only
 * dependencies come right after it because they are what makes the app GPL-3.0-only. The Sidekit
 * fork and librespot come along with the app; the rest are libraries it links against. Each entry
 * is a box of its own on the Licences page.
 */
internal val licences = listOf(
    Licence("Sidetrack", "GPL-3.0-only", LicenceText.Gpl3),
    Licence("InnerTubeX", "GPL-3.0-only", LicenceText.Gpl3),
    Licence("quackjs", "GPL-3.0-only", LicenceText.Gpl3),
    Licence("Sidekit fork (Harlen Postill)", "MIT"),
    Licence("librespot", "MIT"),
    Licence("hyper-proxy2", "MIT"),
    Licence("Jellyfin SDK for Kotlin", "LGPL-3.0"),
    Licence("AndroidX / Jetpack Compose", "Apache 2.0"),
    Licence("Kotlin", "Apache 2.0")
)
