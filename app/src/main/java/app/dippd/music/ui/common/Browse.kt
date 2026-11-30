package app.dippd.music.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.AppContainer
import app.dippd.music.MusicApp
import app.dippd.music.player.MediaItems
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.ArtworkImage
import app.dippd.rockbox.sdk.ui.formatDurationMs
import app.dippd.rockbox.sdk.ui.songCount
import kotlinx.serialization.json.JsonPrimitive

@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as MusicApp).container

fun AppContainer.play(tracks: List<Track>, index: Int = 0, shuffle: Boolean = false) =
    player.play(MediaItems.tracks(tracks), index, shuffle)

fun AppContainer.playNext(tracks: List<Track>) = player.playNext(MediaItems.tracks(tracks))

fun AppContainer.addToQueue(tracks: List<Track>) = player.addToQueue(MediaItems.tracks(tracks))

fun Collection.isStarred(): Boolean = (extras["starred"] as? JsonPrimitive)?.content == "true"

fun Track.isStarred(): Boolean = stats.liked == true

@Composable
fun PlayShuffleButtons(tracks: List<Track>, modifier: Modifier = Modifier) {
    val container = appContainer()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { container.play(tracks) }, enabled = tracks.isNotEmpty()) {
            Icon(Icons.Default.PlayArrow, null)
            Text("Play", Modifier.padding(start = 6.dp))
        }
        FilledTonalButton(onClick = { container.play(tracks, shuffle = true) }, enabled = tracks.isNotEmpty()) {
            Icon(Icons.Default.Shuffle, null)
            Text("Shuffle", Modifier.padding(start = 6.dp))
        }
    }
}

enum class TrackLeading { Cover, TrackNumber, None }

@Composable
fun TrackItem(
    track: Track,
    onClick: () -> Unit,
    leading: TrackLeading = TrackLeading.Cover,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val container = appContainer()
    val openMenu = LocalSongMenu.current
    val starred by container.library.starred.collectAsStateWithLifecycle()
    val downloaded by container.offline.doneIds.collectAsStateWithLifecycle()
    val playing by container.player.state.collectAsStateWithLifecycle()
    val isCurrent = playing.track?.id == track.id
    val liked = starred[track.id.toString()] ?: track.isStarred()
    ListItem(
        onClick = { if (enabled) onClick() },
        onLongClick = { openMenu(track) },
        onLongClickLabel = "Song menu",
        modifier = if (enabled) Modifier else Modifier.padding(0.dp),
        leadingContent = {
            when (leading) {
                TrackLeading.Cover -> ArtworkImage(track.artwork)
                TrackLeading.TrackNumber -> Text(track.trackNo?.toString() ?: "", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(28.dp))
                TrackLeading.None -> {}
            }
        },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (track.id.toString() in downloaded) {
                    Icon(Icons.Default.OfflinePin, "On this phone", Modifier.size(14.dp).padding(end = 2.dp), tint = MaterialTheme.colorScheme.primary)
                }
                if (liked) Icon(Icons.Default.Favorite, "Liked", Modifier.size(14.dp).padding(end = 2.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    subtitle ?: listOfNotNull(track.artistLine.ifBlank { null }, formatDurationMs(track.durationMs).ifEmpty { null }).joinToString(" · "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailingContent = { IconButton(onClick = { openMenu(track) }) { Icon(Icons.Default.MoreVert, "Song menu") } },
    ) {
        Text(
            track.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

fun LazyListScope.trackItems(tracks: List<Track>, container: AppContainer, leading: TrackLeading = TrackLeading.Cover, keyPrefix: String = "t") {
    items(tracks.size, key = { "$keyPrefix-${tracks[it].id}#$it" }) { i ->
        TrackItem(tracks[i], onClick = { container.play(tracks, i) }, leading = leading)
    }
}

@Composable
fun CollectionCard(collection: Collection, onClick: () -> Unit, width: Dp = 150.dp) {
    Column(Modifier.width(width).clickable(onClick = onClick).padding(4.dp)) {
        ArtworkImage(collection.artwork, modifier = Modifier.fillMaxWidth().aspectRatio(1f), size = width, pixels = 400)
        Text(collection.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(
            listOfNotNull(collection.subtitle, collection.year?.toString()).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun CollectionRow(collection: Collection, onClick: () -> Unit) {
    val icon = when (collection.id.kind) {
        Kind.ARTIST -> Icons.Default.Person
        Kind.PLAYLIST -> Icons.AutoMirrored.Filled.QueueMusic
        Kind.ALBUM -> Icons.Default.Album
        Kind.GENRE -> Icons.Default.LibraryMusic
        else -> Icons.Default.Folder
    }
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            if (collection.artwork != null) ArtworkImage(collection.artwork) else Icon(icon, null, Modifier.size(48.dp).padding(8.dp))
        },
        headlineContent = { Text(collection.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val parts = listOfNotNull(
                collection.subtitle,
                if (collection.id.kind == Kind.PLAYLIST) collection.count?.let { songCount(it) } else null,
                if (collection.id.kind == Kind.PLAYLIST) formatDurationMs(collection.durationMs).ifEmpty { null } else null,
                if (collection.readOnly) "Read-only" else null,
            )
            if (parts.isNotEmpty()) Text(parts.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
    )
}

@Composable
fun <T> Shelf(title: String, items: List<T>, onMore: (() -> Unit)? = null, card: @Composable (T) -> Unit) {
    if (items.isEmpty()) return
    Column(Modifier.padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            onMore?.let { TextButton(onClick = it) { Text("See all") } }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(items) { card(it) }
        }
    }
}

@Composable
fun ItemCard(item: Item, onOpen: (Collection) -> Unit, onPlay: (Track) -> Unit) {
    when (item) {
        is Collection -> CollectionCard(item, onClick = { onOpen(item) })
        is Track -> CollectionCard(
            Collection(item.id, item.title, item.artistLine, item.artwork),
            onClick = { onPlay(item) },
        )
    }
}
