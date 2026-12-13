package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.data.AuthInput

/**
 * One YouTube Music session, as the rest of the adapter needs it.
 *
 * A cookie session is what an account adds: [cookie] is the header `music.youtube.com` left in the
 * app's web view, [authUser] is the Google account index it was signed in under, and [dataSyncId]
 * is the page id of the channel the session acts as — the brand-account profile, which the API calls
 * `onBehalfOfUser`. A personal account has no such profile, so it must carry none: see [pageIdOf].
 * All three are credentials and none of them may be logged.
 *
 * The anonymous session is the same type with an empty cookie: search and playback answer without
 * one, so "no account" is a session that carries nothing, not a missing session.
 */
data class YouTubeSession(
    val cookie: String? = null,
    val authUser: String = "0",
    val dataSyncId: String? = null,
    val visitorData: String? = null,
    val accountName: String? = null,
    val accountId: String? = null
) {
    /** True when this session carries an account rather than the anonymous visitor YouTube hands out. */
    val hasAccount: Boolean get() = !cookie.isNullOrBlank()

    override fun toString(): String = "YouTubeSession(account=$hasAccount)"
}

/** Who the cookies belong to, as the account endpoints report it. */
data class YouTubeAccount(val id: String, val name: String)

/**
 * What signing in has to prove: that the cookies open an account, and which one. The seam exists so
 * the session and its storage are testable without a network, and so a refused cookie is a named
 * failure rather than a session that looks signed in and 401s on the first library call.
 */
fun interface YouTubeAccountCheck {
    suspend fun accountOf(session: YouTubeSession): YouTubeAccount?
}

/**
 * The page values a web sign-in must read beside the cookie, and the names they travel under.
 *
 * They are what the signed-in page publishes about itself: the extractor's visitor data, the
 * data-sync token `gaiaId||pageId` that names a brand account, and the index of the Google account
 * the page is signed in as. A page that has none of them is anonymous, which is how a refused
 * sign-in looks. The data-sync token is not itself a request identity — [pageIdOf] takes the half
 * that is.
 */
object YouTubePageValues {
    const val VISITOR_DATA = "visitorData"
    const val DATA_SYNC_ID = "dataSyncId"
    const val AUTH_USER = "authUser"

    /** The expressions the sign-in screen evaluates once `music.youtube.com` is signed in. */
    val expressions: Map<String, String> = mapOf(
        VISITOR_DATA to "window.yt && window.yt.config_ ? window.yt.config_.VISITOR_DATA : null",
        DATA_SYNC_ID to "window.yt && window.yt.config_ ? window.yt.config_.DATASYNC_ID : null",
        AUTH_USER to "window.yt && window.yt.config_ ? window.yt.config_.SESSION_INDEX : null"
    )
}

/**
 * The session [input] describes, or null when it carries no cookie at all: a web sign-in that
 * captured nothing is not a session, so the provider refuses it instead of storing an empty one.
 */
fun sessionOf(input: AuthInput.Web): YouTubeSession? {
    if (input.cookie.isBlank()) return null
    return YouTubeSession(
        cookie = input.cookie,
        authUser = accountIndex(input.values[YouTubePageValues.AUTH_USER]),
        dataSyncId = pageIdOf(input.values[YouTubePageValues.DATA_SYNC_ID]),
        visitorData = input.values[YouTubePageValues.VISITOR_DATA]?.takeIf { it.isNotBlank() }
    )
}

/**
 * The page id in a data-sync token, or null when it names no profile.
 *
 * The token is `gaiaId||pageId`, and only the second half is a request identity: it is what
 * `onBehalfOfUser` takes to act as a channel. A personal account's token ends after the delimiter
 * (`110277623446976816946||`), and sending that compound value as an identity is not "the personal
 * account" — it is a page id YouTube cannot resolve, which fails the request outright rather than
 * falling back. So the personal account sends none, which is also what the web client does.
 */
internal fun pageIdOf(dataSyncId: String?): String? {
    val token = dataSyncId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (!token.contains("||")) return token
    return token.substringAfter("||").trim().takeIf { it.isNotEmpty() }
}

/**
 * `SESSION_INDEX` back to the digits the API header takes. A page that never published one was
 * signed in under the first account, which is what the header means by `0`.
 */
internal fun accountIndex(raw: String?): String =
    raw.orEmpty().filter { it.isDigit() }.ifBlank { "0" }
