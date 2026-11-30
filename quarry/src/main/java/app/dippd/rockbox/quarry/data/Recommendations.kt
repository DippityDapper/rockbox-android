package app.dippd.rockbox.quarry.data

import app.dippd.rockbox.quarry.api.SearchResultOut
import kotlin.math.pow
import kotlin.random.Random

data class SeedSong(val artist: String, val title: String) {
    val key: String get() = artist.lowercase() + "\u0000" + title.lowercase()
}

object Recommendations {
    const val SEEDS = 5
    const val POOL = 60
    const val ON_SCREEN = 8
    private const val SEEN_LIMIT = 400

    fun seeds(favorites: List<SeedSong>, round: Int, previous: Set<String>, random: Random, count: Int = SEEDS): List<SeedSong> {
        val songs = favorites.distinctBy { it.key }.take(POOL)
        if (round == 0) return distinctArtists(songs, count)
        val unused = songs.filter { it.key !in previous }
        val pool = if (unused.map { it.artist.lowercase() }.distinct().size >= count) unused else songs
        val shuffled = pool.mapIndexed { i, song -> song to random.nextDouble().pow(1.0 + i / 10.0) }
            .sortedByDescending { it.second }
            .map { it.first }
        return distinctArtists(shuffled, count)
    }

    fun freshFirst(results: List<SearchResultOut>, seen: Set<String>): List<SearchResultOut> {
        val (old, new) = results.partition { key(it) in seen }
        return new + old
    }

    fun key(result: SearchResultOut): String = result.source + ":" + result.id

    fun remember(seen: LinkedHashSet<String>, shown: List<SearchResultOut>) {
        shown.forEach { r ->
            val k = key(r)
            seen.remove(k)
            seen.add(k)
        }
        while (seen.size > SEEN_LIMIT) seen.remove(seen.first())
    }

    private fun distinctArtists(songs: List<SeedSong>, count: Int): List<SeedSong> {
        val picked = songs.distinctBy { it.artist.lowercase() }.take(count)
        if (picked.size >= count) return picked
        return picked + songs.filter { it !in picked }.take(count - picked.size)
    }
}
