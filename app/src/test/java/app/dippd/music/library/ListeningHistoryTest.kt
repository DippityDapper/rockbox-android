package app.dippd.music.library

import app.dippd.music.library.ListeningHistory.PhonePlays
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.PlayRecord
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.TrackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningHistoryTest {
    private fun server(key: String, plays: Long, last: Long? = null, liked: Boolean? = null) =
        Track(ItemId(Kind.TRACK, "navidrome", "c1", key), key, stats = TrackStats(plays = plays, lastPlayed = last, liked = liked))

    private fun phoneSong(key: String) = Track(ItemId(Kind.TRACK, "local", "device", key), key)

    private fun merged(
        servers: List<Track> = emptyList(),
        library: List<Track> = emptyList(),
        plays: List<PhonePlays> = emptyList(),
        likes: Set<String> = emptySet(),
        scrobbling: Boolean = true,
    ) = ListeningHistory.merge(listOf(servers), library, plays, likes, scrobbling).associateBy { it.id.key }

    @Test
    fun `a play sent to the server is counted once`() {
        val s = server("a", plays = 10, last = 100)
        val m = merged(listOf(s), plays = listOf(PhonePlays(s, 3, 200)))
        assertEquals(10L, m.getValue("a").stats.plays)
        assertEquals(200L, m.getValue("a").stats.lastPlayed)
    }

    @Test
    fun `with scrobbling off phone plays are added`() {
        val s = server("a", plays = 10)
        assertEquals(13L, merged(listOf(s), plays = listOf(PhonePlays(s, 3, 200)), scrobbling = false).getValue("a").stats.plays)
    }

    @Test
    fun `more phone plays than the server knows of wins`() {
        val s = server("a", plays = 2)
        assertEquals(5L, merged(listOf(s), plays = listOf(PhonePlays(s, 5, 200))).getValue("a").stats.plays)
    }

    @Test
    fun `phone music is included and its plays add up`() {
        val p = phoneSong("42")
        val m = merged(library = listOf(p, phoneSong("43")), plays = listOf(PhonePlays(p, 4, 300)), likes = setOf(p.id.toString()))
        assertEquals(4L, m.getValue("42").stats.plays)
        assertEquals(true, m.getValue("42").stats.liked)
        assertEquals(0L, m.getValue("43").stats.plays)
    }

    @Test
    fun `with a server switched off its songs count only phone plays`() {
        val stale = server("a", plays = 99, last = 1).copy(stats = TrackStats(plays = 99, rating = 5))
        val m = merged(plays = listOf(PhonePlays(stale, 2, 50)))
        assertEquals(2L, m.getValue("a").stats.plays)
        assertNull(m.getValue("a").stats.rating)
    }

    @Test
    fun `a like on the phone marks the server song liked`() {
        val s = server("a", plays = 1, liked = false)
        assertTrue(merged(listOf(s), likes = setOf(s.id.toString())).getValue("a").stats.liked == true)
    }

    @Test
    fun `phone plays already in a server's history are not counted twice`() {
        val onServer = PlayRecord(server("a", plays = 1), 100, true)
        val local = PlayRecord(phoneSong("b"), 200, true)
        val otherServer = PlayRecord(Track(ItemId(Kind.TRACK, "navidrome", "c2", "x"), "x"), 300, true)
        val phone = listOf(onServer, local, otherServer)
        assertEquals(listOf(local, otherServer), ListeningHistory.onlyNew(phone, setOf("c1"), scrobbling = true))
        assertEquals(phone, ListeningHistory.onlyNew(phone, setOf("c1"), scrobbling = false))
        assertEquals(phone, ListeningHistory.onlyNew(phone, emptySet(), scrobbling = true))
    }
}
