package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dippd.rockbox.quarry.api.SearchResultOut
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.UrlImage
import app.dippd.rockbox.sdk.ui.songCount

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnlineAlbumScreen(album: SearchResultOut, onBack: () -> Unit, onDownload: ((SearchResultOut) -> Unit)?) {
    val container = quarry()
    val loader = rememberApiLoader("online-album-${album.source}-${album.id}") { container.musicApi.resolve(album.url) }
    Scaffold(topBar = { TopAppBar(title = { Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            ApiLoaded(loader) { resolved ->
                val songs = resolved.entries.ifEmpty { listOfNotNull(resolved.track) }
                if (songs.isEmpty()) {
                    EmptyBox("No songs found on this album.")
                    return@ApiLoaded
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        ListItem(
                            leadingContent = { UrlImage(album.thumbnail, size = 56.dp) },
                            supportingContent = {
                                Text(
                                    listOfNotNull(album.artists.joinToString(", ").ifBlank { null }, album.year?.toString(), songCount(songs.size)).joinToString(" · "),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = {
                                if (onDownload != null) Button(onClick = { onDownload(album) }) { Text("Download all", maxLines = 1) }
                            },
                        ) { Text(album.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                    items(songs, key = { it.source + ":" + it.id }) { r ->
                        ResultRow(r, onPreview = { container.preview(r) }, onDownload = onDownload?.let { d -> { d(r) } })
                    }
                }
            }
        }
    }
}
