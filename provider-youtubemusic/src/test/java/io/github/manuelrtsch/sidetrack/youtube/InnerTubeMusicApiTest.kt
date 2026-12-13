package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The one network failure the adapter has to tell apart: a refused cookie.
 *
 * YouTube answers 401 or 403 when it has stopped accepting a session. That is not a network failure —
 * the same read over the same connection works anonymously — so it has to travel as an expiry, or the
 * UI tells a user with a dead cookie to check their connection.
 */
class InnerTubeMusicApiTest {

    @Test fun `a refused library read is an expired account, not a network failure`() = runTest {
        val api = InnerTubeMusicApi.create(
            YouTubeSession(cookie = COOKIE),
            client(HttpStatusCode.Unauthorized)
        )

        val failure = runCatching { api.library(LibrarySection.Liked) }.exceptionOrNull()

        assertEquals(ServiceFailure.AuthenticationExpired, (failure as ServiceException).failure)
        api.close()
    }

    @Test fun `a forbidden library read is the same expiry`() = runTest {
        val api = InnerTubeMusicApi.create(
            YouTubeSession(cookie = COOKIE),
            client(HttpStatusCode.Forbidden)
        )

        val failure = runCatching { api.library(LibrarySection.Liked) }.exceptionOrNull()

        assertEquals(ServiceFailure.AuthenticationExpired, (failure as ServiceException).failure)
        api.close()
    }

    private fun client(status: HttpStatusCode) = HttpClient(MockEngine { respond("", status) }) {
        followRedirects = false
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }

    private companion object {
        const val COOKIE = "SID=abc; SAPISID=sapisid-secret"
    }
}
