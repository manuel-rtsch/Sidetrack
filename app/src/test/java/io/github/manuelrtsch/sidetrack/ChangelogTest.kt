package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.settings.ChangelogEntry
import io.github.manuelrtsch.sidetrack.settings.ChangelogEntryScreen
import io.github.manuelrtsch.sidetrack.settings.ChangelogScreen
import io.github.manuelrtsch.sidetrack.settings.changelogEntries
import io.github.manuelrtsch.sidetrack.settings.parseChangelog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

@RunWith(AndroidJUnit4::class)
class ChangelogTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private val bundled by lazy { changelogEntries(RuntimeEnvironment.getApplication()) }

    @Test
    fun `the bundled changelog runs from 0_4_0 to the newest release, newest first`() {
        assertEquals(
            listOf(
                "0.5.2",
                "0.5.1",
                "0.5.0",
                "0.4.6",
                "0.4.5",
                "0.4.4",
                "0.4.3",
                "0.4.2",
                "0.4.1",
                "0.4.0"
            ),
            bundled.map { it.version }
        )
    }

    @Test
    fun `every release has a date, a summary and at least one change`() {
        bundled.forEach { entry ->
            assertTrue("${entry.version} has no date", entry.date.isNotBlank())
            assertTrue("${entry.version} has no summary", entry.summary.isNotBlank())
            assertTrue("${entry.version} has no changes", entry.changes.isNotEmpty())
            entry.changes.forEach {
                assertTrue("${entry.version} has an empty change", it.isNotBlank())
            }
        }
    }

    @Test
    fun `a wrapped summary and a wrapped bullet join into one line each`() {
        val entries = parseChangelog(
            """
            1.2.3 | 1 January 2026
            The first line of the
            summary.
            - A change that
              wrapped onto a second line.
            - A short one.
            """.trimIndent()
        )

        assertEquals(
            listOf(
                ChangelogEntry(
                    version = "1.2.3",
                    date = "1 January 2026",
                    summary = "The first line of the summary.",
                    changes = listOf("A change that wrapped onto a second line.", "A short one.")
                )
            ),
            entries
        )
    }

    @Test
    fun `a block without a version header is dropped instead of read as a release`() {
        val entries = parseChangelog(
            """
            Some stray prose that is not a release.

            0.1.0 | 2 January 2026
            What it did.
            - One change.
            """.trimIndent()
        )

        assertEquals(listOf("0.1.0"), entries.map { it.version })
    }

    @Test
    fun `the body is the summary and one paragraph per change`() {
        val entry =
            ChangelogEntry(
                "0.1.0",
                "2 January 2026",
                "What it did.",
                listOf("One change.", "Another.")
            )

        assertEquals("What it did.\n\n• One change.\n\n• Another.", entry.body)
    }

    @Test
    fun `the newest release takes focus and the rows walk with the d-pad`() {
        showChangelog()

        compose.onNodeWithText("Version 0.5.2").assertIsFocused()
        compose.onNodeWithText("Version 0.5.2").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNodeWithText("Version 0.5.1").assertIsFocused()
    }

    @Test
    fun `a row opens its release`() {
        var opened: String? = null
        showChangelog(onOpen = { opened = it })

        // A row that is on screen: ten releases do not fit the viewport, so the newest is the one
        // a return to the list can always reach.
        compose.onNodeWithText("Version 0.5.1").performClick()
        compose.waitForIdle()

        assertEquals("0.5.1", opened)
    }

    @Test
    fun `the reading page takes focus itself so the keypad can scroll it`() {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas {
                    ChangelogEntryScreen(entry = bundled.first(), onBack = {})
                }
            }
        }
        compose.waitForIdle()

        // The text cannot make its own focus stops, so the list is the one that steps the page.
        compose.onNode(hasContentDescription("Changelog") and isFocused()).assertExists()
        compose.onNodeWithText("Sidetrack 0.5.2").assertExists()
    }

    @Test
    fun `a release the file no longer carries says so instead of showing another one`() {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas {
                    ChangelogEntryScreen(entry = null, onBack = {})
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(
            "This release is no longer in the changelog. Open the list again to read another."
        ).assertExists()
    }

    private fun showChangelog(onOpen: (String) -> Unit = {}) {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas {
                    ChangelogScreen(entries = bundled, onBack = {}, onOpen = onOpen)
                }
            }
        }
        compose.waitForIdle()
    }
}
