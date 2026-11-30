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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.AppContainer
import app.dippd.music.library.Bar
import app.dippd.music.library.DayStats
import app.dippd.music.library.LibraryStats
import app.dippd.music.library.ListeningHistory
import app.dippd.music.library.ListeningStats
import app.dippd.music.library.PlayedSince
import app.dippd.music.library.Ranked
import app.dippd.music.ui.common.LocalBrowseNav
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.play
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
import kotlin.math.roundToInt

enum class Period(val label: String) { ALL("All time"), YEAR("This year"), MONTH("30 days"), WEEK("7 days") }

data class Charts(
    val plays: Long,
    val days: DayStats,
    val activeDays: Int,
    val timeline: List<Bar>,
    val byHour: Map<Int, Long>,
    val first: Long?,
)

data class StatsView(
    val period: Period,
    val sources: List<String>,
    val library: LibraryStats?,
    val activity: LibraryStats,
    val everywhere: PlayedSince?,
    val charts: Charts,
    val needsSignIn: List<ListeningHistory.Source>,
    val totalsOnly: List<String>,
    val fromServers: Boolean,
)

private const val SHOWN = 10

private fun Period.start(now: Long): Long = when (this) {
    Period.WEEK -> LocalDate.now().minusDays(6).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    Period.MONTH -> LocalDate.now().minusDays(29).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    Period.YEAR -> LocalDate.now().withDayOfYear(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    Period.ALL -> 0
}

private suspend fun AppContainer.statsView(period: Period): StatsView {
    val now = System.currentTimeMillis()
    val since = period.start(now)
    val zone = ZoneId.systemDefault()
    val excluded = prefs.current.listeningExcluded
    val sources = listeningHistory.sources().filter { it.sharesStats && it.key !in excluded }.map { it.name }
    val tracks = runCatching { listeningHistory.tracks() }.getOrDefault(emptyList())
    val timeline = runCatching { listeningHistory.plays(since, now + 60_000) }
        .getOrDefault(ListeningHistory.Timeline(emptyList(), emptyList(), emptyList(), false))
    val activity = ListeningStats.activity(timeline.plays, zone, now)
    val today = LocalDate.now(zone).toEpochDay()
    val sinceDay = Instant.ofEpochMilli(since).atZone(zone).toLocalDate().toEpochDay()
    val firstDay = activity.first?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() }
    val fromDay = if (period == Period.ALL) maxOf(firstDay ?: today, today - 364) else sinceDay
    return StatsView(
        period = period,
        sources = sources,
        library = if (period == Period.ALL) ListeningStats.library(tracks, now) else null,
        activity = activity.stats,
        everywhere = if (period == Period.ALL) null else ListeningStats.playedSince(activity.tracks + tracks, since),
        charts = Charts(
            plays = activity.stats.plays,
            days = ListeningStats.days(activity.perDay, today),
            activeDays = activity.perDay.count { (d, p) -> d >= sinceDay && p > 0 },
            timeline = ListeningStats.timeline(activity.perDay, fromDay, today),
            byHour = activity.byHour,
            first = activity.first,
        ),
        needsSignIn = timeline.needsSignIn,
        totalsOnly = timeline.totalsOnly.map { it.name },
        fromServers = timeline.fromServers,
    )
}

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

private fun names(list: List<String>): String = when (list.size) {
    0 -> ""
    1 -> list[0]
    else -> list.dropLast(1).joinToString(", ") + " and " + list.last()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(onSources: () -> Unit, onSignIn: (String, String) -> Unit) {
    val nav = LocalBrowseNav.current
    val container = appContainer()
    var period by rememberSaveable { mutableStateOf(Period.ALL) }
    val version by container.listeningHistory.version.collectAsStateWithLifecycle()
    val loader = rememberLoader("stats-$period-$version") { container.statsView(period) }
    val play: (List<Track>, Int) -> Unit = { list, i -> container.play(list, i) }

    Scaffold(topBar = { TopAppBar(title = { Text("Listening stats") }, navigationIcon = { BackButton(nav.back) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Period.entries) { p -> FilterChip(selected = p == period, onClick = { period = p }, label = { Text(p.label) }) }
            }
            Loaded(loader) { v ->
                val library = v.library
                val nothing = v.activity.plays == 0L && (library?.plays ?: 0L) == 0L && (v.everywhere?.songs ?: 0) == 0
                if (nothing && v.needsSignIn.isEmpty()) {
                    EmptyBox(if (v.period == Period.ALL) "No plays yet." else "No plays in this period yet.")
                    return@Loaded
                }
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (library != null) allTime(library, v, play, nav.openItem, onSignIn) else period(v, play, nav.openItem, onSignIn)
                    item { SourcesNote(v.sources, onSources) }
                }
            }
        }
    }
}

private fun LazyListScope.allTime(
    s: LibraryStats,
    v: StatsView,
    onPlay: (List<Track>, Int) -> Unit,
    onOpen: (ItemId, String) -> Unit,
    onSignIn: (String, String) -> Unit,
) {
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
                if (v.charts.days.longestStreak > 1) add(tile(v.charts.days.longestStreak.toLong(), "day streak", "day streak"))
            },
        )
    }
    signIn(v.needsSignIn, onSignIn)
    ranked("Top artists", s.topArtists, onPlay, onOpen)
    ranked("Top songs", s.topSongs, onPlay, onOpen)
    ranked("Top albums", s.topAlbums, onPlay, onOpen)
    if (s.topGenres.isNotEmpty()) item { BarList("Top genres", s.topGenres.take(SHOWN).map { Bar(it.name, it.plays) }) }
    if (s.decades.size > 1) item { ColumnChart("Plays by decade", s.decades) }
    if (s.rated > 0) item { BarList("Your ratings", s.ratings.reversed().map { Bar("${it.label} ★", it.value) }, unit = "song") }
    ranked("Recently played", s.recent, onPlay, onOpen, showPlays = false)
    ranked("Forgotten favorites", s.forgotten, onPlay, onOpen, note = "Songs you played a lot but not in the last 6 months.")
    charts(v, allTime = true)
}

private fun LazyListScope.period(
    v: StatsView,
    onPlay: (List<Track>, Int) -> Unit,
    onOpen: (ItemId, String) -> Unit,
    onSignIn: (String, String) -> Unit,
) {
    val a = v.activity
    item {
        Overview(
            headline = count(a.plays, "play"),
            subline = "${duration(a.listenedMs)} of music",
            tiles = buildList {
                v.everywhere?.let { e ->
                    add(tile(e.songs.toLong(), "song played", "songs played"))
                    add(tile(e.artists.toLong(), "artist", "artists"))
                    add(tile(e.albums.toLong(), "album", "albums"))
                }
                add(tile(v.charts.activeDays.toLong(), "day with music", "days with music"))
                if (v.charts.days.currentStreak > 0) add(tile(v.charts.days.currentStreak.toLong(), "day streak", "day streak"))
            },
            note = v.totalsOnly.takeIf { it.isNotEmpty() }?.let {
                "${names(it)} only ${if (it.size == 1) "shares" else "share"} totals, so ${if (it.size == 1) "its" else "their"} plays from other players are only under All time."
            },
        )
    }
    signIn(v.needsSignIn, onSignIn)
    ranked("Top artists", a.topArtists, onPlay, onOpen)
    ranked("Top songs", a.topSongs, onPlay, onOpen)
    ranked("Top albums", a.topAlbums, onPlay, onOpen)
    if (a.topGenres.isNotEmpty()) item { BarList("Top genres", a.topGenres.take(SHOWN).map { Bar(it.name, it.plays) }) }
    ranked("Recently played", a.recent, onPlay, onOpen, showPlays = false)
    charts(v, allTime = false)
}

private fun LazyListScope.signIn(sources: List<ListeningHistory.Source>, onSignIn: (String, String) -> Unit) {
    if (sources.isEmpty()) return
    item {
        Card(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                Text(
                    "Plays from your other players on ${names(sources.map { it.name })} aren't counted yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    sources.forEach { s ->
                        TextButton(onClick = { onSignIn(s.type ?: "navidrome", s.key) }) {
                            Text(if (sources.size == 1) "Sign in" else "Sign in to ${s.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.charts(v: StatsView, allTime: Boolean) {
    val c = v.charts
    if (c.plays == 0L) return
    if (allTime) item { SectionTitle(if (v.fromServers) "When you listen" else "On this phone") }
    if (c.timeline.count { it.value > 0 } >= if (allTime) 2 else 1) item { ColumnChart(if (allTime) "Plays per month" else "Plays over time", c.timeline) }
    item { ColumnChart("Days of the week", c.days.byWeekday) }
    item { ColumnChart("Time of day", (0 until 24).map { h -> Bar("${h}h", c.byHour[h] ?: 0) }, every = 6) }
    if (allTime) {
        item {
            val facts = buildList {
                c.first?.let { add("First dated play: ${date(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate())}") }
                add("${count(c.days.activeDays.toLong(), "day")} with music")
                if (c.days.longestStreak > 0) add("Longest streak: ${count(c.days.longestStreak.toLong(), "day")}")
                if (c.days.currentStreak > 0) add("Current streak: ${count(c.days.currentStreak.toLong(), "day")}")
                c.days.bestDay?.let { (day, plays) -> add("Busiest day: ${date(LocalDate.ofEpochDay(day))}, ${count(plays, "play")}") }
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
