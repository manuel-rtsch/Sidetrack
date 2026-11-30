package io.github.manuelrtsch.sidetrack

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sidetrack's copy is English Kotlin literals, not resources — the decision is in
 * [`docs/todo/decisions.md`](../../../../../../../../docs/todo/decisions.md), "Copy is English
 * literals". `androidResources.localeFilters` pins the packaged locale, and this test is the other
 * half: the resource file may only hold what Android itself needs by name, and the one visible slot
 * that can grow without bound — a prompt's label — never gets an item name in it.
 *
 * The tests read the source tree rather than composing anything, because the rule is about what a
 * future call site is allowed to write. A composed bar can only prove the strings that exist today.
 */
class UiCopyPolicyTest {

    /** The four names the manifest needs: launcher label plus the keypad accessibility service. */
    private val manifestStrings = setOf(
        "app_name",
        "keypad_service_label",
        "keypad_service_description",
        "keypad_service_summary"
    )

    /**
     * Interpolated labels that never reach the layout: `contentDescription`/`onClickLabel` only.
     * Their names are the point — they tell a screen reader which row the action belongs to — and
     * they cost no width. `"Restore $noun"` is the one visible fourth case: `noun` is the kind of
     * thing ("track", "playlist"), never the item. Add an entry only with that reasoning.
     */
    private val spokenOrKindLabels = setOf(
        "\"Actions for \$title\"", // GutterRowChrome's default square label, spoken
        "\"Actions for \${track.title}\"", // TrackRow's square, spoken
        "\"Actions for \${item.title}\"", // QueueRow and EditPlaylist's squares, spoken
        "\"Remove \${item.title}\"", // EditPlaylist's remove square, spoken
        "\"Add \${track.title} to Liked Songs\"", // Now Playing's Save toggle, spoken
        "\"\${track.title} is in Liked Songs\"", // Now Playing's Save toggle, spoken
        "\"Restore \$noun\"" // PendingRestore's visible label: the kind, never the row
    )

    private val app = moduleDir("app")

    @Test
    fun `the resource file holds only the manifest's strings`() {
        val declared = Regex("""<string name="([^"]+)"""")
            .findAll(app.resolve("src/main/res/values/strings.xml").readText())
            .map { it.groupValues[1] }
            .toSet()

        assertEquals(manifestStrings, declared)
    }

    @Test
    fun `every resource string is referenced by the manifest`() {
        // app_name travels as the `appLabel` manifest placeholder, and the keypad service's
        // description and summary live in the accessibility service's XML config, so both count.
        val consumers = listOf(
            app.resolve("src/main/AndroidManifest.xml"),
            app.resolve("build.gradle.kts"),
            app.resolve("src/main/res/xml/keypad_accessibility.xml")
        ).joinToString("\n") { it.readText() }

        manifestStrings.forEach { name ->
            assertTrue(
                "@string/$name is not referenced by the manifest; UI copy belongs in Kotlin",
                consumers.contains("@string/$name")
            )
        }
    }

    @Test
    fun `the app ships one language`() {
        val resDirs = app.resolve("src/main/res").listFiles().orEmpty().map { it.name }.toSet()

        // The pin in build.gradle.kts keeps the packaged locales at English; a values-de directory
        // would be silently dropped, which is the drift this catches.
        assertEquals(
            setOf("drawable", "mipmap-anydpi", "raw", "values", "values-v31", "xml"),
            resDirs
        )
    }

    @Test
    fun `a notice names the kind, never the item`() {
        val offenders = mainSources().flatMap { file ->
            file.readLines().withIndex().mapNotNull { (index, line) ->
                // A notice's message is the bar's visible label, dense and single-line.
                val message = noticeMessage(line) ?: return@mapNotNull null
                val named = interpolants(message) - allowedNoticeInterpolants
                if (named.isEmpty()) null else "${file.name}:${index + 1}: $line names ${named.joinToString()}"
            }
        }

        assertTrue(
            "A notice's message is its visible label and must name the kind, not the item:\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty()
        )
    }

    @Test
    fun `an interpolated label is one of the spoken ones`() {
        val label = Regex("""\b(?:offLabel|onLabel|label)\s*(?::\s*String\s*)?=\s*("(?:[^"\\]|\\.)*")""")
        val offenders = mainSources().flatMap { file ->
            file.readLines().withIndex().mapNotNull { (index, line) ->
                val literal = label.find(line)?.groupValues?.get(1) ?: return@mapNotNull null
                if (!literal.contains('$') || literal in spokenOrKindLabels) {
                    null
                } else {
                    "${file.name}:${index + 1}: $line"
                }
            }
        }

        assertTrue(
            "A visible label names the kind, never the item (docs/dev/menus.md):\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty()
        )
    }

    /**
     * The only things a notice may interpolate: the kind of queue entry, and the failure sentence,
     * which is already generic ("Request timed out"). A title, name, query or a user-typed string
     * has no length limit and would be cut in the bar.
     */
    private val allowedNoticeInterpolants = setOf("noun", "catalogNotice(e)")

    /** Every `$name` or `${expression}` inside an escaped string literal. */
    private fun interpolants(literal: String): Set<String> = Regex("""\$\{([^}]*)}|\$([A-Za-z_]\w*)""")
        .findAll(literal)
        .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        .toSet()

    /** The argument of `.say("…")` or `notice(message = "…")`, when it is a literal. */
    private fun noticeMessage(line: String): String? {
        val call = Regex("""\.say\(\s*("(?:[^"\\]|\\.)*")""").find(line)
            ?: Regex("""notice\(\s*message\s*=\s*("(?:[^"\\]|\\.)*")""").find(line)
            ?: return null
        return call.groupValues[1]
    }

    private fun mainSources(): List<File> = app.resolve("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    /** The module directory, whether the test runs from `app/` or from the repository root. */
    private fun moduleDir(name: String): File {
        val candidates = listOf(File(name), File("../$name"))
        return candidates.firstOrNull { it.resolve("src/main/java").isDirectory }
            ?: error("cannot find $name/ from ${File(".").absolutePath}")
    }
}
