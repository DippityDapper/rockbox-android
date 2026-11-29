package app.dippd.rockbox.mixes

import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.HostLibrary
import app.dippd.rockbox.sdk.History
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Track

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random

enum class MixTopic { GENERAL, ARTISTS, GENRES, EXPLORE, REDISCOVER, LIKED }

data class Mix(
    val id: String,
    val title: String,
    val subtitle: String,
    val artwork: Artwork?,
    val songs: List<Track>,
    val topic: MixTopic = MixTopic.GENERAL,
    val basis: String = subtitle,
)

data class Recommendations(
    val mixes: List<Mix>,
        val newAlbums: List<Collection>,
    val topArtists: List<String>,
    val topGenres: List<String>,
        val seeds: List<Track>,
        val personal: Boolean,
)

class Recommender(private val library: HostLibrary, private val history: History) {
    suspend fun recommend(): Recommendations {
        val combined = runCatching { history.listening() }.getOrNull()
        val songs = combined ?: runCatching { library.snapshot() }.getOrDefault(emptyList())
        val local = if (combined != null) emptyMap()
        else runCatching { history.topTracks(0, 5000) }.getOrDefault(emptyList()).associate { it.first.id.toString() to it.second }
        return withContext(Dispatchers.Default) { Taste.build(songs, local, System.currentTimeMillis(), Random.Default) }
    }
}

object Taste {
    private const val DAY = 86_400_000L
    private const val SIZE = 50

    private fun playedAt(s: Track): Long? = s.stats.lastPlayed
    private fun createdAt(s: Track): Long? = s.stats.added
    private fun artistOf(s: Track): String? = s.artists.firstOrNull()?.name?.takeIf { it.isNotBlank() }
    private fun genresOf(s: Track): List<String> = s.genres.filter { it.isNotBlank() }

    fun build(songs: List<Track>, localPlays: Map<String, Int>, now: Long, random: Random): Recommendations {
        fun plays(s: Track) = maxOf(s.stats.plays ?: 0L, (localPlays[s.id.toString()] ?: 0).toLong())

        fun signal(s: Track): Double {
            val count = plays(s)
            val recency = playedAt(s)?.let { at ->
                val days = (now - at) / DAY
                when { days <= 30 -> 1.0; days <= 180 -> 0.8; else -> 0.6 }
            } ?: 0.7
            var w = ln(1.0 + count) / ln(2.0) * recency
            if (s.stats.liked == true) w += 2.5
            when (s.stats.rating ?: 0) {
                5 -> w += 2.0
                4 -> w += 1.2
                3 -> w += 0.3
                1, 2 -> w -= 1.5
            }
            return w
        }

        val signals = songs.associate { it.id to signal(it) }
        val artistScore = HashMap<String, Double>()
        val genreScore = HashMap<String, Double>()
        for (s in songs) {
            val w = signals.getValue(s.id)
            if (w == 0.0) continue
            artistOf(s)?.let { artistScore.merge(it, w, { a, b -> a + b }) }
            val gs = genresOf(s)
            gs.forEach { genreScore.merge(it, w / gs.size, { a, b -> a + b }) }
        }
        val topArtists = artistScore.filterValues { it > 0 }.entries.sortedByDescending { it.value }.map { it.key }
        val topGenres = genreScore.filterValues { it > 0 }.entries.sortedByDescending { it.value }.map { it.key }
        val maxArtist = artistScore.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val maxGenre = genreScore.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        fun artistAff(s: Track) = ((artistOf(s)?.let { artistScore[it] } ?: 0.0) / maxArtist).coerceIn(-1.0, 1.0)
        fun genreAff(s: Track) = (genresOf(s).maxOfOrNull { genreScore[it] ?: 0.0 } ?: 0.0) / maxGenre
        fun liked(s: Track) = (if (s.stats.liked == true) 1.0 else 0.0) + ((s.stats.rating ?: 0) - 3).coerceAtLeast(0) * 0.3
        fun playedRecently(s: Track, days: Int) = playedAt(s)?.let { now - it < days * DAY } == true
        fun disliked(s: Track) = (s.stats.rating ?: 0) in 1..2

        val personal = topArtists.isNotEmpty()
        val pool = songs.filter { !disliked(it) }
        val mixes = mutableListOf<Mix>()
        fun add(id: String, title: String, basis: String, topic: MixTopic, picked: List<Track>, min: Int = 8) {
            if (picked.size >= min) mixes += Mix(id, title, basis, picked.firstNotNullOfOrNull { it.artwork }, spread(picked, random), topic, basis)
        }

        if (!personal) {
            val fresh = pool.sortedByDescending { createdAt(it) ?: 0 }.take(200).shuffled(random).take(SIZE)
            add("for_you", "For you", "Recently added and random picks. Play some music and this learns what you like.",
                MixTopic.GENERAL, fresh)
            return Recommendations(mixes, emptyList(), emptyList(), emptyList(), emptyList(), personal = false)
        }

        val familiar = weightedSample(pool, SIZE * 3 / 4, random) { s ->
            var w = 0.45 * artistAff(s) + 0.25 * genreAff(s) + 0.2 * liked(s) + 0.05
            if (playedRecently(s, 2)) w *= 0.3
            w
        }
        val novel = weightedSample(pool.filter { plays(it) == 0L && it !in familiar }, SIZE / 4, random) { s ->
            0.6 * genreAff(s) + 0.4 * artistAff(s).coerceAtLeast(0.0) + 0.02
        }
        add("for_you", "For you", "Artists and genres you play, your liked songs, and a few you haven't heard yet",
            MixTopic.GENERAL, familiar + novel)

        val top10 = topArtists.take(10).toSet()
        add("top_artists", "Your top artists", "Only the artists you play most: ${topArtists.take(3).joinToString()}" +
            if (topArtists.size > 3) " and more" else "", MixTopic.ARTISTS,
            weightedSample(pool.filter { artistOf(it) in top10 && !playedRecently(it, 1) }, SIZE, random) { s ->
                1.0 + ln(1.0 + plays(s)) + liked(s)
            })

        for (artist in topArtists.take(4)) {
            val theirs = pool.filter { artistOf(it) == artist }
            val genre = theirs.flatMap { genresOf(it) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            val similar = if (genre == null) emptyList() else weightedSample(
                pool.filter { artistOf(it) != artist && genre in genresOf(it) }, 20, random,
            ) { s -> 0.1 + artistAff(s).coerceAtLeast(0.0) }
            val picked = weightedSample(theirs, 25, random) { s -> 1.0 + ln(1.0 + plays(s)) + liked(s) } + similar
            add("artist:$artist", "$artist mix", "$artist" + (genre?.let { ", and others you like in $it" } ?: ""),
                MixTopic.ARTISTS, picked)
        }

        for (genre in topGenres.take(4)) {
            val inGenre = pool.filter { genre in genresOf(it) }
            add("genre:$genre", "$genre mix", "$genre, weighted toward artists you like, with some you haven't heard",
                MixTopic.GENRES, weightedSample(inGenre, SIZE, random) { s ->
                    0.2 + artistAff(s).coerceAtLeast(0.0) + 0.5 * liked(s) + if (plays(s) == 0L) 0.15 else 0.0
                })
        }

        val top15 = topArtists.take(15).toSet()
        add("deep_cuts", "Deep cuts", "Songs by your favourite artists that you've never played", MixTopic.EXPLORE,
            pool.filter { artistOf(it) in top15 && plays(it) == 0L }.shuffled(random).take(SIZE))

        val topGenreSet = topGenres.take(6).toSet()
        val medianArtist = artistScore.values.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
        add("new_to_you", "New to you", "Unplayed songs in your genres, by artists you rarely or never play", MixTopic.EXPLORE,
            weightedSample(pool.filter { s ->
                plays(s) == 0L && genresOf(s).any { it in topGenreSet } && (artistOf(s)?.let { artistScore[it] } ?: 0.0) <= medianArtist
            }, SIZE, random) { s -> 0.1 + genreAff(s) })

        add("fresh", "Fresh for you", "Songs added in the last 45 days that match your taste", MixTopic.EXPLORE,
            weightedSample(pool.filter { (createdAt(it) ?: 0) > now - 45 * DAY }, SIZE, random) { s ->
                0.1 + artistAff(s).coerceAtLeast(0.0) + genreAff(s)
            })

        add("rediscover", "Rediscover", "Songs you played a lot, but not in the last two months", MixTopic.REDISCOVER,
            pool.filter { plays(it) >= 3 && playedAt(it)?.let { at -> now - at > 60 * DAY } == true }
                .sortedByDescending { plays(it) }.take(SIZE * 2).shuffled(random).take(SIZE))

        val loved = pool.filter { it.stats.liked == true || (it.stats.rating ?: 0) >= 4 }
        if (loved.isNotEmpty()) {
            val lovedArtists = loved.mapNotNull { artistOf(it) }.toSet()
            val alike = weightedSample(pool.filter { it !in loved && artistOf(it) in lovedArtists }, SIZE / 4, random) { s -> 0.1 + artistAff(s).coerceAtLeast(0.0) }
            add("liked", "Liked songs mix", "Your liked and highly rated songs, with a few others by the same artists",
                MixTopic.LIKED, loved.shuffled(random).take(SIZE * 3 / 4) + alike, min = 5)
        }

        val topSet = topArtists.take(40).toSet()
        val newAlbums = songs.filter { (createdAt(it) ?: 0) > now - 60 * DAY && it.album?.id != null && (artistOf(it) in topSet) }
            .groupBy { it.album!!.id!! }
            .map { (id, ss) -> ss.first().let { Collection(id = id, title = it.album?.name ?: "", subtitle = it.artistLine, artwork = it.artwork, count = ss.size, year = it.year) } }
            .take(20)

        val seeds = songs.filter { signals.getValue(it.id) > 0 }.sortedByDescending { signals.getValue(it.id) }
            .distinctBy { artistOf(it) }.take(5)
        return Recommendations(mixes, newAlbums, topArtists, topGenres, seeds, personal = true)
    }

    fun <T> weightedSample(items: List<T>, n: Int, random: Random, weight: (T) -> Double): List<T> =
        items.mapNotNull { item ->
            val w = weight(item)
            if (w <= 0.0) null else item to random.nextDouble().pow(1.0 / w)
        }.sortedByDescending { it.second }.take(n).map { it.first }

        fun spread(songs: List<Track>, random: Random): List<Track> {
        val pool = songs.distinctBy { it.id }.shuffled(random).toMutableList()
        val out = mutableListOf<Track>()
        while (pool.isNotEmpty()) {
            val last = out.lastOrNull()?.let { artistOf(it) }
            val i = pool.indexOfFirst { artistOf(it) != last }.takeIf { it >= 0 } ?: 0
            out += pool.removeAt(i)
        }
        return out
    }
}
