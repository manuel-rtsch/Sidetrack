package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.core.ArtworkTile
import io.github.manuelrtsch.sidetrack.core.IconTile
import io.github.manuelrtsch.sidetrack.core.PendingRestore
import io.github.manuelrtsch.sidetrack.core.SkipTile
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.resolve
import io.github.manuelrtsch.sidetrack.core.restoreAction
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `copy.md` splits the naming rule by how a string reaches the user: a key that is drawn keeps
 * `action_`/`option_`/`tile_`, and a key that is only ever *spoken* takes `a11y_`. Nothing a
 * compiler sees enforces that split, and `UiCopyPolicyTest` only reads resources, so this test
 * reads the call sites.
 *
 * A spoken slot is one of: `contentDescription`, `onClickLabel`, `stateDescription`, `offLabel`,
 * `onLabel`, `describeAs`, or `description` on a restore/confirm action. Two more shapes are spoken
 * by construction rather than by keyword:
 *
 * - `IconTile`/`SkipTile` pass their label to `SidekitIconItem`/`SidekitTile`, which only ever read
 *   it aloud (`Item.kt`: `onClickLabel` and the icon's `contentDescription`);
 * - `restoreAction`'s third argument and `PendingRestore`'s second are the spoken counterpart of a
 *   drawn label.
 *
 * Everything else counts as drawn, which is the safe direction: a key this test cannot place stays
 * allowed under its drawn prefix.
 */
class SpokenCopyNamingTest {

    private val app = moduleDir("app")
    private val keyRef = Regex("""R\.string\.([a-z][a-z0-9_]*)""")

    /** The keywords that mark the occurrence's own line, or the assignment it sits under. */
    private val spokenKeyword = Regex(
        """(contentDescription|onClickLabel|stateDescription|offLabel|onLabel|describeAs|description)\s*=|onClick\(label"""
    )

    /**
     * Openers whose every argument is spoken: an icon-only tile, a text tile's skip glyph, an
     * artwork tile whose second argument describes the picture, a row-action square whose
     * label is its `contentDescription`/`onClickLabel` and nothing else, and the swipe reveal's
     * action block, which is the same square reached by a gesture.
     */
    private val spokenCall =
        Regex("""\b(IconTile|SkipTile|SidekitIconItem|ArtworkTile|RowActionSquare|SwipeAction)\(""")

    private enum class Kind { Spoken, Drawn, Indirect }

    private data class Occ(val key: String, val where: String, val kind: Kind, val line: String)

    @Test
    fun `a spoken-only key takes the a11y prefix`() {
        val offenders = occurrences()
            .groupBy { it.key }
            .filterValues { occ ->
                occ.none { it.kind == Kind.Drawn } &&
                    occ.any { it.kind == Kind.Spoken }
            }
            .filterKeys { !it.startsWith("a11y_") }
            .map { (key, occ) ->
                "$key is only spoken, so it is a11y_${key.removePrefix(
                    "action_"
                )}: ${occ.first().where}"
            }

        assertTrue(
            "A key that is only ever a contentDescription/onClickLabel/stateDescription is " +
                "`a11y_…` (docs/dev/copy.md):\n" + offenders.joinToString("\n"),
            offenders.isEmpty()
        )
    }

    @Test
    fun `an a11y key is never drawn`() {
        val offenders = occurrences()
            .groupBy { it.key }
            .filterKeys { it.startsWith("a11y_") }
            .filterValues { occ -> occ.any { it.kind == Kind.Drawn } }
            .map { (key, occ) ->
                val drawn = occ.first { it.kind == Kind.Drawn }
                "$key is drawn but named a11y_: ${drawn.where}: ${drawn.line}"
            }

        assertTrue(
            "The a11y_ prefix means spoken and only spoken; a surface that draws it " +
                "needs a drawn label of its own or a key without the prefix:\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty()
        )
    }

    /** Every `R.string.*` reference in `:app`'s main sources, classified as spoken or drawn. */
    private fun occurrences(): List<Occ> {
        val sources = app.resolve("src/main/java").walkTopDown().filter { it.extension == "kt" }
        return sources.flatMap { file ->
            val text = file.readText()
            val lines = text.split("\n")
            val starts = IntArray(lines.size + 1).also { offsets ->
                lines.forEachIndexed { index, line ->
                    offsets[index + 1] =
                        offsets[index] + line.length + 1
                }
            }
            fun lineAt(position: Int): Int {
                var low = 0
                var high = lines.size
                while (low < high) {
                    val mid = (low + high) / 2
                    if (starts[mid] <= position) low = mid + 1 else high = mid
                }
                return low
            }

            val spokenRanges =
                spokenCall.findAll(text).map {
                    it.range.first to closingParen(text, it.range.last)
                }.toList() +
                    restoreDescriptionRanges(text) + pendingRestoreDescriptionRanges(text)

            keyRef.findAll(text).map { match ->
                val line = lineAt(match.range.first)
                val statement = lines.subList(
                    maxOf(0, line - 3),
                    minOf(lines.size, line)
                ).joinToString("\n")
                val spoken =
                    spokenRanges.any { (start, end) -> match.range.first in start until end } ||
                        spokenKeyword.containsMatchIn(statement)
                Occ(
                    key = match.groupValues[1],
                    where = "${file.relativeTo(app)}:$line",
                    kind = when {
                        spoken -> Kind.Spoken

                        // A local read once and spoken later through its name: the call site that
                        // speaks it has no key on the line, so it cannot decide either way. A
                        // wrapped call can push the key off the assignment line, so the check
                        // scans the same statement window as the keyword check.
                        statement.contains(Regex("""\bval\s+\w+\s*=""")) -> Kind.Indirect

                        else -> Kind.Drawn
                    },
                    line = lines[line - 1].trim()
                )
            }
        }.toList()
    }

    /** The description argument of `restoreAction(key, label, description, …)`, by position. */
    private fun restoreDescriptionRanges(text: String): List<Pair<Int, Int>> =
        callRanges(text, """\brestoreAction\(""").mapNotNull { (start, args) ->
            args.getOrNull(2)?.let {
                start +
                    it.first to
                    start + it.second
            }
        }

    /** The description argument of `PendingRestore(label, description, …)`, by position. */
    private fun pendingRestoreDescriptionRanges(text: String): List<Pair<Int, Int>> =
        callRanges(text, """\bPendingRestore\(""").mapNotNull { (start, args) ->
            args.getOrNull(1)?.let {
                start +
                    it.first to
                    start + it.second
            }
        }

    /** Each call's argument ranges, relative to the opening parenthesis. */
    private fun callRanges(text: String, opener: String): List<Pair<Int, List<Pair<Int, Int>>>> =
        Regex(opener).findAll(text).map { match ->
            match.range.first to
                arguments(text, match.range.last)
        }.toList()

    /** Top-level argument spans of the call whose `(` is at [open], relative to [open]. */
    private fun arguments(text: String, open: Int): List<Pair<Int, Int>> {
        val end = closingParen(text, open)
        val spans = mutableListOf<Pair<Int, Int>>()
        var depth = 0
        var quote = false
        var argStart = open + 1
        var index = open + 1
        while (index < end) {
            val char = text[index]
            when {
                char == '"' && (index == 0 || text[index - 1] != '\\') -> quote = !quote

                quote -> Unit

                char in "([{<" -> depth++

                char in ")]}>" -> depth--

                char == ',' && depth == 0 -> {
                    spans += argStart - open to index - open
                    argStart = index + 1
                }
            }
            index++
        }
        if (text.substring(argStart, end).isNotBlank()) spans += argStart - open to end - open
        return spans
    }

    /** The index of the `)` that closes the `(` at [open]. */
    private fun closingParen(text: String, open: Int): Int {
        var depth = 0
        var quote = false
        var index = open
        while (index < text.length) {
            val char = text[index]
            when {
                char == '"' && (index == 0 || text[index - 1] != '\\') -> quote = !quote

                quote -> Unit

                char == '(' -> depth++

                char == ')' -> {
                    depth--
                    if (depth == 0) return index
                }
            }
            index++
        }
        return text.length
    }

    /** The module directory, whether the test runs from `app/` or from the repository root. */
    private fun moduleDir(name: String): File {
        val candidates = listOf(File(name), File("../$name"))
        return candidates.firstOrNull { it.resolve("src/main/java").isDirectory }
            ?: error("cannot find $name/ from ${File(".").absolutePath}")
    }
}
