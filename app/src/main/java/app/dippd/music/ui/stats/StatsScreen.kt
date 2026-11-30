package app.dippd.music.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.ui.ArtworkImage
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.Loaded
import app.dippd.rockbox.sdk.ui.SectionTitle
import app.dippd.music.ui.common.appContainer
import app.dippd.rockbox.sdk.ui.rememberLoader
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.music.ui.common.LocalBrowseNav
import app.dippd.music.ui.common.plural
import java.util.Calendar
import java.util.TimeZone

data class Stats(
    val plays: Int,
    val listenedMs: Long,
    val songs: List<CountRow>,
    val artists: List<CountRow>,
    val albums: List<CountRow>,
    val genres: List<CountRow>,
    val byHour: Map<Int, Int>,
    val since: Long,
)

enum class Period(val label: String) { WEEK("7 days"), MONTH("30 days"), YEAR("This year"), ALL("All time") }

private fun Period.start(): Long {
    val now = System.currentTimeMillis()
    return when (this) {
        Period.WEEK -> now - 7L * 86_400_000
        Period.MONTH -> now - 30L * 86_400_000
        Period.YEAR -> Calendar.getInstance().apply { set(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis
        Period.ALL -> 0
    }
}

private suspend fun AppContainer.stats(period: Period): Stats {
    val since = period.start()
    val plays = db.plays()
    val offset = TimeZone.getDefault().getOffset(System.currentTimeMillis()).toLong()
    return Stats(
        plays = plays.countSince(since),
        listenedMs = plays.listenedSince(since),
        songs = plays.topSongs(since, 10),
        artists = plays.topArtists(since, 10),
        albums = plays.topAlbums(since, 10),
        genres = plays.topGenres(since, 6),
        byHour = plays.byHour(since, offset).associate { (it.key.toIntOrNull() ?: 0) to it.plays },
        since = if (period == Period.ALL) plays.firstPlay() ?: 0 else since,
    )
}

private fun hours(ms: Long): String {
    val minutes = (ms / 60_000).toInt()
    return if (minutes < 120) plural(minutes, "minute") else plural(minutes / 60, "hour")
}

@Composable
fun StatsScreen() {
    val nav = LocalBrowseNav.current
    val container = appContainer()
    var period by rememberSaveable { mutableStateOf(Period.MONTH) }
    val loader = rememberLoader("stats-$period") { container.stats(period) }

    Scaffold(topBar = { TopAppBar(title = { Text("Listening stats") }, navigationIcon = { BackButton(nav.back) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Period.entries) { p -> FilterChip(selected = p == period, onClick = { period = p }, label = { Text(p.label) }) }
            }
            Loaded(loader) { s ->
                if (s.plays == 0) {
                    EmptyBox("No plays in this period yet.")
                    return@Loaded
                }
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Card(Modifier.fillMaxWidth().padding(16.dp)) {
                            Column(Modifier.padding(20.dp)) {
                                Text(plural(s.plays, "play"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                Text("${hours(s.listenedMs)} of music", style = MaterialTheme.typography.titleMedium)
                                s.artists.firstOrNull()?.name?.let {
                                    Text("Top artist: $it", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                                }
                                s.songs.firstOrNull()?.name?.let { Text("Top song: $it", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                s.genres.firstOrNull()?.name?.let { Text("Top genre: $it", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                    item { SectionTitle("Top artists") }
                    itemsIndexed(s.artists, key = { _, r -> "ar-${r.key}" }) { i, r -> RankRow(i, r, showCover = true) }
                    item { SectionTitle("Top songs") }
                    itemsIndexed(s.songs, key = { _, r -> "so-${r.key}" }) { i, r -> RankRow(i, r, showCover = true) }
                    item { SectionTitle("Top albums") }
                    itemsIndexed(s.albums, key = { _, r -> "al-${r.key}" }) { i, r ->
                        RankRow(i, r, showCover = true, onClick = { app.dippd.rockbox.sdk.ItemId.parse(r.key)?.let { nav.openItem(it, r.name ?: "") } })
                    }
                    if (s.genres.isNotEmpty()) {
                        item { SectionTitle("Genres") }
                        itemsIndexed(s.genres, key = { _, r -> "ge-${r.key}" }) { i, r -> RankRow(i, r, showCover = false) }
                    }
                    item {
                        SectionTitle("When you listen")
                        HourChart(s.byHour)
                    }
                }
            }
        }
    }
}

@Composable
private fun RankRow(index: Int, row: CountRow, showCover: Boolean, onClick: (() -> Unit)? = null) {
    ListItem(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(28.dp))
                if (showCover) ArtworkImage(row.artwork?.let { Artwork.parse(it) }, size = 44.dp)
            }
        },
        headlineContent = { Text(row.name ?: "Unknown", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text("${plural(row.plays, "play")} · ${hours(row.listenedMs)}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}

@Composable
private fun HourChart(byHour: Map<Int, Int>) {
    val max = (byHour.values.maxOrNull() ?: 1).coerceAtLeast(1)
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(120.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (h in 0 until 24) {
                val v = byHour[h] ?: 0
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight((v.toFloat() / max).coerceAtLeast(0.02f))
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("0h", "6h", "12h", "18h", "24h").forEachIndexed { i, label ->
                Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(if (i == 4) 0.5f else 1f))
            }
        }
    }
}
