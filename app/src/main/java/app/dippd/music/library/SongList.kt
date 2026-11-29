package app.dippd.music.library

import app.dippd.rockbox.sdk.Track
import kotlinx.serialization.Serializable
import java.text.Normalizer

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

object SongList {
    private val marks = Regex("\\p{M}+")
    private val spaces = Regex("\\s+")

    fun normalize(text: String?): String =
        Normalizer.normalize(text.orEmpty(), Normalizer.Form.NFD).replace(marks, "").lowercase().trim()

    fun terms(query: String): List<String> = normalize(query).split(spaces).filter { it.isNotEmpty() }

    fun matches(track: Track, terms: List<String>): Boolean {
        if (terms.isEmpty()) return true
        val haystack = listOf(track.title, track.artistLine, track.album?.name, track.albumArtist).joinToString(" ") { normalize(it) }
        return terms.all { it in haystack }
    }

    fun sorted(tracks: List<Track>, sort: SongSort, reversed: Boolean = false): List<Track> {
        val highFirst = sort.highFirst != reversed
        val byTitle = compareBy<Track> { normalize(it.title) }
        val inAlbum = compareBy<Track>({ normalize(it.album?.name) }, { it.discNo ?: 0 }, { it.trackNo ?: 0 }).then(byTitle)
        val comparator: Comparator<Track> = when (sort) {
            SongSort.TITLE -> text(highFirst) { it.title }.then(compareBy { artistKey(it) })
            SongSort.ARTIST -> text(highFirst) { artistKey(it) }.then(inAlbum)
            SongSort.ALBUM -> text(highFirst) { it.album?.name }.then(compareBy<Track>({ it.discNo ?: 0 }, { it.trackNo ?: 0 })).then(byTitle)
            SongSort.ADDED -> number(highFirst) { it.stats.added }.then(inAlbum)
            SongSort.PLAYS -> number(highFirst) { it.stats.plays?.takeIf { p -> p > 0 } }.then(byTitle)
            SongSort.PLAYED -> number(highFirst) { it.stats.lastPlayed }.then(byTitle)
            SongSort.YEAR -> number(highFirst) { it.year?.toLong() }.then(compareBy<Track> { artistKey(it) }).then(inAlbum)
            SongSort.LENGTH -> number(highFirst) { it.durationMs }.then(byTitle)
        }
        return tracks.sortedWith(comparator)
    }

    fun view(tracks: List<Track>, sort: SongSort?, reversed: Boolean): List<Track> = when {
        sort != null -> sorted(tracks, sort, reversed)
        reversed -> tracks.asReversed().toList()
        else -> tracks
    }

    fun apply(tracks: List<Track>, query: String, sort: SongSort, reversed: Boolean): List<Track> {
        val t = terms(query)
        return sorted(if (t.isEmpty()) tracks else tracks.filter { matches(it, t) }, sort, reversed)
    }

    private fun artistKey(track: Track): String =
        normalize(track.albumArtist?.takeIf { it.isNotBlank() } ?: track.artistLine).removePrefix("the ")

    private fun text(descending: Boolean, key: (Track) -> String?): Comparator<Track> {
        val order: Comparator<String> = if (descending) reverseOrder() else naturalOrder()
        return compareBy<Track, String?>(nullsLast(order)) { t -> key(t)?.let { normalize(it) }?.takeIf { it.isNotEmpty() } }
    }

    private fun number(highFirst: Boolean, key: (Track) -> Long?): Comparator<Track> {
        val order: Comparator<Long> = if (highFirst) reverseOrder() else naturalOrder()
        return compareBy(nullsLast(order), key)
    }
}
