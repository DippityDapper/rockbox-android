package app.dippd.music.ui.player

import androidx.compose.foundation.clickable
import app.dippd.rockbox.sdk.ui.songCount
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.sdk.ui.UrlImage as RemoteImage
import app.dippd.music.ui.common.appContainer
import app.dippd.rockbox.sdk.ui.BackButton
import kotlin.math.roundToInt

@Composable
fun QueueScreen(onBack: () -> Unit) {
    val container = appContainer()
    val queue by container.player.queue.collectAsStateWithLifecycle()
    val now by container.player.state.collectAsStateWithLifecycle()
    val offline by container.isOffline.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) { if (now.index > 0) listState.scrollToItem((now.index - 1).coerceAtLeast(0)) }

    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableFloatStateOf(1f) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Queue · ${songCount(queue.size)}") },
                navigationIcon = { BackButton(onBack) },
                actions = { TextButton(onClick = container.player::clearUpcoming, enabled = queue.size > 1) { Text("Clear") } },
            )
        },
    ) { padding ->
        LazyColumn(state = listState, modifier = Modifier.padding(padding).fillMaxSize()) {
            itemsIndexed(queue, key = { i, e -> "${e.mediaId}#$i" }) { i, entry ->
                val current = i == now.index
                val dragging = i == draggingIndex

                val unavailable = offline && app.dippd.rockbox.sdk.ItemId.parse(entry.mediaId)?.let { id -> id.source != "local" && container.offline.pathFor(id) == null } ?: true
                ListItem(
                    leadingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.DragHandle,
                                "Drag to reorder",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .pointerInput(i, queue.size) {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggingIndex = i
                                                dragOffset = 0f
                                                rowHeight = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.toFloat() ?: 160f
                                            },
                                            onDragEnd = {
                                                val target = (draggingIndex + (dragOffset / rowHeight).roundToInt()).coerceIn(0, queue.lastIndex)
                                                container.player.move(draggingIndex, target)
                                                draggingIndex = -1
                                                dragOffset = 0f
                                            },
                                            onDragCancel = { draggingIndex = -1; dragOffset = 0f },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragOffset += amount.y
                                            },
                                        )
                                    },
                            )
                            if (current) Icon(Icons.Default.Equalizer, "Playing", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
                            else RemoteImage(entry.artworkUri?.toString(), size = 44.dp)
                        }
                    },
                    headlineContent = {
                        Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    },
                    supportingContent = {
                        Text(if (unavailable) "Not downloaded" else entry.artist.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    trailingContent = {
                        IconButton(onClick = { container.player.removeAt(i) }, enabled = !current) { Icon(Icons.Default.Close, "Remove") }
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                    ),
                    modifier = Modifier
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (dragging) dragOffset else 0f
                            alpha = if (unavailable) 0.4f else 1f
                        }
                        .clickable(enabled = !unavailable) { container.player.skipTo(i) },
                )
            }
        }
    }
}
