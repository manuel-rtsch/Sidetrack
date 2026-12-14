package io.github.manuelrtsch.sidetrack.auth

import io.github.manuelrtsch.sidetrack.data.HTTP_TIMEOUT_MS
import io.github.manuelrtsch.sidetrack.data.httpFetch
import io.github.manuelrtsch.sidetrack.data.urlEncode
import java.io.IOException
import org.json.JSONObject

/**
 * Spotify's token endpoint: the two grants the sign-in needs. The interface exists so the round trip
 * in [SpotifyAuth] can be driven without a network, an account or a clock.
 *
 * Both calls are suspending and are expected to fail with [IOException]; the caller decides what a
 * refused refresh means for the UI.
 */
interface SpotifyTokenClient {
    /** Redeems [code] for a session. [verifier] is the PKCE secret behind the challenge sent with it. */
    suspend fun exchange(
        clientId: String,
        code: String,
        verifier: String,
        redirectUri: String
    ): SpotifyCredentials

    /**
     * Renews [refreshToken]. A response that rotates the refresh token replaces it; one that does
     * not keeps the caller's, which is the only copy of the longer-lived credential there is.
     */
    suspend fun refresh(clientId: String, refreshToken: String): SpotifyCredentials
}

/**
 * [SpotifyTokenClient] over HTTPS, through [httpFetch].
 *
 * There is no client secret: RFC 8252 forbids one in an installed app, so the PKCE verifier is the
 * proof that the app redeeming the code is the app that asked for it. The timeout is short on
 * purpose — a token request that hangs must fail the sign-in instead of holding the listener until
 * the callback timeout expires.
 */
class HttpSpotifyTokenClient(private val tokenUrl: String = TOKEN_URL) : SpotifyTokenClient {
    override suspend fun exchange(
        clientId: String,
        code: String,
        verifier: String,
        redirectUri: String
    ): SpotifyCredentials = request(
        form(
            "grant_type" to "authorization_code",
            "code" to code,
            "redirect_uri" to redirectUri,
            "client_id" to clientId,
            "code_verifier" to verifier
        ),
        // An exchange has no earlier session to fall back on: no refresh token means one was not
        // granted, and the next sign-in has to be a full round trip.
        previousRefresh = null
    )

    override suspend fun refresh(clientId: String, refreshToken: String): SpotifyCredentials =
        request(
            form(
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken,
                "client_id" to clientId
            ),
            previousRefresh = refreshToken
        )

    private suspend fun request(form: String, previousRefresh: String?): SpotifyCredentials {
        val response = httpFetch(
            url = tokenUrl,
            method = "POST",
            headers = mapOf("Accept" to "application/json", "Content-Type" to FORM_CONTENT_TYPE),
            body = form,
            timeoutMs = HTTP_TIMEOUT_MS
        )
        // Readability before status: Spotify's error bodies are JSON, and only JSON can explain a
        // refusal. An HTML body (a proxy, a captive portal) has nothing to quote but the status, so
        // it is reported as unreadable rather than as a mysterious success or failure.
        val json = runCatching { JSONObject(response.body) }.getOrNull()
            ?: throw IOException(
                "Spotify returned an unreadable token response (HTTP ${response.status})"
            )
        if (!response.isSuccess) {
            val description = json.optString("error_description")
            throw IOException(
                description.ifEmpty {
                    "Spotify token request failed (HTTP ${response.status})"
                }
            )
        }
        val accessToken = json.optString("access_token")
        if (accessToken.isEmpty()) throw IOException("Spotify did not return an access token")
        // A negative lifetime is nonsense that would read as already expired; zero is the honest
        // version of it, and one refresh more than strictly needed is cheap.
        val expiresInSeconds = json.optLong("expires_in").coerceAtLeast(0L)
        return SpotifyCredentials(
            accessToken = accessToken,
            refreshToken = json.optString("refresh_token").ifEmpty { previousRefresh },
            expiresAtMs = System.currentTimeMillis() + expiresInSeconds * 1000L,
            scope = json.optString("scope"),
            tokenType = json.optString("token_type").ifEmpty { BEARER }
        )
    }

    /** `application/x-www-form-urlencoded`, with the same escaping on every value. */
    private fun form(vararg fields: Pair<String, String>): String =
        fields.joinToString("&") { (name, value) ->
            "$name=${urlEncode(value)}"
        }

    companion object {
        /** Spotify's token endpoint. */
        const val TOKEN_URL = "https://accounts.spotify.com/api/token"

        private const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded"
    }
}
