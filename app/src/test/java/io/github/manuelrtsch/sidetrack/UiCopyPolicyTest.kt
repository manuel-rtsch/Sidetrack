package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.resolve
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sidetrack's copy lives in `res/values/strings.xml`; the conventions are in
 * [`docs/dev/copy.md`](../../../../../../../../docs/dev/copy.md). This test guards the parts a
 * compiler cannot: the manifest's four names stay referenced, every key follows the naming rule,
 * and the same English sentence is not defined twice.
 *
 * Every sentence the UI can draw now lives in the resource file; this class pins what that file
 * must look like, not whether Kotlin still holds a literal. A literal that reaches a screen is a
 * review question, and `copy.md` states the rule.
 */
class UiCopyPolicyTest {

    /** The four names the manifest needs: launcher label plus the keypad accessibility service. */
    private val manifestStrings = setOf(
        "app_name",
        "keypad_service_label",
        "keypad_service_description",
        "keypad_service_summary"
    )

    /** Brand names stay as written in every locale. */
    private val brandOnly = setOf("app_name")

    /**
     * English reuses a word where a translation needs a different grammatical context. The
     * queue is one case: action_queue is the verb "Einreihen", queue_title the noun
     * "Warteschlange". The edits are the other: action_edit_search names the term it changes,
     * while a11y_edit is the spoken label of a row's edit tile. See docs/dev/copy.md.
     */
    private val contextSplits =
        setOf(setOf("action_queue", "queue_title"), setOf("action_edit_search", "a11y_edit"))

    private val app = moduleDir("app")

    private data class Entry(val name: String, val value: String, val translatable: Boolean)

    @Test
    fun `the manifest's strings exist`() {
        assertTrue(
            "Missing manifest strings: ${manifestStrings - strings().map { it.name }.toSet()}",
            strings().map { it.name }.toSet().containsAll(manifestStrings)
        )
    }

    @Test
    fun `every manifest string is referenced by the manifest`() {
        // app_name travels as the `appLabel` manifest placeholder, and the keypad service's
        // description and summary live in the accessibility service's XML config, so both count.
        val consumers = listOf(
            app.resolve("src/main/AndroidManifest.xml"),
            app.resolve("build.gradle.kts"),
            app.resolve("src/main/res/xml/keypad_accessibility.xml")
        ).joinToString("\n") { it.readText() }

        manifestStrings.forEach { name ->
            assertTrue(
                "@string/$name is not referenced by the manifest",
                consumers.contains("@string/$name")
            )
        }
    }

    @Test
    fun `resource names use snake case`() {
        val offenders = strings().map { it.name }.filterNot { it.matches(Regex("[a-z][a-z0-9_]*")) }

        assertTrue(
            "Resource names must be snake_case: ${offenders.joinToString()}",
            offenders.isEmpty()
        )
    }

    @Test
    fun `the same sentence is defined once`() {
        val duplicates = strings()
            .groupBy { it.value.trim() }
            .filterValues { entries ->
                entries.size > 1 &&
                    entries.map { it.name }.toSet() !in contextSplits
            }
            .map { (value, entries) -> "\"$value\" in ${entries.map { it.name }}" }

        assertTrue(
            "One sentence, one resource; split only when a translation needs " +
                "a different context:\n" + duplicates.joinToString("\n"),
            duplicates.isEmpty()
        )
    }

    @Test
    fun `only brand names opt out of translation`() {
        val optedOut = strings().filterNot { it.translatable }.map { it.name }.toSet()

        assertEquals(brandOnly, optedOut)
    }

    @Test
    fun `the default locale is English and translations live in locale directories`() {
        val resDirs = app.resolve("src/main/res").listFiles().orEmpty().map {
            it.name
        }.filter { it.startsWith("values") }.toSet()

        val allowed = setOf("values", "values-v31")
        val unexpected = resDirs - allowed
        assertTrue(
            "Unknown values directory: ${unexpected.joinToString()}. A translation is values-<language>.",
            unexpected.all { it.matches(Regex("values-[a-z]{2}(-r[A-Z]{2})?")) }
        )
        assertTrue("The default strings live in values/", resDirs.contains("values"))
    }

    /** Every `<string>` entry in the default resource file, with its attributes. */
    private fun strings(): List<Entry> {
        val text = app.resolve("src/main/res/values/strings.xml").readText()
        return Regex("""<string\s+([^>]*)>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(text)
            .map { match ->
                val attributes = match.groupValues[1]
                val name = Regex(
                    """name="([^"]+)""""
                ).find(attributes)?.groupValues?.get(1).orEmpty()
                val translatable = !attributes.contains("""translatable="false"""")
                Entry(name, match.groupValues[2], translatable)
            }
            .toList()
    }

    /** The module directory, whether the test runs from `app/` or from the repository root. */
    private fun moduleDir(name: String): File {
        val candidates = listOf(File(name), File("../$name"))
        return candidates.firstOrNull { it.resolve("src/main/java").isDirectory }
            ?: error("cannot find $name/ from ${File(".").absolutePath}")
    }
}
