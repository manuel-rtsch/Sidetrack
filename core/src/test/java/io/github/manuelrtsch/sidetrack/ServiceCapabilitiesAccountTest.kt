package io.github.manuelrtsch.sidetrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A linkable service can be used without its account. The UI must then not offer the account's
 * library or writes, because the catalog would answer `NotConnected` after the press.
 */
class ServiceCapabilitiesAccountTest {
    private val youtube = ServiceCapabilities.YouTubeMusic

    @Test fun `a linked account keeps the provider's own capabilities`() {
        assertEquals(youtube, youtube.forLinkedAccount(true))
    }

    @Test fun `an anonymous linkable session drops the account-only features`() {
        val guest = youtube.forLinkedAccount(false)

        assertTrue(guest.librarySections.isEmpty())
        assertFalse(guest.supportsSave)
        assertFalse(guest.supportsFollowArtist)
        assertFalse(guest.supportsPlaylistEdit)
        assertFalse(guest.supportsPlaylistCreate)
        assertFalse(guest.supportsPlaylistRename)
        assertFalse(guest.supportsPlaylistDelete)
    }

    @Test fun `an anonymous linkable session keeps search, pages and radio`() {
        val guest = youtube.forLinkedAccount(false)

        assertEquals(youtube.searchScopes, guest.searchScopes)
        assertTrue(guest.supportsRadio)
        assertTrue(guest.supportsArtistSongs)
        assertTrue(guest.supportsQualitySelection)
    }
}
