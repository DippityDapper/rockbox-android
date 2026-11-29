package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.clickable
import app.dippd.rockbox.sdk.ui.songCount
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.api.DiscoverMixIn
import app.dippd.rockbox.quarry.api.DiscoverSeed
import app.dippd.rockbox.quarry.api.SearchResultOut
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.Loaded
import app.dippd.rockbox.sdk.ui.SectionTitle
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.ui.rememberLoader
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.quarry.ui.ResultRow

@Composable
fun OnlineMixScreen(title: String, artist: String?, songTitle: String?, onBack: () -> Unit, onDownload: (SearchResultOut) -> Unit) {
    val container = quarry()
    val sourcesOff by container.phone.sourcesOff.collectAsStateWithLifecycle()
    val chipsOff by container.phone.chipsOff.collectAsStateWithLifecycle()
    val off = sourcesOff + chipsOff
    val loader = rememberLoader("online-$artist-$songTitle-${off.sorted()}") {
        if (songTitle == null) container.recommendedSongs() else container.similarTo(artist, songTitle)
    }
    Scaffold(topBar = { TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            DiscoverySourceChips(container, setOf("similar"), Modifier.padding(vertical = 4.dp))
            Loaded(loader) { results ->
                if (results.isEmpty()) {
                    EmptyBox(if (off.isNotEmpty()) "Nothing new from the sources that are on. Try turning another one on." else "Nothing new found. Play and like a few songs first, so there's something to go on.")
                    return@Loaded
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Text("Not in your library yet. Tap ▶ to preview (it takes a few seconds), or download.",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
                    }
                    items(results, key = { it.source + ":" + it.id }) { r ->
                        ResultRow(r, onPreview = { container.preview(r) }, onDownload = { onDownload(r) })
                    }
                }
            }
        }
    }
}
