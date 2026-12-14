package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.auth.SpotifyPkce
import io.github.manuelrtsch.sidetrack.auth.SpotifyPkce.Callback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The PKCE primitives and the one place a loopback request is classified. Pure functions, so this
 * runs on a plain JVM: nothing here should ever need a device, a browser or a network.
 */
class SpotifyPkceTest {
    private val urlSafe = Regex("^[A-Za-z0-9_-]+$")

    // --- verifier, state, challenge ------------------------------------------------------------

    @Test fun `the challenge reproduces RFC 7636's appendix B vector`() {
        val challenge = SpotifyPkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")

        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", challenge)
    }

    @Test fun `a verifier is url safe inside the RFC length and differs on every draw`() {
        val first = SpotifyPkce.verifier()
        val second = SpotifyPkce.verifier()

        assertTrue("length was ${first.length}", first.length in 43..128)
        assertTrue("alphabet was $first", urlSafe.matches(first))
        assertNotEquals(first, second)
    }

    @Test fun `state is url safe non empty and never repeats`() {
        val first = SpotifyPkce.state()

        assertTrue(first.isNotEmpty())
        assertTrue(urlSafe.matches(first))
        assertNotEquals(first, SpotifyPkce.state())
    }

    // --- authorize URL -------------------------------------------------------------------------

    @Test fun `the authorize url carries the code flow the challenge and the encoded scope`() {
        val url = SpotifyPkce.authorizationUrl(
            clientId = "client id",
            redirectUri = "http://127.0.0.1:1234/login",
            challenge = "chal/enge",
            state = "st ate",
            scopes = "streaming user-read-private"
        )

        assertTrue(url.startsWith("https://accounts.spotify.com/authorize?"))
        assertTrue(url.contains("client_id=client+id"))
        assertTrue(url.contains("response_type=code"))
        assertTrue(url.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A1234%2Flogin"))
        assertTrue(url.contains("scope=streaming+user-read-private"))
        assertTrue(url.contains("state=st+ate"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("code_challenge=chal%2Fenge"))
        // The documented order: a server may care about nothing else, but a test can see a swap.
        val order = listOf(
            "client_id=",
            "response_type=",
            "redirect_uri=",
            "scope=",
            "state=",
            "code_challenge_method=",
            "code_challenge="
        ).map { url.indexOf(it) }
        assertTrue(order.all { it >= 0 })
        assertEquals(order, order.sorted())
    }

    // --- callback classification ---------------------------------------------------------------

    @Test fun `a code with the expected state is a code`() {
        assertEquals(
            Callback.Code("abc"),
            SpotifyPkce.parseCallback("/login?code=abc&state=xyz", "xyz")
        )
    }

    @Test fun `a mismatched state fails even when it carries a code`() {
        val callback = SpotifyPkce.parseCallback("/login?code=abc&state=other", "xyz")

        assertEquals(Callback.Failure("Sign-in could not be verified — please try again"), callback)
    }

    @Test fun `access denied reads as cancelled before the state is looked at`() {
        val callback = SpotifyPkce.parseCallback("/login?error=access_denied&state=other", "xyz")

        assertEquals(Callback.Failure("Sign-in was cancelled"), callback)
    }

    @Test fun `any other error is named in the failure`() {
        val callback = SpotifyPkce.parseCallback("/login?error=invalid_scope&state=xyz", "xyz")

        assertEquals(Callback.Failure("Spotify rejected the sign-in: invalid_scope"), callback)
    }

    @Test fun `a callback without a code fails`() {
        assertEquals(
            Callback.Failure("Spotify did not return an authorization code"),
            SpotifyPkce.parseCallback("/login?state=xyz", "xyz")
        )
        assertEquals(
            Callback.Failure("Spotify did not return an authorization code"),
            SpotifyPkce.parseCallback("/login?state=xyz&code=", "xyz")
        )
    }

    @Test fun `a favicon probe and the root are not callbacks`() {
        assertFalse(SpotifyPkce.isCallback("/favicon.ico"))
        assertFalse(SpotifyPkce.isCallback("/"))
        assertFalse(SpotifyPkce.isCallback("/login-x"))
        assertFalse(SpotifyPkce.isCallback("/loginx"))
        assertTrue(SpotifyPkce.isCallback("/login"))
        assertTrue(SpotifyPkce.isCallback("/login?code=abc"))

        assertEquals(Callback.Ignored, SpotifyPkce.parseCallback("/favicon.ico", "xyz"))
        assertEquals(Callback.Ignored, SpotifyPkce.parseCallback("/", "xyz"))
        assertEquals(Callback.Ignored, SpotifyPkce.parseCallback("", "xyz"))
    }

    @Test fun `a fragment and percent encoded values are parsed`() {
        val callback = SpotifyPkce.parseCallback("/login?code=a%2Fb+c&state=s%20t#fragment", "s t")

        assertEquals(Callback.Code("a/b c"), callback)
    }

    @Test fun `an empty segment is skipped and a pair without a value is empty`() {
        val callback = SpotifyPkce.parseCallback("/login?state=xyz&&code=abc&flag", "xyz")

        assertEquals(Callback.Code("abc"), callback)
    }
}
