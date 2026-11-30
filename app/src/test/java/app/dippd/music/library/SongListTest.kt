package app.dippd.music.library

import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Ref
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.TrackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongListTest {
    private fun song(
        key: String,
        title: String,
        artist: String,
        album: String? = null,
        track: Int? = null,
        year: Int? = null,
        added: Long? = null,
        plays: Long? = null,
        played: Long? = null,
        seconds: Long? = null,
    ) = Track(
        id = ItemId(Kind.TRACK, "test", "c", key),
        title = title,
        artists = listOf(Ref(null, artist)),
        album = album?.let { Ref(null, it) },
        trackNo = track,
        year = year,
        durationMs = seconds?.let { it * 1000 },
        stats = TrackStats(plays = plays, lastPlayed = played, added = added),
    )

    private val songs = listOf(
        song("1", "Zebra", "The Beatles", "Abbey Road", track = 2, year = 1969, added = 300, plays = 5, played = 10, seconds = 200),
        song("2", "apple", "Björk", "Debut", track = 1, year = 1993, added = 100, plays = 0, seconds = 120),
        song("3", "Éclair", "ABBA", "Arrival", track = 1, year = 1976, added = null, plays = 12, played = 30, seconds = 300),
        song("4", "Come Together", "The Beatles", "Abbey Road", track = 1, year = 1969, added = 200, plays = null, seconds = 260),
    )

    private fun keys(list: List<Track>) = list.map { it.id.key }

    @Test
    fun titlesSortIgnoringCaseAndAccents() {
        assertEquals(listOf("2", "4", "3", "1"), keys(SongList.sorted(songs, SongSort.TITLE)))
        assertEquals(listOf("1", "3", "4", "2"), keys(SongList.sorted(songs, SongSort.TITLE, reversed = true)))
    }

    @Test
    fun artistsSortWithoutTheThenByAlbumOrder() {
        assertEquals(listOf("3", "4", "1", "2"), keys(SongList.sorted(songs, SongSort.ARTIST)))
    }

    @Test
    fun albumsKeepTrackOrder() {
        assertEquals(listOf("4", "1", "3", "2"), keys(SongList.sorted(songs, SongSort.ALBUM)))
    }

    @Test
    fun newestAndMostPlayedComeFirstAndUnknownsGoLast() {
        assertEquals(listOf("1", "4", "2", "3"), keys(SongList.sorted(songs, SongSort.ADDED)))
        assertEquals(listOf("2", "4", "1", "3"), keys(SongList.sorted(songs, SongSort.ADDED, reversed = true)))
        assertEquals(listOf("3", "1", "2", "4"), keys(SongList.sorted(songs, SongSort.PLAYS)))
        assertEquals(listOf("3", "1", "2", "4"), keys(SongList.sorted(songs, SongSort.PLAYED)))
        assertEquals(listOf("2", "3", "4", "1"), keys(SongList.sorted(songs, SongSort.YEAR)))
        assertEquals(listOf("2", "1", "4", "3"), keys(SongList.sorted(songs, SongSort.LENGTH)))
    }

    @Test
    fun searchMatchesEveryWordAcrossTitleArtistAndAlbum() {
        assertEquals(listOf("4", "1"), keys(SongList.apply(songs, "beatles", SongSort.TITLE, false)))
        assertEquals(listOf("4"), keys(SongList.apply(songs, "abbey come", SongSort.TITLE, false)))
        assertEquals(listOf("2"), keys(SongList.apply(songs, "bjork", SongSort.TITLE, false)))
        assertEquals(listOf("3"), keys(SongList.apply(songs, "  ECLAIR ", SongSort.TITLE, false)))
        assertEquals(emptyList<String>(), keys(SongList.apply(songs, "nothing here", SongSort.TITLE, false)))
        assertEquals(4, SongList.apply(songs, "", SongSort.TITLE, false).size)
    }

    @Test
    fun playlistOrderStaysAsSavedUnlessAViewIsChosen() {
        assertEquals(listOf("1", "2", "3", "4"), keys(SongList.view(songs, null, false)))
        assertEquals(listOf("4", "3", "2", "1"), keys(SongList.view(songs, null, true)))
        assertEquals(listOf("2", "4", "3", "1"), keys(SongList.view(songs, SongSort.TITLE, false)))
        assertEquals(listOf("1", "2", "3", "4"), keys(songs))
        assertEquals(ListView(), ListView(null, false))
    }

    @Test
    fun indexedSortingMatchesPlainSorting() {
        val index = SongIndex()
        for (sort in SongSort.entries) {
            for (reversed in listOf(false, true)) {
                assertEquals(keys(SongList.sorted(songs, sort, reversed)), keys(SongList.applyKeys(index.keys(songs), "", sort, reversed)))
            }
        }
        assertEquals(listOf("4", "1"), keys(SongList.applyKeys(index.keys(songs), "beatles", SongSort.TITLE, false)))
    }

    @Test
    fun indexReusesKeysForTheSameSongs() {
        val index = SongIndex()
        val first = index.keys(songs)
        val again = index.keys(songs + song("5", "New", "Someone"))
        for (i in songs.indices) assertTrue(first[i] === again[i])
        assertEquals("new", again.last().title)
        val copy = songs.map { it.copy() }
        assertTrue(index.keys(copy).zip(again).none { (a, b) -> a === b })
    }
}
