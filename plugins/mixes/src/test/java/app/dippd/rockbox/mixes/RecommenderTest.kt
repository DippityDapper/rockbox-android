package app.dippd.rockbox.mixes

import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Ref
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.TrackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.random.Random

class RecommenderTest {
    private val now = Instant.parse("2026-11-26T12:00:00Z").toEpochMilli()
    private fun daysAgo(d: Long) = now - d * 86_400_000L

    private fun song(id: String, artist: String, genre: String, plays: Long = 0, playedDaysAgo: Long? = null,
                     starred: Boolean = false, rating: Int? = null, addedDaysAgo: Long = 400) = Track(
        id = ItemId(Kind.TRACK, "navidrome", "c", id), title = "$artist $id", artists = listOf(Ref(null, artist)), genres = listOf(genre),
        stats = TrackStats(plays = plays, lastPlayed = playedDaysAgo?.let(::daysAgo), liked = starred, rating = rating, added = daysAgo(addedDaysAgo)),
        album = Ref(ItemId(Kind.ALBUM, "navidrome", "c", "al-$artist"), "$artist album"),
    )

    private val library = buildList {
        repeat(20) { add(song("a$it", "Alpha", "Electro Swing", plays = if (it < 10) 15 else 0, playedDaysAgo = if (it < 10) 5 else null)) }
        repeat(15) { add(song("b$it", "Bravo", "Electro Swing", plays = if (it < 5) 3 else 0, playedDaysAgo = if (it < 5) 90 else null)) }
        repeat(30) { add(song("c$it", "Charlie", "Jazz", addedDaysAgo = if (it < 10) 10 else 400)) }
        repeat(10) { add(song("e$it", "Echo", "Electro Swing")) }
        add(song("d0", "Delta", "Electro Swing", plays = 2, rating = 1))
        add(song("s0", "Charlie", "Jazz", starred = true))
        repeat(12) { add(song("r$it", "Romeo", "Rock", plays = 6, playedDaysAgo = 200)) }
    }

    private val recs = Taste.build(library, emptyMap(), now, Random(42))
    private fun mix(id: String) = recs.mixes.first { it.id == id }

    @Test
    fun `taste comes from plays, likes and ratings`() {
        assertTrue(recs.personal)
        assertEquals("Alpha", recs.topArtists.first())
        assertEquals("Electro Swing", recs.topGenres.first())
        assertFalse("disliked artist isn't a favourite", recs.topArtists.take(3).contains("Delta"))
    }

    @Test
    fun `for you leans on what you like but includes new songs and never disliked ones`() {
        val songs = mix("for_you").songs
        assertTrue(songs.size >= 30)
        val liked = songs.count { it.artists.first().name == "Alpha" || it.artists.first().name == "Bravo" || it.artists.first().name == "Romeo" }
        assertTrue("mostly familiar artists: $liked of ${songs.size}", liked > songs.size / 2)
        assertTrue("some unplayed songs", songs.any { (it.stats.plays ?: 0) == 0L })
        assertTrue(songs.none { it.id.key == "d0" })
        assertEquals(songs.size, songs.map { it.id }.toSet().size)
    }

    @Test
    fun `focused mixes do what they say`() {
        assertTrue(mix("deep_cuts").songs.all { (it.stats.plays ?: 0) == 0L && it.artists.first().name in setOf("Alpha", "Bravo", "Romeo", "Charlie") })
        assertTrue(mix("rediscover").songs.all { it.artists.first().name == "Romeo" || it.artists.first().name == "Bravo" })
        assertTrue(mix("genre:Electro Swing").songs.all { it.genres.first() == "Electro Swing" })
        assertTrue(mix("artist:Alpha").songs.count { it.artists.first().name == "Alpha" } >= 10)
        assertTrue(mix("liked").songs.any { it.id.key == "s0" })
        assertTrue(mix("fresh").songs.all { it.artists.first().name == "Charlie" })
        assertTrue(mix("new_to_you").songs.none { (it.stats.plays ?: 0) > 0 })
    }

    @Test
    fun `no history yet gives a general mix`() {
        val fresh = Taste.build(library.map { it.copy(stats = it.stats.copy(plays = 0, lastPlayed = null, liked = false, rating = null)) }, emptyMap(), now, Random(1))
        assertFalse(fresh.personal)
        assertEquals(listOf("for_you"), fresh.mixes.map { it.id })
        assertEquals("New and random picks", fresh.mixes.first().basis)
    }

    @Test
    fun `plays on this phone count too`() {
        val withLocal = Taste.build(library.map { it.copy(stats = it.stats.copy(plays = 0, lastPlayed = null, liked = false, rating = null)) },
            library.filter { it.artists.first().name == "Charlie" }.associate { it.id.toString() to 5 }, now, Random(1))
        assertEquals("Charlie", withLocal.topArtists.first())
    }

    @Test
    fun `mixes avoid the same artist twice in a row when they can`() {
        val songs = mix("for_you").songs
        val repeats = songs.zipWithNext().count { (a, b) -> a.artists.first().name == b.artists.first().name }
        assertTrue("repeats: $repeats", repeats < songs.size / 3)
    }

    @Test
    fun `liked mix adds songs by the same artists without repeating liked ones`() {
        val big = buildList {
            repeat(30_000) { i ->
                val artist = "Artist ${i % 600}"
                add(song("x$i", artist, "Genre ${i % 40}", plays = if (i % 7 == 0) 2 else 0, playedDaysAgo = if (i % 7 == 0) 20 else null,
                    starred = i % 30 == 0, rating = if (i % 97 == 0) 5 else null))
            }
        }
        val liked = Taste.build(big, emptyMap(), now, Random(7)).mixes.first { it.id == "liked" }.songs
        val lovedIds = big.filter { it.stats.liked == true || (it.stats.rating ?: 0) >= 4 }.map { it.id }.toSet()
        val lovedArtists = big.filter { it.id in lovedIds }.map { it.artists.first().name }.toSet()
        val extras = liked.filter { it.id !in lovedIds }
        assertTrue(extras.isNotEmpty())
        assertTrue(extras.all { it.artists.first().name in lovedArtists })
        assertEquals(liked.size, liked.map { it.id }.toSet().size)
    }

    @Test
    fun `descriptions stay short`() {
        recs.mixes.forEach { assertTrue("${it.id}: ${it.subtitle}", it.subtitle.length <= 60) }
        assertEquals("Unplayed songs by your favorite artists", mix("deep_cuts").subtitle)
    }
}
