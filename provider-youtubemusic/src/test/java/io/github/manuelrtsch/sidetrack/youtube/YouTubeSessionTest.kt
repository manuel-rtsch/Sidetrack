package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.data.AuthInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a captured page becomes, and what the account endpoint's answer means. */
class YouTubeSessionTest {

    @Test fun `a captured page becomes the session its values name`() {
        val session = sessionOf(
            AuthInput.Web(
                cookie = "SAPISID=secret",
                values = mapOf(
                    YouTubePageValues.AUTH_USER to "2",
                    YouTubePageValues.DATA_SYNC_ID to "sync",
                    YouTubePageValues.VISITOR_DATA to "visitor"
                )
            )
        )

        assertEquals("SAPISID=secret", session?.cookie)
        assertEquals("2", session?.authUser)
        assertEquals("sync", session?.dataSyncId)
        assertEquals("visitor", session?.visitorData)
        assertTrue(session?.hasAccount == true)
    }

    @Test fun `a page that published nothing keeps the defaults`() {
        val session = sessionOf(AuthInput.Web(cookie = "SAPISID=secret"))

        assertEquals("0", session?.authUser)
        assertNull(session?.dataSyncId)
        assertNull(session?.visitorData)
    }

    @Test fun `an account index is digits, and a missing one is the first account`() {
        assertEquals("3", accountIndex(" 3 "))
        assertEquals("0", accountIndex(null))
        assertEquals("0", accountIndex(""))
        assertEquals("12", accountIndex("account 12"))
    }

    @Test fun `a page with no cookie is not a session`() {
        assertNull(sessionOf(AuthInput.Web(cookie = "  ")))
    }

    @Test fun `an anonymous session carries nothing and a cookie session says so`() {
        assertFalse(YouTubeSession().hasAccount)
        assertTrue(YouTubeSession(cookie = "SAPISID=secret").hasAccount)
    }

    @Test fun `printing a session never prints the credential`() {
        val printed = YouTubeSession(cookie = "SAPISID=secret").toString()

        assertFalse(printed.contains("secret"))
        assertTrue(printed.contains("account=true"))
    }

    @Test fun `the selected account wins, and an unselected list falls back to the first`() {
        val selected = YouTubeAccounts.parse(accountsBody(selected = 1, name = "Channel two"))
        assertEquals("page-1", selected?.id)
        assertEquals("Channel two", selected?.name)

        // Nothing is selected, so the answer's own order decides: the first channel is the page's.
        val unselected = YouTubeAccounts.parse(accountsBody(selected = null, name = "Channel two"))
        assertEquals("Channel one", unselected?.name)
    }

    @Test fun `the channel switcher page names the account as the popup menu does`() {
        // The shape a plain-WEB answer really carries: preloaded `accountItemRenderer`s under the
        // switcher page, not the popup's `accountItem`s. Both are read by name.
        // Verbatim shape of a real signed-in answer: the name is a `simpleText`, not runs, and the
        // only token the personal channel offers is its data-sync id.
        val body = """
            {"responseContext":{},"selectText":{"simpleText":"OK"},"actions":[
              {"updateChannelSwitcherPageAction":{"page":{"channelSwitcherPageRenderer":{
                "header":{"channelSwitcherHeaderRenderer":{"title":{"runs":[{"text":"All channels"}]}}},
                "contents":[
                  {"buttonRenderer":{"text":{"runs":[{"text":"Create a channel"}]}}},
                  {"accountItemRenderer":{
                    "accountName":{"simpleText":"Switched channel"},
                    "isSelected":true,
                    "isDisabled":false,
                    "hasChannel":true,
                    "serviceEndpoint":{"selectActiveIdentityEndpoint":{"supportedTokens":[
                      {"accountStateToken":{"hasChannel":true}},
                      {"datasyncIdToken":{"datasyncIdToken":"sync-switched||"}}]}},
                    "accountByline":{"simpleText":"No subscribers"},
                    "channelHandle":{"simpleText":"@switched"}
                  }}
                ]}}}}]}
        """.trimIndent()

        val account = YouTubeAccounts.parse(body)

        assertEquals("sync-switched||", account?.id)
        assertEquals("Switched channel", account?.name)
    }

    @Test fun `an answer with no account and an unreadable answer are both no account`() {
        assertNull(YouTubeAccounts.parse("{}"))
        assertNull(YouTubeAccounts.parse("not json at all"))
        assertNull(YouTubeAccounts.parse(accountsBody(selected = null, name = "", first = "")))
    }

    @Test fun `only a brand account's page half names the profile a request acts as`() {
        // The personal token ends after the delimiter. Sending the compound value is not "no
        // profile", it is an unresolvable page id, and the browse it travels on fails outright.
        assertNull(pageIdOf("110277623446976816946||"))
        assertEquals("456", pageIdOf("123||456"))
        assertEquals("already-a-page", pageIdOf("already-a-page"))
        assertNull(pageIdOf(null))
        assertNull(pageIdOf("   "))

        val personal = sessionOf(
            io.github.manuelrtsch.sidetrack.data.AuthInput.Web(
                cookie = "SAPISID=secret",
                values = mapOf(YouTubePageValues.DATA_SYNC_ID to "110277623446976816946||")
            )
        )
        assertNull(personal?.dataSyncId)
    }

    @Test fun `an account with no page id falls back to its data-sync token, then to the service`() {
        assertEquals(
            "sync-2",
            YouTubeAccounts.parse(
                accountsBody(selected = null, name = "Channel", pageId = null)
            )?.id
        )
        assertEquals(
            "youtube",
            YouTubeAccounts.parse(
                accountsBody(selected = null, name = "Channel", pageId = null, syncId = null)
            )?.id
        )
    }

    private fun accountsBody(
        selected: Int?,
        name: String,
        first: String = "Channel one",
        pageId: String? = "page-1",
        syncId: String? = "sync-2"
    ): String {
        fun item(channel: String, index: Int): String {
            val tokens = buildList {
                if (pageId != null) add("""{"pageIdToken":{"pageId":"$pageId"}}""")
                if (syncId != null) add("""{"datasyncIdToken":{"datasyncIdToken":"$syncId"}}""")
            }.joinToString(",")
            return """
                {"accountName":{"runs":[{"text":"$channel"}]},
                 "isSelected":${selected == index},
                 "serviceEndpoint":{"selectActiveIdentityEndpoint":{"supportedTokens":[$tokens]}}}
            """.trimIndent()
        }

        return """
            {"actions":[{"getMultiPageMenuAction":{"menu":{"multiPageMenuRenderer":{"sections":[
              {"unrelatedRenderer":{}},
              {"accountSectionListRenderer":{"contents":[
                {"accountItemSectionRenderer":{"contents":[
                  {"accountItem":${item(first, 0)}},
                  {"accountItem":${item(name, 1)}}
                ]}}
              ]}}
            ]}}}}]}
        """.trimIndent()
    }
}
