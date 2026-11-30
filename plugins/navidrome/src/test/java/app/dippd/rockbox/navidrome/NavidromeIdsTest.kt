package app.dippd.rockbox.navidrome

import app.dippd.rockbox.sdk.Kind
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NavidromeIdsTest {
    private val vectors = mapOf(
        "zzzzzzzzzzzzzzzzzzzzzz" to "3LyqmwQBm5IRqlVjNYASwb",
        "Zq8kLmN3pQr7sT1vW5xY9a" to "5lK6JhtMZQCE1rwo1xNAmc",
        "7ZgQnZ0zK1oC8aA8hX3mYb" to "6W1ehQ1IgDVl0hq3Bmp4Cd",
        "0000000000000000000001" to "0000000000000000000001",
        "0123456789abcdef0123456789abcdef" to "0296TIIbB3u904riPYGPJJ",
        "01234567-89ab-cdef-0123-456789abcdef" to "0296TIIbB3u904riPYGPJJ",
    )

    @Test
    fun matchesNavidromesOwnMigration() {
        vectors.forEach { (old, new) -> assertEquals(old, new, NavidromeIds.canonical(old)) }
    }

    @Test
    fun convertingTwiceChangesNothing() {
        vectors.values.forEach { assertEquals(it, NavidromeIds.canonical(it)) }
    }

    @Test
    fun otherTextIsLeftAlone() {
        listOf("", "recent", "Rock", "al-short", "not an id at all", "0123456789abcdef0123456789abcdeg").forEach {
            assertEquals(it, NavidromeIds.canonical(it))
        }
    }

    @Test
    fun coverArtKeysKeepTheirShape() {
        assertEquals("mf-3LyqmwQBm5IRqlVjNYASwb_18c3a", NavidromeIds.canonicalArt("mf-zzzzzzzzzzzzzzzzzzzzzz_18c3a"))
        assertEquals("pl-5lK6JhtMZQCE1rwo1xNAmc", NavidromeIds.canonicalArt("pl-Zq8kLmN3pQr7sT1vW5xY9a"))
        assertEquals("al-0000000000000000000001_0", NavidromeIds.canonicalArt("al-0000000000000000000001_0"))
        assertEquals("3LyqmwQBm5IRqlVjNYASwb", NavidromeIds.canonicalArt("zzzzzzzzzzzzzzzzzzzzzz"))
    }

    @Test
    fun onlyIdKindsAreConverted() {
        assertEquals("3LyqmwQBm5IRqlVjNYASwb", NavidromeIds.canonicalKey(Kind.TRACK, "zzzzzzzzzzzzzzzzzzzzzz"))
        assertEquals("3LyqmwQBm5IRqlVjNYASwb", NavidromeIds.canonicalKey(Kind.PLAYLIST, "zzzzzzzzzzzzzzzzzzzzzz"))
        assertEquals("zzzzzzzzzzzzzzzzzzzzzz", NavidromeIds.canonicalKey(Kind.GENRE, "zzzzzzzzzzzzzzzzzzzzzz"))
        assertEquals("zzzzzzzzzzzzzzzzzzzzzz", NavidromeIds.canonicalKey(Kind.FOLDER, "zzzzzzzzzzzzzzzzzzzzzz"))
        assertEquals("mf-3LyqmwQBm5IRqlVjNYASwb_1", NavidromeIds.canonicalKey(null, "mf-zzzzzzzzzzzzzzzzzzzzzz_1"))
    }

    @Test
    fun requestsAreUpgradedParamByParam() {
        val url = "https://music.example/rest/star?id=zzzzzzzzzzzzzzzzzzzzzz&id=0000000000000000000001&albumId=Zq8kLmN3pQr7sT1vW5xY9a&u=me&size=300".toHttpUrl()
        val up = NavidromeIds.upgrade(url)
        assertEquals(listOf("3LyqmwQBm5IRqlVjNYASwb", "0000000000000000000001"), up.queryParameterValues("id"))
        assertEquals("5lK6JhtMZQCE1rwo1xNAmc", up.queryParameter("albumId"))
        assertEquals("me", up.queryParameter("u"))
        assertEquals("300", up.queryParameter("size"))
        val art = NavidromeIds.upgrade("https://music.example/rest/getCoverArt?id=mf-zzzzzzzzzzzzzzzzzzzzzz_9f&size=300".toHttpUrl())
        assertEquals("mf-3LyqmwQBm5IRqlVjNYASwb_9f", art.queryParameter("id"))
        val plain = "https://music.example/rest/getGenres?f=json".toHttpUrl()
        assertSame(plain, NavidromeIds.upgrade(plain))
    }

    @Test
    fun onlyNavidrome064AndNewerUseTheNewIds() {
        assertFalse(NavidromeIds.usesCanonicalIds("navidrome", "0.63.2 (be10f89c)"))
        assertTrue(NavidromeIds.usesCanonicalIds("navidrome", "0.64.0 (abc)"))
        assertTrue(NavidromeIds.usesCanonicalIds("navidrome", "0.65.0 (b2debbb3)"))
        assertTrue(NavidromeIds.usesCanonicalIds("navidrome", "1.0.0"))
        assertFalse(NavidromeIds.usesCanonicalIds("gonic", "0.70.0"))
        assertFalse(NavidromeIds.usesCanonicalIds("navidrome", null))
    }
}
