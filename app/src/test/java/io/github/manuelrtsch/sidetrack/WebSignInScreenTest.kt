package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.account.hasAuthCookie
import io.github.manuelrtsch.sidetrack.account.isCookiePage
import io.github.manuelrtsch.sidetrack.account.jsString
import io.github.manuelrtsch.sidetrack.core.account
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The three decisions the web sign-in screen makes without a web view: when a page counts as the
 * cookie page, what a script result means, and what a cookie header has to contain to be an
 * identity. The page itself is the service's, so none of this is worth a screenshot.
 */
@RunWith(RobolectricTestRunner::class)
class WebSignInScreenTest {

    private val cookieUrl = "https://music.youtube.com"

    @Test fun `the cookie page is its host and everything below it`() {
        assertTrue(isCookiePage("https://music.youtube.com/", cookieUrl))
        assertTrue(isCookiePage("https://music.youtube.com/watch?v=abc", cookieUrl))
        assertTrue(isCookiePage("https://www.music.youtube.com/", cookieUrl))
    }

    @Test fun `a page on another host is not the cookie page`() {
        // The sign-in step itself is Google's, and its cookies are not the session.
        assertFalse(isCookiePage("https://accounts.google.com/ServiceLogin", cookieUrl))
        assertFalse(isCookiePage("https://music.youtube.com.evil.test/", cookieUrl))
        assertFalse(isCookiePage("not a url", cookieUrl))
        assertFalse(isCookiePage("", cookieUrl))
    }

    @Test fun `a script result is read only when it is a string`() {
        assertEquals("visitor", jsString("\"visitor\""))
        assertEquals("1", jsString("\"1\""))
        assertNull(jsString(null))
        assertNull(jsString("null"))
        assertNull(jsString("\"\""))
        assertNull(jsString("not json"))
    }

    @Test fun `any of the three identity cookies counts, and nothing else does`() {
        assertTrue(hasAuthCookie("SID=abc; SAPISID=secret"))
        assertTrue(hasAuthCookie("__Secure-3PAPISID=secret"))
        assertTrue(hasAuthCookie("__Secure-1PAPISID=secret"))
        assertFalse(hasAuthCookie("SID=abc; HSID=def"))
        assertFalse(hasAuthCookie(""))
    }
}
