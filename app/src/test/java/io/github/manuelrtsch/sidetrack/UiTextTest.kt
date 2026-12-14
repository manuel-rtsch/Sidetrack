package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.resolve
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The bridge between resource references held in state and the string a renderer draws. */
@RunWith(AndroidJUnit4::class)
class UiTextTest {

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun `a plain resource resolves without arguments`() {
        assertEquals(
            "Sidetrack keypad",
            UiText.of(R.string.keypad_service_label).resolve(resources)
        )
    }

    @Test
    fun `argument-free copy stays plain`() {
        assertEquals(UiText.Plain(R.string.app_name), UiText.of(R.string.app_name))
    }
}
