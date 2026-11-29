package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.HealthOut
import app.dippd.rockbox.quarry.ui.looksLikeServer
import app.dippd.rockbox.quarry.ui.sameServer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavidromeAddressTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun healthCarriesTheNavidromeAddress() {
        val health = json.decodeFromString(HealthOut.serializer(), """{"ok":true,"version":"0.2.0","navidrome_configured":true,"navidrome_url":"https://music.example.org"}""")
        assertEquals("https://music.example.org", health.navidromeUrl)
        assertNull(json.decodeFromString(HealthOut.serializer(), """{"ok":true,"navidrome_url":null}""").navidromeUrl)
        assertNull(json.decodeFromString(HealthOut.serializer(), """{"ok":true}""").navidromeUrl)
    }

    @Test
    fun sameServerIgnoresCaseAndTrailingSlash() {
        assertTrue(sameServer("https://music.example.org/", "https://Music.example.org"))
        assertFalse(sameServer("https://music.example.org", "https://other.example.org"))
        assertFalse(sameServer(null, "https://music.example.org"))
        assertFalse(sameServer("", ""))
    }

    @Test
    fun onlyRealLookingAddressesAreLookedUp() {
        assertTrue(looksLikeServer("https://music-api.example.org"))
        assertTrue(looksLikeServer("http://192.168.1.5:8430"))
        assertTrue(looksLikeServer("http://quarry:8430"))
        assertFalse(looksLikeServer("https://"))
        assertFalse(looksLikeServer("https://mus"))
    }
}
