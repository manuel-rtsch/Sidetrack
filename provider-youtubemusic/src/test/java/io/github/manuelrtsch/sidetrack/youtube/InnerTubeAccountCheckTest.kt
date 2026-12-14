package io.github.manuelrtsch.sidetrack.youtube

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The one network call signing in makes: the cookies travel as the account's identity, and the
 * answer names the channel. A mock engine keeps the request observable, so what is asserted is the
 * header the API will really see, not that a function was called.
 */
class InnerTubeAccountCheckTest {

    @Test fun `the cookies are sent as a session and the answer names the account`() = runTest {
        val engine =
            MockEngine {
                respond(
                    ACCOUNTS,
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json")
                )
            }
        val check = InnerTubeAccountCheck { client(engine) }

        val account = check.accountOf(
            YouTubeSession(cookie = COOKIE, authUser = "1", dataSyncId = "sync")
        )

        assertEquals("page-1", account?.id)
        assertEquals("Fixture channel", account?.name)
        val request = engine.requestHistory.single()
        assertTrue(request.headers["Cookie"].orEmpty().contains("SAPISID=sapisid-secret"))
        assertTrue(request.headers["Authorization"].orEmpty().startsWith("SAPISIDHASH"))
        assertEquals("1", request.headers["X-Goog-AuthUser"])
        // The channel switcher is not a YouTube Music endpoint: as WEB_REMIX it answers "OK" with no
        // accounts, which the check would read as a refused cookie. WEB is the client that works.
        assertEquals("www.youtube.com", request.url.host)
        assertEquals("1", request.headers["X-YouTube-Client-Name"])
    }

    @Test fun `an acknowledgement instead of a list is no account`() = runTest {
        // What WEB_REMIX answers: a 200 whose only body is "OK". Reading it as success would store
        // a session YouTube just declined to describe.
        val engine =
            MockEngine {
                respond(
                    ACK,
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json")
                )
            }
        val check = InnerTubeAccountCheck { client(engine) }

        assertNull(check.accountOf(YouTubeSession(cookie = COOKIE)))
    }

    @Test fun `a refused answer is no account, not an exception`() = runTest {
        val engine = MockEngine { respond("", HttpStatusCode.Unauthorized) }
        val check = InnerTubeAccountCheck { client(engine) }

        assertNull(check.accountOf(YouTubeSession(cookie = COOKIE)))
    }

    @Test fun `an anonymous session is never sent to YouTube`() = runTest {
        val engine =
            MockEngine {
                respond(
                    ACCOUNTS,
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json")
                )
            }
        val check = InnerTubeAccountCheck { client(engine) }

        assertNull(check.accountOf(YouTubeSession()))

        assertTrue(engine.requestHistory.isEmpty())
    }

    private fun client(engine: MockEngine) = HttpClient(engine) {
        followRedirects = false
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }

    private companion object {
        const val COOKIE = "SID=abc; SAPISID=sapisid-secret; __Secure-3PAPISID=secure"

        val ACK = """
            {"responseContext":{"serviceTrackingParams":[]},"selectText":{"runs":[{"text":"OK"}]}}
        """.trimIndent()

        val ACCOUNTS = """
            {"actions":[{"getMultiPageMenuAction":{"menu":{"multiPageMenuRenderer":{"sections":[
              {"accountSectionListRenderer":{"contents":[
                {"accountItemSectionRenderer":{"contents":[
                  {"accountItem":{
                    "accountName":{"runs":[{"text":"Fixture channel"}]},
                    "isSelected":true,
                    "serviceEndpoint":{"selectActiveIdentityEndpoint":{"supportedTokens":[
                      {"pageIdToken":{"pageId":"page-1"}},
                      {"datasyncIdToken":{"datasyncIdToken":"sync"}}
                    ]}}
                  }}
                ]}}
              ]}}
            ]}}}}]}
        """.trimIndent()
    }
}
