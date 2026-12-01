package io.github.manuelrtsch.sidetrack.youtube

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.models.response.AccountsListResponse
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json

/**
 * Proves a captured session against YouTube before it is stored.
 *
 * `account/accounts_list` is the endpoint the web player calls to switch channels, so it answers
 * both questions at once: whether the cookies are still good, and which Google account (or brand
 * account) they belong to. A cookie that YouTube refuses comes back null and the sign-in screen
 * says so, rather than a session that looks signed in and fails on the first library call.
 *
 * The client is its own and short-lived: verification happens once, before a session exists, and
 * a failed attempt should not leave a connection pool behind.
 */
class InnerTubeAccountCheck(
    /**
     * A client per attempt: verification happens once, before a session exists, and a failed one
     * should leave no connection pool behind. Tests hand in one built over a mock engine.
     */
    private val client: () -> HttpClient = InnerTubeMusicApi::client
) : YouTubeAccountCheck {

    override suspend fun accountOf(session: YouTubeSession): YouTubeAccount? {
        val cookie = session.cookie ?: return null
        val http = client()
        val tube = InnerTube(http)
        return try {
            tube.replaceSession(
                cookie = cookie,
                visitorData = session.visitorData,
                dataSyncId = session.dataSyncId,
                authUser = session.authUser,
                useLoginForBrowse = true
            )
            // A refused cookie surfaces as an HTTP failure here; "no account" is the honest answer.
            val body = runCatching { tube.accountsList(YouTubeClient.WEB_REMIX).bodyAsText() }.getOrNull()
            body?.let(YouTubeAccounts::parse)
        } finally {
            runCatching { tube.close() }
            runCatching { http.close() }
        }
    }
}

/**
 * The accounts an `accounts_list` answer carries, reduced to the one a session was signed in as.
 *
 * The selected channel is the one the page was showing, so it wins; a page with no selection (a
 * menu that only enumerated channels) falls back to the first. Both readings are YouTube's own
 * order, never a guess at the cookie.
 */
internal object YouTubeAccounts {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String): YouTubeAccount? {
        val accounts = runCatching { json.decodeFromString<AccountsListResponse>(body).extractAccounts() }
            .getOrDefault(emptyList())
            // A menu item with no name of any kind is a renderer the walk could not read, not an
            // account: storing it would show "Account" as if that were the user's channel.
            .filter { it.name.isNotBlank() || !it.channelHandle.isNullOrBlank() || !it.byline.isNullOrBlank() }
        val account = accounts.firstOrNull { it.isSelected } ?: accounts.firstOrNull() ?: return null
        return YouTubeAccount(
            id = account.pageId?.takeIf { it.isNotBlank() } ?: account.dataSyncId?.takeIf { it.isNotBlank() } ?: "youtube",
            name = account.displayName
        )
    }
}
