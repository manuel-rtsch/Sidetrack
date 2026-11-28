package io.github.manuelrtsch.sidetrack.auth

import android.content.Context
import io.github.manuelrtsch.sidetrack.storage.GuardedEncryptedStore
import io.github.manuelrtsch.sidetrack.storage.JsonStore
import org.json.JSONObject

/**
 * The Spotify session in the module's encrypted store: what [EncryptedJsonCredentialStore] already
 * gives every provider (a total [read]/[clear], a [save] that reports a lost session) with the fields
 * mapped here and nothing else.
 *
 * The file name and the JSON keys are legacy: installs that predate this class hold a session under
 * exactly these names, and renaming either would sign every existing user out.
 */
class EncryptedSpotifyCredentialStore(
    context: Context,
    name: String = "sidetracks_spotify",
    store: JsonStore = GuardedEncryptedStore(context, name)
) : EncryptedJsonCredentialStore<SpotifyCredentials>(store),
    SpotifyCredentialStore {
    override fun encode(value: SpotifyCredentials): JSONObject = JSONObject()
        .put(KEY_ACCESS_TOKEN, value.accessToken)
        .put(KEY_REFRESH_TOKEN, value.refreshToken.orEmpty())
        .put(KEY_EXPIRES_AT_MS, value.expiresAtMs)
        .put(KEY_SCOPE, value.scope)
        .put(KEY_TOKEN_TYPE, value.tokenType)

    override fun decode(json: JSONObject): SpotifyCredentials? {
        // A session without an access token is not a session: the file is half-written or from a
        // version that stored something else, and either way the user has to sign in again.
        val accessToken = json.readString(KEY_ACCESS_TOKEN) ?: return null
        return SpotifyCredentials(
            accessToken = accessToken,
            // JSON has no null: an absent refresh token is stored as the empty string.
            refreshToken = json.readString(KEY_REFRESH_TOKEN),
            expiresAtMs = json.optLong(KEY_EXPIRES_AT_MS),
            scope = json.optString(KEY_SCOPE),
            tokenType = json.readString(KEY_TOKEN_TYPE) ?: BEARER
        )
    }

    private companion object {
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
        const val KEY_EXPIRES_AT_MS = "expires_at_ms"
        const val KEY_SCOPE = "scope"
        const val KEY_TOKEN_TYPE = "token_type"
    }
}
