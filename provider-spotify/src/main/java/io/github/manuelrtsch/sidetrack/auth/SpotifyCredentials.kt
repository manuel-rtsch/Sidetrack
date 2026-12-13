package io.github.manuelrtsch.sidetrack.auth

/**
 * One Spotify session: the token the catalog and librespot present, and what it takes to renew it.
 *
 * [refreshToken] is nullable because a refresh response need not rotate one; it is kept from the
 * previous session in that case. [expiresAtMs] is wall-clock milliseconds, not elapsed realtime:
 * the token stays valid across a reboot, so the deadline has to be stored as a real timestamp.
 */
data class SpotifyCredentials(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtMs: Long,
    val scope: String,
    val tokenType: String = BEARER
) {
    /**
     * True when the token is within [REFRESH_WINDOW_MS] of its expiry, or already past it. The
     * window is there so a token is renewed while it still works: a request that starts a second
     * before the deadline would otherwise be refused by Spotify after the round trip.
     */
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs <= nowMs + REFRESH_WINDOW_MS

    companion object {
        /** How early a token counts as expired, so no request races the deadline. */
        const val REFRESH_WINDOW_MS = 60_000L
    }
}

/** The token type Spotify hands out; also the fallback when a response omits `token_type`. */
internal const val BEARER = "Bearer"

/**
 * Where a Spotify session lives. Every method is total by contract: this store is read while the UI
 * composes and cleared on sign-out, so losing the keystore key must read as "signed out" instead of
 * taking the process down. Only [save] may complain, because a session that will not survive the
 * next launch is something the user has to be told.
 */
interface SpotifyCredentialStore {
    /** The stored session, or null when there is none or it cannot be read. */
    fun read(): SpotifyCredentials?

    /** Keeps [credentials]; throws [CredentialPersistenceException] when the device refused. */
    fun save(credentials: SpotifyCredentials)

    /** Forgets the session. Clearing a store that is already gone is still signed out. */
    fun clear()
}
