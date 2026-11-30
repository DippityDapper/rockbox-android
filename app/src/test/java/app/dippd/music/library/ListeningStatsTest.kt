package app.dippd.music.library

import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.PlayRecord
import app.dippd.rockbox.sdk.Ref
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.TrackStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class ListeningStatsTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun id(kind: Kind, key: String) = ItemId(kind, "navidrome", "c1", key)

    private fun track(
        key: String,
        artist: String,
        album: String,
        plays: Long,
        last: Long? = null,
        minutes: Long = 3,
        year: Int? = null,
        genres: List<String> = emptyList(),
        liked: Boolean = false,
        rating: Int? = null,
    ) = Track(
        id(Kind.TRACK, key),
        key,
        artists = listOf(Ref(id(Kind.ARTIST, artist), artist)),
        album = Ref(id(Kind.ALBUM, album), album),
        durationMs = minutes * 60_000,
        year = year,
        genres = genres,
        stats = TrackStats(plays = plays, lastPlayed = last, liked = liked, rating = rating),
    )

    private val library = listOf(
        track("a1", "Alpha", "First", plays = 10, last = now - day, year = 1994, genres = listOf("Rock"), liked = true, rating = 5),
        track("a2", "Alpha", "First", plays = 5, last = now - 2 * day, year = 1994, genres = listOf("Rock")),
        track("b1", "Beta", "Second", plays = 8, last = now - 400 * day, year = 2012, genres = listOf("Pop", "Rock"), rating = 3),
        track("c1", "Gamma", "Third", plays = 0),
    )

    @Test
    fun `totals count every played song once`() {
        val s = ListeningStats.library(library, now)
        assertEquals(23L, s.plays)
        assertEquals(23L * 3 * 60_000, s.listenedMs)
        assertEquals(4, s.songs)
        assertEquals(3, s.songsPlayed)
        assertEquals(2, s.artistsPlayed)
        assertEquals(2, s.albumsPlayed)
        assertEquals(1, s.liked)
        assertEquals(2, s.rated)
        assertEquals(4.0, s.averageRating!!, 0.001)
    }

    @Test
    fun `top lists rank by plays`() {
        val s = ListeningStats.library(library, now)
        assertEquals(listOf("a1", "b1", "a2"), s.topSongs.map { it.name })
        assertEquals(listOf("Alpha" to 15L, "Beta" to 8L), s.topArtists.map { it.name to it.plays })
        assertEquals("2 songs", s.topArtists.first().detail)
        assertEquals(listOf("First", "Second"), s.topAlbums.map { it.name })
        assertEquals(listOf("Rock" to 23L, "Pop" to 8L), s.topGenres.map { it.name to it.plays })
    }

    @Test
    fun `decades ratings recent and forgotten`() {
        val s = ListeningStats.library(library, now)
        assertEquals(listOf(Bar("1990s", 15), Bar("2010s", 8)), s.decades)
        assertEquals(listOf(0L, 0L, 1L, 0L, 1L), s.ratings.map { it.value })
        assertEquals(listOf("a1", "a2", "b1"), s.recent.map { it.name })
        assertEquals(listOf("b1"), s.forgotten.map { it.name })
    }

    @Test
    fun `nothing played gives empty lists`() {
        val s = ListeningStats.library(listOf(track("x", "X", "Y", plays = 0)), now)
        assertEquals(0L, s.plays)
        assertEquals(emptyList<Ranked>(), s.topSongs)
        assertNull(s.averageRating)
    }

    @Test
    fun `played since counts songs artists and albums from every source`() {
        val since = ListeningStats.playedSince(library, now - 3 * day)
        assertEquals(PlayedSince(songs = 2, artists = 1, albums = 1), since)
    }

    @Test
    fun `streaks and weekdays come from days with plays`() {
        val today = LocalDate.of(2026, 11, 30).toEpochDay()
        val perDay = mapOf(today - 10 to 2L, today - 9 to 1L, today - 8 to 4L, today - 2 to 1L, today - 1 to 3L, today to 1L)
        val d = ListeningStats.days(perDay, today)
        assertEquals(6, d.activeDays)
        assertEquals(3, d.currentStreak)
        assertEquals(3, d.longestStreak)
        assertEquals(today - 8 to 4L, d.bestDay)
        assertEquals(7, d.byWeekday.size)
        assertEquals(12L, d.byWeekday.sumOf { it.value })
    }

    @Test
    fun `a streak still counts until today ends`() {
        val today = 20_000L
        assertEquals(2, ListeningStats.days(mapOf(today - 1 to 1L, today - 2 to 1L), today).currentStreak)
        assertEquals(0, ListeningStats.days(mapOf(today - 2 to 1L), today).currentStreak)
    }

    @Test
    fun `short timelines are daily and long ones monthly`() {
        val start = LocalDate.of(2026, 11, 1).toEpochDay()
        val daily = ListeningStats.timeline(mapOf(start to 3L), start, start + 6)
        assertEquals(7, daily.size)
        assertEquals(Bar("1", 3), daily.first())
        val yearStart = LocalDate.of(2026, 1, 1).toEpochDay()
        val monthly = ListeningStats.timeline(mapOf(yearStart + 40 to 5L), yearStart, LocalDate.of(2026, 11, 30).toEpochDay())
        assertEquals(11, monthly.size)
        assertEquals(5L, monthly[1].value)
    }

    @Test
    fun `plays with dates become period stats`() {
        val a1 = library[0]
        val b1 = library[2]
        val hour = 3_600_000L
        val start = LocalDate.of(2026, 11, 2).toEpochDay() * day
        val plays = listOf(PlayRecord(a1, start + 9 * hour, true), PlayRecord(a1, start + 10 * hour, true), PlayRecord(b1, start + day + 21 * hour, true))
        val a = ListeningStats.activity(plays, ZoneOffset.UTC, start + 2 * day)
        assertEquals(3L, a.stats.plays)
        assertEquals(listOf("a1" to 2L, "b1" to 1L), a.stats.topSongs.map { it.name to it.plays })
        assertEquals(listOf("Alpha" to 2L, "Beta" to 1L), a.stats.topArtists.map { it.name to it.plays })
        assertEquals(listOf("b1", "a1"), a.stats.recent.map { it.name })
        assertEquals(mapOf(start / day to 2L, start / day + 1 to 1L), a.perDay)
        assertEquals(mapOf(9 to 1L, 10 to 1L, 21 to 1L), a.byHour)
        assertEquals(start + 9 * hour, a.first)
        assertEquals(1, ListeningStats.activity(plays, ZoneOffset.ofHours(-11), start).byHour.keys.count { it == 22 })
    }

    @Test
    fun `songs played in a period combine dated plays and last played dates`() {
        val a1 = library[0]
        val a = ListeningStats.activity(listOf(PlayRecord(a1, now - day, true)), ZoneOffset.UTC, now)
        val since = ListeningStats.playedSince(a.tracks + library, now - 3 * day)
        assertEquals(PlayedSince(songs = 2, artists = 1, albums = 1), since)
    }

    @Test
    fun `days follow the clock change`() {
        val zone = ZoneId.of("America/New_York")
        val track = library[0]
        val justAfterMidnight = LocalDate.of(2026, 11, 1).atStartOfDay(zone).plusMinutes(30).toInstant().toEpochMilli()
        val a = ListeningStats.activity(listOf(PlayRecord(track, justAfterMidnight, true)), zone, justAfterMidnight)
        assertEquals(setOf(LocalDate.of(2026, 11, 1).toEpochDay()), a.perDay.keys)
        assertEquals(setOf(0), a.byHour.keys)
    }
}
