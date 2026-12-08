package io.github.manuelrtsch.sidetrack.bridge

/**
 * Testable edge of the JNI library. Calls are blocking; `NativeSpotifyGateway` moves them to IO.
 */
interface SpotifyNative {
    val isAvailable: Boolean

    fun initialize(): Boolean
    fun setTmpDir(path: String)
    fun setCacheDir(path: String, sizeLimitBytes: Long)

    /**
     * Connects a librespot session. Returns null on success, otherwise the transport's own reason.
     *
     * The reason is developer-facing: it can name a host, a port or a TLS state. It exists because
     * an access-point failure happens before any request is made, so nothing else on the way up can
     * describe it — a bare boolean left a device-specific failure undiagnosable.
     */
    fun connect(accessToken: String): String?

    /**
     * Stores [accessToken] for the calls that read it and reports how the session took it.
     *
     * Null means accepted. [TOKEN_CHANGED] means the session is alive but was opened with another
     * OAuth token: the new one is stored and only a rebuilt session may hold a new access-point
     * credential, so callers keep the session instead of treating it as a failure. A dead session
     * answers [SESSION_INVALID] or [SESSION_NOT_CONNECTED] and does need rebuilding.
     */
    fun setAccessToken(accessToken: String): String?
    fun disconnect()

    /**
     * Whether a player is attached to the live session. A reconnect replaces the session and drops
     * the player, so this is the only reliable answer; a cached flag on the Kotlin side can be
     * stale.
     */
    fun hasPlayer(): Boolean
    fun createPlayer(bitrateKbps: Int, normalization: Boolean, gapless: Boolean): Boolean
    fun recreatePlayer(bitrateKbps: Int, normalization: Boolean, gapless: Boolean): Boolean
    fun preload(uri: String): Boolean

    /** Output multiplier, 0..1. Applied by the mixer between decoded samples. */
    fun setVolume(multiplier: Float) = Unit

    fun load(uri: String, positionMs: Long, autoplay: Boolean): Boolean

    /**
     * The account's plan as librespot read it from the login `ProductInfo` packet: `"premium"`,
     * `"free"`, … Null when the session has no attributes yet, or when the bridge is absent.
     *
     * The playback transport already holds this, so asking it costs no request; the Web API is
     * only a fallback, and it is a separate, rate-limited quota.
     */
    fun accountType(): String? = null

    fun play(): Boolean
    fun pause(): Boolean
    fun stop(): Boolean
    fun seek(positionMs: Long): Boolean
    fun readAudio(timeoutMs: Long): ByteArray?
    fun drainAudio()
    fun audioFormat(): String?
    fun pollEvent(): String?

    /** Returns `{"items":[...],"total":n}`; `total` is omitted when the endpoint can't report it. */
    fun catalogLibrary(filter: String, offset: Long, limit: Long): String?
    fun catalogCollection(kind: String, id: String, offset: Long, limit: Long): String?
    fun catalogArtist(id: String): String?
    fun catalogAlbumsBy(id: String, offset: Long, limit: Long): String?
    fun catalogTopTracks(id: String, offset: Long, limit: Long): String?
    fun catalogSongRadio(id: String, limit: Long): String?
    fun catalogArtistRadio(id: String, limit: Long): String?
    fun catalogSearch(query: String, scopes: String, offset: Long, limit: Long): String?

    fun collectionContains(set: String, uris: String): String?
    fun collectionWrite(set: String, uris: String, removed: Boolean): Boolean

    /** Whether the playlist already holds [uri]. Returns `"true"`/`"false"`, or null on failure. */
    fun playlistContains(id: String, uri: String): String? = null

    fun playlistSaved(id: String): String?
    fun playlistSave(id: String, save: Boolean): Boolean

    /** Appends [uris] to a playlist. Returns the index the first item landed at, or null. */
    fun playlistItemsAdd(id: String, uris: String): String?

    /** Removes [uris] from a playlist. Returns `"ok"`, or `{"error": "..."}` on refusal. */
    fun playlistItemsRemove(id: String, uris: String): String?

    /** Renames a playlist. Returns `"ok"`, or `{"error": "..."}` on refusal. */
    fun playlistRename(id: String, name: String): String? = null

    companion object {
        /** The token rotated; the session behind it is still authenticated and playable. */
        const val TOKEN_CHANGED = "SESSION_TOKEN_CHANGED"

        /** librespot closed the access point or the keep-alive timed out. */
        const val SESSION_INVALID = "SESSION_INVALID"

        /** No session has been connected yet. */
        const val SESSION_NOT_CONNECTED = "SESSION_NOT_CONNECTED"
    }
}
