package io.github.manuelrtsch.sidetrack.auth

import io.github.manuelrtsch.sidetrack.data.urlEncode
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The browser half of the sign-in: RFC 7636's PKCE primitives, the authorize URL, and the one
 * classification function for what comes back.
 *
 * Kept free of Android types so the round trip's only untestable part is the browser itself.
 * [SecureRandom] is a parameter only so a test can make the draws reproducible; every caller uses
 * the default.
 */
object SpotifyPkce {
    /**
     * 64 random bytes become 86 Base64-URL characters, comfortably inside RFC 7636's 43–128 and
     * more entropy than a request needs: the verifier is what proves the app that redeemed the
     * code is the app that started the flow.
     */
    private const val VERIFIER_BYTES = 64

    private const val CHALLENGE_METHOD = "S256"

    /** Spotify's authorize endpoint. The token endpoint lives beside the token client. */
    internal const val AUTHORIZE_URL = "https://accounts.spotify.com/authorize"

    /** The one path the loopback listener answers on; anything else is a browser probe. */
    internal const val CALLBACK_PATH = "/login"

    /** The user pressed Cancel on Spotify's consent page. */
    private const val CANCELLED = "Sign-in was cancelled"

    private const val UNVERIFIED = "Sign-in could not be verified — please try again"

    private const val NO_CODE = "Spotify did not return an authorization code"

    /** A fresh code verifier, Base64-URL without padding. */
    fun verifier(random: SecureRandom = SecureRandom()): String = base64Url(randomBytes(random))

    /**
     * The S256 challenge for [verifier]: Base64-URL of its SHA-256 digest. ASCII is the RFC's
     * encoding for the verifier, and the verifier's alphabet is ASCII anyway.
     */
    fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance(
            "SHA-256"
        ).digest(verifier.toByteArray(Charsets.US_ASCII))
        return base64Url(digest)
    }

    /**
     * A fresh CSRF token. It is the same generator as [verifier]: the state round trip needs the
     * same unguessability as the PKCE secret, and there is no reason for a second scheme.
     */
    fun state(random: SecureRandom = SecureRandom()): String = verifier(random)

    /**
     * The URL the browser opens. The parameters are form-encoded in the documented order, and
     * `response_type`/`code_challenge_method` are the literals Spotify's authorization-code flow
     * requires: a native app never sends a client secret, which is why PKCE is here at all.
     */
    fun authorizationUrl(
        clientId: String,
        redirectUri: String,
        challenge: String,
        state: String,
        scopes: String
    ): String {
        val parameters = listOf(
            "client_id" to clientId,
            "response_type" to "code",
            "redirect_uri" to redirectUri,
            "scope" to scopes,
            "state" to state,
            "code_challenge_method" to CHALLENGE_METHOD,
            "code_challenge" to challenge
        )
        return parameters.joinToString(
            separator = "&",
            prefix = "$AUTHORIZE_URL?"
        ) { (name, value) ->
            "$name=${urlEncode(value)}"
        }
    }

    /**
     * True when [target] is the redirect rather than a probe. The comparison is on the path alone
     * and exact, so `/loginx` and `/login-x` are not the redirect even though they start alike —
     * a prefix test would hand the code to any path a browser happens to request.
     */
    fun isCallback(target: String): Boolean = pathOf(target) == CALLBACK_PATH

    /**
     * What one loopback request means. The order of the checks is the point: an error outranks a
     * state mismatch (a user who pressed Cancel never got a state to compare), and a state
     * mismatch outranks a code, because a code that arrives with the wrong state is exactly the
     * injected redirect the state exists to catch.
     */
    fun parseCallback(target: String, expectedState: String): Callback {
        if (!isCallback(target)) return Callback.Ignored
        val parameters = queryParameters(target)
        val error = parameters["error"]
        if (error != null) {
            val message = if (error ==
                "access_denied"
            ) {
                CANCELLED
            } else {
                "Spotify rejected the sign-in: $error"
            }
            return Callback.Failure(message)
        }
        val state = parameters["state"]
        if (state != expectedState) return Callback.Failure(UNVERIFIED)
        val code = parameters["code"]
        if (code.isNullOrEmpty()) return Callback.Failure(NO_CODE)
        return Callback.Code(code)
    }

    /** One classified loopback request. */
    sealed interface Callback {
        /** The redirect carried a code for the state the app asked for. */
        data class Code(val code: String) : Callback

        /** The sign-in ended without a code; [message] is shown to the user as written. */
        data class Failure(val message: String) : Callback

        /** Not the redirect: a favicon probe, a reload of the waiting page, a malformed request. */
        data object Ignored : Callback
    }

    /** Everything before the first `?` and before the first `#`, in whichever order they appear. */
    private fun pathOf(target: String): String = target.substringBefore('?').substringBefore('#')

    private fun queryParameters(target: String): Map<String, String> {
        val start = target.indexOf('?')
        if (start < 0) return emptyMap()
        val query = target.substring(start + 1).substringBefore('#')
        val parameters = mutableMapOf<String, String>()
        for (segment in query.split('&')) {
            if (segment.isEmpty()) continue
            // A pair without '=' carries an empty value rather than being dropped: `?code=` and
            // `?code` differ for a server, not for us.
            val name = segment.substringBefore('=')
            val value = if (segment.contains('=')) segment.substringAfter('=') else ""
            parameters[decode(name)] = decode(value)
        }
        return parameters
    }

    private fun randomBytes(random: SecureRandom): ByteArray =
        ByteArray(VERIFIER_BYTES).also(random::nextBytes)

    /** Base64-URL without padding: the alphabet RFC 7636 allows, in the JDK since API 26. */
    private fun base64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** Form decoding, tolerant of the escapes a stray probe may carry. */
    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
