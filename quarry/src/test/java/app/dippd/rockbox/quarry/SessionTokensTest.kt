package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.TokenPair
import app.dippd.rockbox.quarry.api.UserOut
import app.dippd.rockbox.quarry.data.SessionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionTokensTest {
    private fun pair(access: String) = TokenPair(access, 2_000_000_000, "r-$access", user = UserOut("u1", "alice", false))

    @Test
    fun tokensAreReadOncePerConnection() {
        val stored = mutableMapOf("c1" to SessionTokens.encode(pair("a1")), "c2" to SessionTokens.encode(pair("a2")))
        val reads = mutableListOf<String>()
        val session = SessionTokens { id -> reads += id; stored[id] }
        assertEquals("a1", session.get("c1")?.accessToken)
        assertEquals("a1", session.get("c1")?.accessToken)
        assertEquals(listOf("c1"), reads)
        assertEquals("a2", session.get("c2")?.accessToken)
        assertEquals(listOf("c1", "c2"), reads)
        assertNull(session.get(null))
    }

    @Test
    fun newTokensAreUsedWithoutReadingAgain() {
        val reads = mutableListOf<String>()
        val session = SessionTokens { id -> reads += id; SessionTokens.encode(pair("old")) }
        session.get("c1")
        session.set("c1", pair("new"))
        assertEquals("new", session.get("c1")?.accessToken)
        assertEquals(1, reads.size)
    }

    @Test
    fun aRejectedSessionStaysSignedOut() {
        val session = SessionTokens { SessionTokens.encode(pair("a1")) }
        assertEquals("a1", session.get("c1")?.accessToken)
        session.set("c1", null)
        assertNull(session.get("c1"))
        assertEquals("c1", session.entry.value?.connectionId)
    }

    @Test
    fun forgettingAnotherConnectionKeepsThisOne() {
        val session = SessionTokens { SessionTokens.encode(pair("a1")) }
        session.get("c1")
        session.forget("c2")
        assertEquals("a1", session.get("c1")?.accessToken)
        session.forget("c1")
        assertNull(session.get("c1"))
    }

    @Test
    fun brokenStoredTokensMeanSignedOut() {
        val session = SessionTokens { "not json" }
        assertNull(session.get("c1"))
        assertNull(SessionTokens.decode(null))
    }

    @Test
    fun accessIsRefreshedShortlyBeforeItExpires() {
        assertFalse(SessionTokens.needsRefresh(accessExpiresAt = 1_000, nowSeconds = 900))
        assertTrue(SessionTokens.needsRefresh(accessExpiresAt = 1_000, nowSeconds = 950))
        assertTrue(SessionTokens.needsRefresh(accessExpiresAt = 1_000, nowSeconds = 5_000))
    }
}
