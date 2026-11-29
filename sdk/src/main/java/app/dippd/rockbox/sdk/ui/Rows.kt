package app.dippd.rockbox.sdk.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Track

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        modifier = modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
        leadingContent = { ArtworkImage(track.artwork) },
        headlineContent = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                listOf(track.artistLine, formatDurationMs(track.durationMs)).filter { it.isNotBlank() }.joinToString(" · "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = trailing,
    )
}

@Composable
fun CollectionRow(
    collection: Collection,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        modifier = modifier.combinedClickable(onClick = onClick),
        leadingContent = { ArtworkImage(collection.artwork) },
        headlineContent = { Text(collection.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            val songs = collection.count?.takeIf { collection.id.kind == Kind.ALBUM || collection.id.kind == Kind.PLAYLIST }?.let { songCount(it) }
            val parts = listOfNotNull(collection.subtitle, songs, collection.year?.toString())
            if (parts.isNotEmpty()) Text(parts.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = trailing,
    )
}
