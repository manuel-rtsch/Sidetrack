package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.more
import io.github.manuelrtsch.sidetrack.core.resolve
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.search.searchFieldStateDescription
import io.github.manuelrtsch.sidetrack.search.searchHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The hint under "Search in" explains why Done does nothing yet. With the on-screen keyboard up the
 * body is only as tall as the IME leaves it, so the line fell past the edge and was drawn cut in
 * half by the keyboard; with the keyboard up the hint is now not drawn at all, and the same rule is
 * carried by the field's own state description instead.
 */
@RunWith(AndroidJUnit4::class)
class SearchHintPolicyTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun `the hint is not drawn under the on-screen keyboard`() {
        assertNull(searchHint(typed = "", keyboardVisible = true))
        assertNull(searchHint(typed = "b", keyboardVisible = true))
        assertNull(searchHint(typed = "bowie", keyboardVisible = true))
    }

    @Test
    fun `an empty field asks for two letters`() {
        assertEquals(
            "Type at least two letters",
            searchHint(typed = "", keyboardVisible = false)?.resolve(resources)
        )
        assertEquals(
            "Type at least two letters",
            searchHint(typed = "   ", keyboardVisible = false)?.resolve(resources)
        )
    }

    @Test
    fun `one letter asks for more`() {
        assertEquals(
            "Keep typing",
            searchHint(typed = "b", keyboardVisible = false)?.resolve(resources)
        )
        assertEquals(
            "Keep typing",
            searchHint(typed = " b ", keyboardVisible = false)?.resolve(resources)
        )
    }

    @Test
    fun `a searchable term points at Done`() {
        assertEquals(
            "Press Done to search",
            searchHint(typed = "bo", keyboardVisible = false)?.resolve(resources)
        )
        assertEquals(
            "Press Done to search",
            searchHint(typed = "bowie", keyboardVisible = false)?.resolve(resources)
        )
    }

    @Test
    fun `a term too short is announced on the field`() {
        assertEquals(
            "Keep typing, at least two letters",
            searchFieldStateDescription("b")?.resolve(resources)
        )
        assertEquals(
            "Keep typing, at least two letters",
            searchFieldStateDescription(" b ")?.resolve(resources)
        )
    }

    @Test
    fun `an empty or searchable field says nothing extra`() {
        assertNull(searchFieldStateDescription(""))
        assertNull(searchFieldStateDescription("   "))
        assertNull(searchFieldStateDescription("bo"))
    }
}
