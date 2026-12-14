package io.github.manuelrtsch.sidetrack.settings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with

/**
 * One release in the in-app changelog. The text lives in `res/raw/changelog.txt` rather than in
 * code: it is written by hand, read by [parseChangelog], and never changes shape between builds.
 */
internal data class ChangelogEntry(
    val version: String,
    val date: String,
    val summary: String,
    val changes: List<String>
) {
    /** The reading body: the summary, then one paragraph per change. */
    val body: String
        get() = (listOf(summary) + changes.map { "• $it" })
            .filter(String::isNotBlank)
            .joinToString("\n\n")
}

/**
 * Reads the changelog file: blocks separated by blank lines, each opening with `version | date`,
 * then the summary and its `- ` bullets. A line that starts with neither continues the paragraph
 * above it, so the file can be wrapped for reading in a diff.
 *
 * Unordered on purpose: the file is newest first, and that is the order the list shows.
 */
internal fun parseChangelog(text: String): List<ChangelogEntry> =
    text.trim().split(Regex("\\n\\s*\\n")).mapNotNull { block ->
        val lines = block.lines().map(String::trim).filter(String::isNotEmpty)
        val header = lines.firstOrNull().orEmpty()
        val version = header.substringBefore('|').trim()
        // A block is a release only if it opens with the pipe-separated header; anything else is
        // stray prose and would otherwise read as a release with no date and no changes.
        if (version.isEmpty() || '|' !in header) return@mapNotNull null
        val date = header.substringAfter('|', "").trim()
        val summary = StringBuilder()
        val changes = mutableListOf<StringBuilder>()
        lines.drop(1).forEach { line ->
            when {
                line.startsWith("- ") -> changes += StringBuilder(line.removePrefix("- ").trim())
                changes.isEmpty() -> summary.appendPart(line)
                else -> changes.last().append(' ').append(line)
            }
        }
        ChangelogEntry(
            version,
            date,
            summary.toString().trim(),
            changes.map(StringBuilder::toString)
        )
    }

/** Appends a wrapped source line to the paragraph it continues, with the space the wrap ate. */
private fun StringBuilder.appendPart(line: String) {
    if (isNotEmpty()) append(' ')
    append(line)
}

/** The bundled changelog, parsed once per context. */
@Composable
internal fun rememberChangelogEntries(): List<ChangelogEntry> {
    val context = LocalContext.current
    return remember(context) { changelogEntries(context) }
}

internal fun changelogEntries(context: Context): List<ChangelogEntry> = context.resources
    .openRawResource(R.raw.changelog)
    .bufferedReader()
    .use { parseChangelog(it.readText()) }
