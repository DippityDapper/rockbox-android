package app.dippd.music.ui.stats

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dippd.music.AppContainer
import app.dippd.music.data.db.CountRow
import app.dippd.music.data.db.trackFromJson
import app.dippd.music.library.Bar
import app.dippd.music.library.DayStats
import app.dippd.music.library.LibraryStats
import app.dippd.music.library.ListeningStats
import app.dippd.music.library.PlayedSince
import app.dippd.music.library.Ranked
import app.dippd.music.ui.common.LocalBrowseNav
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.play
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.ArtworkImage
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.Loaded
import app.dippd.rockbox.sdk.ui.SectionTitle
import app.dippd.rockbox.sdk.ui.rememberLoader
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.TimeZone
import kotlin.math.roundToInt

enum class Period(val label: String) { ALL("All time"), YEAR("This year"), MONTH("30 days"), WEEK("7 days") }

data class PhoneStats(
    val plays: Long,
    val listenedMs: Long,
    val songs: List<Ranked>,
    val artists: List<Ranked>,
    val albums: List<Ranked>,
    val genres: List<Ranked>,
    val byHour: Map<Int, Long>,
    val days: DayStats,
    val activeDays: Int,
    val timeline: List<Bar>,
    val firstPlay: Long?,
)

data class StatsView(
    val period: Period,
    val sources: List<String>,
    val library: LibraryStats?,
    val everywhere: PlayedSince?,
    val phone: PhoneStats,
)

private const val DAY_MS = 86_400_000L
private const val SHOWN = 10

private fun Period.start(now: Long): Long = when (this) {
    Period.WEEK -> now - 7 * DAY_MS
    Period.MONTH -> now - 30 * DAY_MS
    Period.YEAR -> LocalDate.now().withDayOfYear(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    Period.ALL -> 0
}

private suspend fun AppContainer.statsView(period: Period): StatsView {
    val now = System.currentTimeMillis()
    val since = period.start(now)
    val excluded = prefs.current.listeningExcluded
    val sources = listeningHistory.sources().filter { it.sharesStats && it.key !in excluded }.map { it.name }
    val tracks = runCatching { listeningHistory.tracks() }.getOrDefault(emptyList())
    return StatsView(
        period = period,
        sources = sources,
        library = if (period == Period.ALL) ListeningStats.library(tracks, now) else null,
        everywhere = if (period == Period.ALL) null else ListeningStats.playedSince(tracks, since),
        phone = phoneStats(period, since, now),
    )
}

private suspend fun AppContainer.phoneStats(period: Period, since: Long, now: Long): PhoneStats {
    val plays = db.plays()
    val offset = TimeZone.getDefault().getOffset(now).toLong()
    val today = (now + offset) / DAY_MS
    val allDays = plays.byDay(0, offset).associate { (it.key.toLongOrNull() ?: 0L) to it.plays.toLong() }
    val firstPlay = plays.firstPlay()
    val sinceDay = (since + offset) / DAY_MS
    val fromDay = if (period == Period.ALL) maxOf(firstPlay?.let { (it + offset) / DAY_MS } ?: today, today - 364) else sinceDay
    val songs = plays.topTracks(since, ListeningStats.TOP).mapNotNull { r ->
        trackFromJson(r.trackJson)?.let { t ->
            Ranked(t.id.toString(), t.title, t.artistLine.ifBlank { null }, t.artwork, t.id, r.plays.toLong(), r.plays * (t.durationMs ?: 0), t)
        }
    }
    return PhoneStats(
        plays = plays.countSince(since).toLong(),
        listenedMs = plays.listenedSince(since),
        songs = songs,
        artists = plays.topArtists(since, ListeningStats.TOP).map { it.ranked() },
        albums = plays.topAlbums(since, ListeningStats.TOP).map { it.ranked() },
        genres = plays.topGenres(since, 20).map { it.ranked() },
        byHour = plays.byHour(since, offset).associate { (it.key.toIntOrNull() ?: 0) to it.plays.toLong() },
        days = ListeningStats.days(allDays, today),
        activeDays = allDays.count { (d, p) -> d >= sinceDay && p > 0 },
        timeline = ListeningStats.timeline(allDays, fromDay, today),
        firstPlay = firstPlay,
    )
}

private fun CountRow.ranked() = Ranked(key, name ?: "Unknown", null, artwork?.let { Artwork.parse(it) }, ItemId.parse(key), plays.toLong(), listenedMs)

private val numbers: NumberFormat = NumberFormat.getIntegerInstance()

private fun count(n: Long, one: String, many: String = one + "s") = "${numbers.format(n)} ${if (n == 1L) one else many}"

private fun tile(n: Long, one: String, many: String) = numbers.format(n) to if (n == 1L) one else many

private fun duration(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes < 120 -> count(minutes, "minute")
        minutes < 48 * 60 -> count(minutes / 60, "hour")
        else -> "${count(minutes / 60, "hour")} (${count(minutes / 60 / 24, "day")})"
    }
}

private fun date(day: LocalDate): String = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(onSources: () -> Unit) {
    val nav = LocalBrowseNav.current
    val container = appContainer()
    var period by rememberSaveable { mutableStateOf(Period.ALL) }
    val loader = rememberLoader("stats-$period") { container.statsView(period) }
    val play: (List<Track>, Int) -> Unit = { list, i -> container.play(list, i) }

    Scaffold(topBar = { TopAppBar(title = { Text("Listening stats") }, navigationIcon = { BackButton(nav.back) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Period.entries) { p -> FilterChip(selected = p == period, onClick = { period = p }, label = { Text(p.label) }) }
            }
            Loaded(loader) { v ->
                val library = v.library
                val nothing = v.phone.plays == 0L && (library?.plays ?: 0L) == 0L && (v.everywhere?.songs ?: 0) == 0
                if (nothing) {
                    EmptyBox(if (v.period == Period.ALL) "No plays yet." else "No plays in this period yet.")
                    return@Loaded
                }
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (library != null) allTime(library, v.phone, play, nav.openItem) else period(v, play, nav.openItem)
                    item { SourcesNote(v.sources, onSources) }
                }
            }
        }
    }
}

private fun LazyListScope.allTime(s: LibraryStats, phone: PhoneStats, onPlay: (List<Track>, Int) -> Unit, onOpen: (ItemId, String) -> Unit) {
    item {
        Overview(
            headline = count(s.plays, "play"),
            subline = "${duration(s.listenedMs)} of music",
            tiles = buildList {
                add(tile(s.songsPlayed.toLong(), "song played", "songs played"))
                if (s.songs > 0) add("${(s.songsPlayed * 100.0 / s.songs).roundToInt()}%" to "of your library")
                add(tile(s.artistsPlayed.toLong(), "artist", "artists"))
                add(tile(s.albumsPlayed.toLong(), "album", "albums"))
                add(tile(s.liked.toLong(), "liked song", "liked songs"))
                s.averageRating?.let { add("%.1f ★".format(it) to "average rating") }
                if (phone.days.longestStreak > 1) add(tile(phone.days.longestStreak.toLong(), "day streak", "day streak"))
            },
        )
    }
    ranked("Top artists", s.topArtists, onPlay, onOpen)
    ranked("Top songs", s.topSongs, onPlay, onOpen)
    ranked("Top albums", s.topAlbums, onPlay, onOpen)
    if (s.topGenres.isNotEmpty()) item { BarList("Top genres", s.topGenres.take(SHOWN).map { Bar(it.name, it.plays) }) }
    if (s.decades.size > 1) item { ColumnChart("Plays by decade", s.decades) }
    if (s.rated > 0) item { BarList("Your ratings", s.ratings.reversed().map { Bar("${it.label} ★", it.value) }, unit = "song") }
    ranked("Recently played", s.recent, onPlay, onOpen, showPlays = false)
    ranked("Forgotten favorites", s.forgotten, onPlay, onOpen, note = "Songs you played a lot but not in the last 6 months.")
    phoneCharts(phone, allTime = true)
}

private fun LazyListScope.period(v: StatsView, onPlay: (List<Track>, Int) -> Unit, onOpen: (ItemId, String) -> Unit) {
    val p = v.phone
    item {
        Overview(
            headline = count(p.plays, "play"),
            subline = "${duration(p.listenedMs)} of music on this phone",
            tiles = buildList {
                v.everywhere?.let { e ->
                    add(tile(e.songs.toLong(), "song played", "songs played"))
                    add(tile(e.artists.toLong(), "artist", "artists"))
                    add(tile(e.albums.toLong(), "album", "albums"))
                }
                add(tile(p.activeDays.toLong(), "day with music", "days with music"))
                if (p.days.currentStreak > 0) add(tile(p.days.currentStreak.toLong(), "day streak", "day streak"))
            },
            note = "Songs, artists and albums count every source. Plays, time and top lists count this phone: servers only keep totals, which are under All time.",
        )
    }
    ranked("Top artists", p.artists, onPlay, onOpen)
    ranked("Top songs", p.songs, onPlay, onOpen)
    ranked("Top albums", p.albums, onPlay, onOpen)
    if (p.genres.isNotEmpty()) item { BarList("Top genres", p.genres.take(SHOWN).map { Bar(it.name, it.plays) }) }
    phoneCharts(p, allTime = false)
}

private fun LazyListScope.phoneCharts(p: PhoneStats, allTime: Boolean) {
    if (p.plays == 0L) return
    if (allTime) item { SectionTitle("On this phone") }
    if (p.timeline.count { it.value > 0 } >= if (allTime) 2 else 1) item { ColumnChart(if (allTime) "Plays per month" else "Plays over time", p.timeline) }
    item { ColumnChart("Days of the week", p.days.byWeekday) }
    item { ColumnChart("Time of day", (0 until 24).map { h -> Bar("${h}h", p.byHour[h] ?: 0) }, every = 6) }
    if (allTime) {
        item {
            val facts = buildList {
                p.firstPlay?.let { add("Listening since ${date(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate())}") }
                add("${count(p.days.activeDays.toLong(), "day")} with music")
                if (p.days.longestStreak > 0) add("Longest streak: ${count(p.days.longestStreak.toLong(), "day")}")
                if (p.days.currentStreak > 0) add("Current streak: ${count(p.days.currentStreak.toLong(), "day")}")
                p.days.bestDay?.let { (day, plays) -> add("Busiest day: ${date(LocalDate.ofEpochDay(day))}, ${count(plays, "play")}") }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                facts.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

private fun LazyListScope.ranked(
    title: String,
    rows: List<Ranked>,
    onPlay: (List<Track>, Int) -> Unit,
    onOpen: (ItemId, String) -> Unit,
    showPlays: Boolean = true,
    note: String? = null,
) {
    if (rows.isEmpty()) return
    item(key = "title-$title") {
        Column {
            SectionTitle(title)
            note?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
    item(key = "rows-$title") {
        var all by rememberSaveable(title) { mutableStateOf(false) }
        val tracks = rows.mapNotNull { it.track }
        Column {
            (if (all) rows else rows.take(SHOWN)).forEachIndexed { i, r ->
                val track = r.track
                val id = r.id
                val click: (() -> Unit)? = when {
                    track != null -> { { onPlay(tracks, tracks.indexOf(track).coerceAtLeast(0)) } }
                    id != null -> { { onOpen(id, r.name) } }
                    else -> null
                }
                RankRow(i, r, showPlays, click)
            }
            if (rows.size > SHOWN) {
                TextButton(onClick = { all = !all }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(if (all) "Show fewer" else "Show all ${rows.size}")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Overview(headline: String, subline: String, tiles: List<Pair<String, String>>, note: String? = null) {
    Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(20.dp)) {
            Text(headline, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(subline, style = MaterialTheme.typography.titleMedium)
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tiles.forEach { (value, label) ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            note?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

@Composable
private fun RankRow(index: Int, row: Ranked, showPlays: Boolean, onClick: (() -> Unit)?) {
    val lastPlayed = row.track?.stats?.lastPlayed
    val info = listOfNotNull(
        row.detail,
        if (showPlays) count(row.plays, "play") else null,
        if (!showPlays && lastPlayed != null) DateUtils.getRelativeTimeSpanString(lastPlayed).toString() else null,
    ).joinToString(" · ")
    ListItem(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(32.dp))
                ArtworkImage(row.artwork, size = 44.dp)
            }
        },
        headlineContent = { Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { if (info.isNotEmpty()) Text(info, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

@Composable
private fun BarList(title: String, bars: List<Bar>, unit: String = "play") {
    if (bars.isEmpty()) return
    val max = (bars.maxOfOrNull { it.value } ?: 1L).coerceAtLeast(1L)
    Column {
        SectionTitle(title)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            bars.forEach { b ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(b.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(110.dp))
                    Box(Modifier.weight(1f).height(14.dp)) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((b.value.toFloat() / max).coerceIn(0.01f, 1f))
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)),
                        )
                    }
                    Text(
                        count(b.value, unit),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp).width(88.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnChart(title: String, bars: List<Bar>, every: Int = ((bars.size + 7) / 8).coerceAtLeast(1)) {
    if (bars.isEmpty()) return
    val max = (bars.maxOfOrNull { it.value } ?: 1L).coerceAtLeast(1L)
    Column {
        SectionTitle(title)
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(110.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                bars.forEach { b ->
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .fillMaxHeight((b.value.toFloat() / max).coerceAtLeast(0.02f))
                                .background(
                                    if (b.value > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp),
                                ),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                bars.chunked(every).forEach { group ->
                    Text(
                        group.first().label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.weight(group.size.toFloat()),
                    )
                }
            }
        }
    }
}

@Composable
private fun SourcesNote(sources: List<String>, onSources: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (sources.isEmpty()) "No sources are counted." else "Counted from: ${sources.joinToString(", ")}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onSources) { Text("Change") }
    }
}
