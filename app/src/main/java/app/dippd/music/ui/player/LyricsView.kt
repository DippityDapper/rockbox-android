package app.dippd.music.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dippd.music.library.LyricsService
import app.dippd.rockbox.sdk.Track
import app.dippd.music.ui.common.appContainer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

@Composable
fun LyricsView(song: Track, modifier: Modifier = Modifier) {
    val container = appContainer()
    var result by remember(song.id) { mutableStateOf<LyricsService.Result?>(null) }
    LaunchedEffect(song.id) { result = container.lyrics.get(song) }

    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            position = container.player.positionMs()
            delay(200)
        }
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        when (val r = result) {
            null -> CircularProgressIndicator()
            LyricsService.Result.None -> Text(
                "No lyrics for this song.\nAdd them to the file's tags, or turn on a lyrics plugin.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp),
            )
            is LyricsService.Result.Found -> {
                val lyrics = r.lyrics
                val lines = lyrics.lines
                val current = if (lyrics.synced) {
                    lines.indexOfLast { (it.start ?: Long.MAX_VALUE) + lyrics.offset <= position }
                } else -1
                val listState = rememberLazyListState()
                LaunchedEffect(current) {
                    if (current >= 0) listState.animateScrollToItem(current, -listState.layoutInfo.viewportSize.height / 3)
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(lines) { i, line ->
                        val active = i == current
                        Text(
                            line.value.ifBlank { "♪" },
                            style = if (lyrics.synced) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (!lyrics.synced || active) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = if (i < current) 0.45f else 0.6f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = line.start != null) { line.start?.let { container.player.seekTo(it + lyrics.offset) } }
                                .padding(horizontal = 4.dp),
                        )
                    }
                    item {
                        Text(
                            "Lyrics from " + if (r.source == "server") "your server" else r.source,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 24.dp),
                        )
                    }
                }
            }
        }
    }
}
