package io.github.manuelrtsch.sidetrack

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.catalogNotice
import io.github.manuelrtsch.sidetrack.app.playbackNotice
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A server that rejects the password it was given and a server that has forgotten the session used
 * to read the same, and only one of the two is fixed by signing in again.
 */
@RunWith(AndroidJUnit4::class)
class ServiceMessageTest {
    @Test
    fun `a rejected password names the credentials instead of an expiry`() {
        val error = ServiceException(ServiceFailure.InvalidCredentials, "Wrong username or password")

        assertEquals(UiText.of(R.string.service_wrong_credentials), catalogNotice(error, online = true))
        assertEquals(UiText.of(R.string.service_wrong_credentials), playbackNotice(error, online = true))
    }

    @Test
    fun `an expired session keeps saying so`() {
        val error = ServiceException(ServiceFailure.AuthenticationExpired, "session lost")

        assertEquals(UiText.of(R.string.service_session_expired), catalogNotice(error, online = true))
    }
}
