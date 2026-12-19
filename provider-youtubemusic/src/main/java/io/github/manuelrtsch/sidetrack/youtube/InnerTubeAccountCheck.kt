package io.github.manuelrtsch.sidetrack.youtube

import android.util.Log
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.YouTubeClient
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Proves a captured session against YouTube before it is stored.
 *
 * `account/accounts_list` is the endpoint the web player calls to switch channels, so it answers
 * both questions at once: whether the cookies are still good, and which Google account (or brand
 * account) they belong to. A cookie that YouTube refuses comes back null and the sign-in screen
 * says so, rather than a session that looks signed in and fails on the first library call.
 *
 * A call that never got an answer is not a refusal: the device may have had no route at all. That
 * case is thrown as [ServiceFailure.Network] so the screen can name the connection instead of
 * telling a user with working cookies to sign in again.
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
            // Anything else — no route, a timeout, a body the library cannot encode — is named in the
            // log with its cause, because "no answer" alone cannot tell a refused cookie apart from a
            // network the device never had.
            val response = try {
                tube.accountsList(CHANNEL_SWITCHER_CLIENT)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Anything that escapes the call itself — no route, a timeout, a TLS failure — says
                // nothing about the cookies, so it is reported as the transport failure it is.
                Log.w(TAG, "accounts_list threw ${e::class.java.name}: ${e.message}", e)
                throw ServiceException(ServiceFailure.Network, UNREACHABLE, e)
            }
            val body = runCatching { response.bodyAsText() }.getOrNull()
                ?: return refuse("HTTP ${response.status}, unreadable body", null)
            YouTubeAccounts.parse(body) ?: refuse(
                "HTTP ${response.status}, ${body.length} chars, cookies ${cookie.length}" +
                    " sapisid=${cookie.contains("SAPISID=")}",
                body
            )
        } finally {
            ignoreFailure { tube.close() }
            ignoreFailure { http.close() }
        }
    }

    /**
     * Why a session was refused, as far as it can be said without printing the cookies. An error
     * answer's own words are the useful part — "UNAUTHENTICATED" and "INVALID_ARGUMENT" need
     * different fixes — and they name no credential, so a short excerpt travels with the log.
     */
    private fun refuse(reason: String, answer: String?): YouTubeAccount? {
        val excerpt = answer?.replace(WHITESPACE, " ")?.replace(EMAIL, "<email>")?.take(240)
        Log.w(TAG, "accounts_list refused: $reason${excerpt?.let { " — $it" }.orEmpty()}")
        return null
    }

    private companion object {
        const val TAG = "SidetrackYouTube"

        const val UNREACHABLE =
            "YouTube Music could not be reached to check that sign-in. Check the connection and try again."

        /**
         * The client the channel switcher is called as. This endpoint is not scoped to YouTube
         * Music: asked as `WEB_REMIX` it answers `200 OK` with `selectText: "OK"` and no accounts,
         * which reads exactly like a refused cookie. The plain web client is what the browser uses
         * to switch channels, and what the SAPISIDHASH origin is computed for.
         */
        val CHANNEL_SWITCHER_CLIENT = YouTubeClient.WEB

        val WHITESPACE = Regex("""\s+""")

        val EMAIL = Regex("""[\w.+-]+@[\w-]+\.[a-zA-Z.]+""")
    }
}

/**
 * The accounts an `accounts_list` answer carries, reduced to the one a session was signed in as.
 *
 * The endpoint answers in two shapes depending on which renderer the response preloads: a popup
 * menu of `accountItem`s and a channel switcher page of `accountItemRenderer`s. Both are walked by
 * name rather than through a typed model, because the library's model is strict about every field a
 * newer answer may have changed — and a strict decode that fails is indistinguishable from "no
 * account", which is exactly the failure this check exists to avoid.
 *
 * The selected channel is the one the page was showing, so it wins; an answer with no selection (a
 * menu that only enumerated channels) falls back to the first. Both readings are YouTube's own
 * order, never a guess at the cookie.
 */
internal object YouTubeAccounts {
    private const val POPUP_ITEM = "accountItem"
    private const val PAGE_ITEM = "accountItemRenderer"
    private const val FALLBACK_ID = "youtube"

    fun parse(body: String): YouTubeAccount? {
        val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return null
        val accounts = (
            MusicJson.objectsAt(
                root,
                POPUP_ITEM
            ) + MusicJson.objectsAt(root, PAGE_ITEM)
            )
            .mapNotNull { it.toAccount() }
            // A menu item with no name of any kind is a renderer the walk could not read, not an
            // account: storing it would show "Account" as if that were the user's channel.
            .distinctBy { it.name }
        val account = accounts.firstOrNull { it.selected } ?: accounts.firstOrNull() ?: return null
        return YouTubeAccount(id = account.id, name = account.name)
    }

    private data class Parsed(val id: String, val name: String, val selected: Boolean)

    private fun JsonObject.toAccount(): Parsed? {
        val name = MusicJson.textOf(this["accountName"])
            .ifEmpty { MusicJson.textOf(this["channelHandle"]) }
            .ifEmpty { MusicJson.textOf(this["accountByline"]) }
        if (name.isEmpty()) return null
        val pageId = MusicJson.objectsAt(this, "pageIdToken")
            .firstNotNullOfOrNull { it["pageId"].asText()?.takeIf(String::isNotBlank) }
        val dataSyncId = MusicJson.objectsAt(this, "datasyncIdToken")
            .firstNotNullOfOrNull { it["datasyncIdToken"].asText()?.takeIf(String::isNotBlank) }
        return Parsed(
            id = pageId ?: dataSyncId ?: FALLBACK_ID,
            name = name,
            selected = this["isSelected"].asText() == "true"
        )
    }
}
