package app.dippd.music.library

import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.PlayRecord
import app.dippd.rockbox.sdk.Track
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

data class Ranked(
    val key: String,
    val name: String,
    val detail: String?,
    val artwork: Artwork?,
    val id: ItemId?,
    val plays: Long,
    val listenedMs: Long,
    val track: Track? = null,
)

data class Bar(val label: String, val value: Long)

data class LibraryStats(
    val plays: Long,
    val listenedMs: Long,
    val songs: Int,
    val songsPlayed: Int,
    val artistsPlayed: Int,
    val albumsPlayed: Int,
    val liked: Int,
    val rated: Int,
    val averageRating: Double?,
    val topSongs: List<Ranked>,
    val topArtists: List<Ranked>,
    val topAlbums: List<Ranked>,
    val topGenres: List<Ranked>,
    val decades: List<Bar>,
    val ratings: List<Bar>,
    val recent: List<Ranked>,
    val forgotten: List<Ranked>,
)

data class PlayedSince(val songs: Int, val artists: Int, val albums: Int)

data class Activity(
    val stats: LibraryStats,
    val tracks: List<Track>,
    val perDay: Map<Long, Long>,
    val byHour: Map<Int, Long>,
    val first: Long?,
)

data class DayStats(
    val activeDays: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    val bestDay: Pair<Long, Long>?,
    val byWeekday: List<Bar>,
)

object ListeningStats {
    const val TOP = 100
    const val DAY_MS = 86_400_000L
    private const val RECENT = 20
    private const val FORGOTTEN_AFTER_MS = 180L * 86_400_000
    private const val FORGOTTEN_MIN_PLAYS = 3

    fun library(tracks: List<Track>, now: Long): LibraryStats {
        val played = tracks.filter { plays(it) > 0 }
        val artists = HashMap<String, Acc>()
        val albums = HashMap<String, Acc>()
        val genres = HashMap<String, Acc>()
        val decades = sortedMapOf<Int, Long>()
        for (t in played) {
            val p = plays(t)
            val ms = p * (t.durationMs ?: 0)
            t.artists.distinctBy { artistKey(it.id, it.name) }.forEach { a ->
                if (a.name.isNotBlank()) artists.getOrPut(artistKey(a.id, a.name)) { Acc(a.name, a.id, t) }.add(p, ms, t)
            }
            t.album?.takeIf { it.name.isNotBlank() }?.let { al ->
                val key = al.id?.toString() ?: (al.name.lowercase() + "\u0000" + (t.albumArtist ?: t.artistLine).lowercase())
                albums.getOrPut(key) { Acc(al.name, al.id, t, t.albumArtist?.takeIf { it.isNotBlank() } ?: t.artistLine) }.add(p, ms, t)
            }
            t.genres.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.forEach { g ->
                genres.getOrPut(g.lowercase()) { Acc(g, null, null) }.add(p, ms, t)
            }
            t.year?.takeIf { it in 1900..2100 }?.let { y -> decades.merge(y / 10 * 10, p, Long::plus) }
        }
        val rated = tracks.mapNotNull { it.stats.rating?.takeIf { r -> r in 1..5 } }
        return LibraryStats(
            plays = played.sumOf { plays(it) },
            listenedMs = played.sumOf { plays(it) * (it.durationMs ?: 0) },
            songs = tracks.size,
            songsPlayed = played.size,
            artistsPlayed = artists.size,
            albumsPlayed = albums.size,
            liked = tracks.count { it.stats.liked == true },
            rated = rated.size,
            averageRating = if (rated.isEmpty()) null else rated.average(),
            topSongs = played.sortedWith(byPlays()).take(TOP).map { song(it) },
            topArtists = ranked(artists) { acc -> plural(acc.songs.size, "song") },
            topAlbums = ranked(albums) { acc -> acc.detail },
            topGenres = ranked(genres) { acc -> plural(acc.songs.size, "song") },
            decades = decades.map { (d, p) -> Bar("${d}s", p) },
            ratings = (1..5).map { r -> Bar("$r", rated.count { it == r }.toLong()) },
            recent = played.filter { it.stats.lastPlayed != null }.sortedByDescending { it.stats.lastPlayed }.take(RECENT).map { song(it) },
            forgotten = played.filter { plays(it) >= FORGOTTEN_MIN_PLAYS && (it.stats.lastPlayed ?: now) < now - FORGOTTEN_AFTER_MS }
                .sortedWith(byPlays()).take(RECENT).map { song(it) },
        )
    }

    fun activity(plays: List<PlayRecord>, zone: ZoneId, now: Long): Activity {
        val byTrack = LinkedHashMap<String, Pair<Track, LongArray>>()
        for (p in plays) {
            val entry = byTrack.getOrPut(p.track.id.toString()) { p.track to longArrayOf(0, 0) }
            entry.second[0]++
            entry.second[1] = maxOf(entry.second[1], p.playedAt)
        }
        val tracks = byTrack.values.map { (t, c) -> t.copy(stats = t.stats.copy(plays = c[0], lastPlayed = c[1])) }
        val perDay = HashMap<Long, Long>()
        val byHour = HashMap<Int, Long>()
        for (p in plays) {
            val local = Instant.ofEpochMilli(p.playedAt).atZone(zone)
            perDay.merge(local.toLocalDate().toEpochDay(), 1L, Long::plus)
            byHour.merge(local.hour, 1L, Long::plus)
        }
        return Activity(library(tracks, now), tracks, perDay, byHour, plays.minOfOrNull { it.playedAt })
    }

    fun playedSince(tracks: List<Track>, since: Long): PlayedSince {
        val recent = tracks.filter { (it.stats.lastPlayed ?: 0) >= since }.distinctBy { it.id.toString() }
        return PlayedSince(
            songs = recent.size,
            artists = recent.flatMap { t -> t.artists.map { artistKey(it.id, it.name) } }.toSet().size,
            albums = recent.mapNotNull { t -> t.album?.let { it.id?.toString() ?: it.name.lowercase() } }.toSet().size,
        )
    }

    fun days(perDay: Map<Long, Long>, today: Long): DayStats {
        val active = perDay.filterValues { it > 0 }.keys.sorted()
        var longest = 0
        var run = 0
        var previous: Long? = null
        for (d in active) {
            run = if (previous != null && d == previous + 1) run + 1 else 1
            longest = maxOf(longest, run)
            previous = d
        }
        val set = active.toSet()
        var current = 0
        var day = if (today in set) today else today - 1
        while (day in set) {
            current++
            day--
        }
        val weekdays = LongArray(7)
        perDay.forEach { (d, plays) -> weekdays[LocalDate.ofEpochDay(d).dayOfWeek.value - 1] += plays }
        return DayStats(
            activeDays = active.size,
            currentStreak = current,
            longestStreak = longest,
            bestDay = perDay.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.toPair(),
            byWeekday = DayOfWeek.entries.map { Bar(it.getDisplayName(TextStyle.SHORT, Locale.getDefault()), weekdays[it.value - 1]) },
        )
    }

    fun timeline(perDay: Map<Long, Long>, fromDay: Long, toDay: Long): List<Bar> {
        if (toDay < fromDay) return emptyList()
        if (toDay - fromDay < 45) {
            return (fromDay..toDay).map { d ->
                val date = LocalDate.ofEpochDay(d)
                Bar(date.dayOfMonth.toString(), perDay[d] ?: 0)
            }
        }
        val months = sortedMapOf<Long, Long>()
        var d = fromDay
        while (d <= toDay) {
            val date = LocalDate.ofEpochDay(d)
            months.merge(date.withDayOfMonth(1).toEpochDay(), perDay[d] ?: 0, Long::plus)
            d++
        }
        return months.map { (start, plays) -> Bar(LocalDate.ofEpochDay(start).month.getDisplayName(TextStyle.SHORT, Locale.getDefault()), plays) }
    }

    private fun plays(t: Track): Long = t.stats.plays ?: 0

    private fun byPlays(): Comparator<Track> = compareByDescending<Track> { plays(it) }.thenByDescending { it.stats.lastPlayed ?: 0 }

    private fun artistKey(id: ItemId?, name: String): String = id?.toString() ?: name.trim().lowercase()

    private fun song(t: Track) = Ranked(
        key = t.id.toString(),
        name = t.title,
        detail = t.artistLine.ifBlank { null },
        artwork = t.artwork,
        id = t.id,
        plays = plays(t),
        listenedMs = plays(t) * (t.durationMs ?: 0),
        track = t,
    )

    private fun ranked(map: Map<String, Acc>, detail: (Acc) -> String?): List<Ranked> =
        map.entries.sortedWith(compareByDescending<Map.Entry<String, Acc>> { it.value.plays }.thenBy { it.value.name.lowercase() })
            .take(TOP)
            .map { (key, acc) -> Ranked(key, acc.name, detail(acc), acc.cover?.artwork, acc.id, acc.plays, acc.listenedMs) }

    private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

    private class Acc(val name: String, val id: ItemId?, first: Track?, val detail: String? = null) {
        var plays = 0L
        var listenedMs = 0L
        var cover: Track? = first
        private var coverPlays = -1L
        val songs = HashSet<String>()

        fun add(p: Long, ms: Long, t: Track) {
            plays += p
            listenedMs += ms
            songs += t.id.toString()
            if (p > coverPlays && t.artwork != null) {
                cover = t
                coverPlays = p
            }
        }
    }
}
