package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.SearchResultOut
import app.dippd.rockbox.quarry.data.Recommendations
import app.dippd.rockbox.quarry.data.SeedSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RecommendationsTest {
    private val favorites = (0 until 40).map { SeedSong("Artist ${it / 2}", "Song $it") }

    private fun result(id: String) = SearchResultOut(source = "youtube_music", kind = "song", id = id, url = "https://example.org/$id", title = id)

    @Test
    fun firstRoundUsesTheTopSongOfEachTopArtist() {
        val seeds = Recommendations.seeds(favorites, round = 0, previous = emptySet(), random = Random(1))
        assertEquals(listOf("Song 0", "Song 2", "Song 4", "Song 6", "Song 8"), seeds.map { it.title })
    }

    @Test
    fun laterRoundsPickOtherSeedsFromDifferentArtists() {
        val first = Recommendations.seeds(favorites, 0, emptySet(), Random(1))
        val next = Recommendations.seeds(favorites, 1, first.map { it.key }.toSet(), Random(1))
        assertEquals(5, next.size)
        assertEquals(5, next.map { it.artist }.distinct().size)
        assertTrue(next.none { it in first })
    }

    @Test
    fun refreshesKeepChangingAndLeanTowardFavorites() {
        var previous = emptySet<String>()
        val rounds = (1..40).map { round ->
            Recommendations.seeds(favorites, round, previous, Random(round)).also { previous = it.map { s -> s.key }.toSet() }
        }
        assertTrue(rounds.zipWithNext().all { (a, b) -> a.toSet() != b.toSet() })
        val picks = rounds.flatten().map { favorites.indexOf(it) }
        assertTrue(picks.count { it < 20 } > picks.count { it >= 20 })
    }

    @Test
    fun fewArtistsStillGiveFiveSeeds() {
        val small = listOf(SeedSong("A", "1"), SeedSong("A", "2"), SeedSong("B", "3"), SeedSong("B", "4"), SeedSong("A", "5"), SeedSong("B", "6"))
        val seeds = Recommendations.seeds(small, 3, setOf(SeedSong("A", "1").key), Random(7))
        assertEquals(5, seeds.size)
        assertEquals(setOf("A", "B"), seeds.take(2).map { it.artist }.toSet())
    }

    @Test
    fun noFavoritesMeansNoSeeds() {
        assertEquals(emptyList<SeedSong>(), Recommendations.seeds(emptyList(), 2, emptySet(), Random(1)))
    }

    @Test
    fun songsAlreadyShownMoveToTheBack() {
        val all = listOf(result("a"), result("b"), result("c"), result("d"))
        val seen = linkedSetOf<String>()
        Recommendations.remember(seen, all.take(2))
        assertEquals(listOf("c", "d", "a", "b"), Recommendations.freshFirst(all, seen).map { it.id })
    }

    @Test
    fun theSeenListStaysBounded() {
        val seen = linkedSetOf<String>()
        Recommendations.remember(seen, (0 until 500).map { result("s$it") })
        assertEquals(400, seen.size)
        assertNotEquals("youtube_music:s0", seen.first())
        assertEquals("youtube_music:s499", seen.last())
    }
}
