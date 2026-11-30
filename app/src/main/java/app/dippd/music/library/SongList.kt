package app.dippd.music.library

import app.dippd.rockbox.sdk.Track
import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.IdentityHashMap

@Serializable
data class ListView(val sort: SongSort? = null, val reversed: Boolean = false)

@Serializable
enum class SongSort(val label: String, val highFirst: Boolean) {
    TITLE("Title", false),
    ARTIST("Artist", false),
    ALBUM("Album", false),
    ADDED("Recently added", true),
    PLAYS("Most played", true),
    PLAYED("Recently played", true),
    YEAR("Year", true),
    LENGTH("Length", false),
}

class SongKeys(val track: Track) {
    val title: String = SongList.normalize(track.title)
    val artist: String = SongList.normalize(track.albumArtist?.takeIf { it.isNotBlank() } ?: track.artistLine).removePrefix("the ").trimStart()
    val album: String = SongList.normalize(track.album?.name)
    val haystack: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        listOf(track.title, track.artistLine, track.album?.name, track.albumArtist).joinToString(" ") { SongList.normalize(it) }
    }
}

class SongIndex {
    @Volatile
    private var known: Map<Track, SongKeys> = IdentityHashMap()

    fun keys(tracks: List<Track>): List<SongKeys> {
        val previous = known
        val next = IdentityHashMap<Track, SongKeys>(tracks.size)
        val out = tracks.map { t -> (previous[t] ?: next[t] ?: SongKeys(t)).also { next[t] = it } }
        known = next
        return out
    }
}

object SongList {
    private val marks = Regex("\\p{M}+")
    private val spaces = Regex("\\s+")

    fun normalize(text: String?): String =
        Normalizer.normalize(text.orEmpty(), Normalizer.Form.NFD).replace(marks, "").lowercase().trim()

    fun terms(query: String): List<String> = normalize(query).split(spaces).filter { it.isNotEmpty() }

    fun matches(track: Track, terms: List<String>): Boolean = matches(SongKeys(track), terms)

    fun matches(keys: SongKeys, terms: List<String>): Boolean {
        if (terms.isEmpty()) return true
        val haystack = keys.haystack
        return terms.all { it in haystack }
    }

    fun sorted(tracks: List<Track>, sort: SongSort, reversed: Boolean = false): List<Track> =
        sortedKeys(tracks.map { SongKeys(it) }, sort, reversed).map { it.track }

    fun view(tracks: List<Track>, sort: SongSort?, reversed: Boolean): List<Track> = when {
        sort != null -> sorted(tracks, sort, reversed)
        reversed -> tracks.asReversed().toList()
        else -> tracks
    }

    fun apply(tracks: List<Track>, query: String, sort: SongSort, reversed: Boolean): List<Track> =
        applyKeys(tracks.map { SongKeys(it) }, query, sort, reversed)

    fun applyKeys(keys: List<SongKeys>, query: String, sort: SongSort, reversed: Boolean): List<Track> {
        val t = terms(query)
        return sortedKeys(if (t.isEmpty()) keys else keys.filter { matches(it, t) }, sort, reversed).map { it.track }
    }

    private fun sortedKeys(keys: List<SongKeys>, sort: SongSort, reversed: Boolean): List<SongKeys> {
        val highFirst = sort.highFirst != reversed
        val byTitle = compareBy<SongKeys> { it.title }
        val inAlbum = compareBy<SongKeys>({ it.album }, { it.track.discNo ?: 0 }, { it.track.trackNo ?: 0 }).then(byTitle)
        val comparator: Comparator<SongKeys> = when (sort) {
            SongSort.TITLE -> text(highFirst) { it.title }.then(compareBy { it.artist })
            SongSort.ARTIST -> text(highFirst) { it.artist }.then(inAlbum)
            SongSort.ALBUM -> text(highFirst) { it.album }.then(compareBy<SongKeys>({ it.track.discNo ?: 0 }, { it.track.trackNo ?: 0 })).then(byTitle)
            SongSort.ADDED -> number(highFirst) { it.track.stats.added }.then(inAlbum)
            SongSort.PLAYS -> number(highFirst) { it.track.stats.plays?.takeIf { p -> p > 0 } }.then(byTitle)
            SongSort.PLAYED -> number(highFirst) { it.track.stats.lastPlayed }.then(byTitle)
            SongSort.YEAR -> number(highFirst) { it.track.year?.toLong() }.then(compareBy<SongKeys> { it.artist }).then(inAlbum)
            SongSort.LENGTH -> number(highFirst) { it.track.durationMs }.then(byTitle)
        }
        return keys.sortedWith(comparator)
    }

    private fun text(descending: Boolean, key: (SongKeys) -> String): Comparator<SongKeys> {
        val order: Comparator<String> = if (descending) reverseOrder() else naturalOrder()
        return compareBy<SongKeys, String?>(nullsLast(order)) { k -> key(k).takeIf { it.isNotEmpty() } }
    }

    private fun number(highFirst: Boolean, key: (SongKeys) -> Long?): Comparator<SongKeys> {
        val order: Comparator<Long> = if (highFirst) reverseOrder() else naturalOrder()
        return compareBy(nullsLast(order), key)
    }
}
