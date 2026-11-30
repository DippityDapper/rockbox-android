package app.dippd.music.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.library.LocalCollections
import app.dippd.music.library.LocalSource
import app.dippd.music.ui.plugins.SlotLists
import app.dippd.music.ui.plugins.rememberContributions
import app.dippd.rockbox.sdk.Capability
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Placement
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.ArtworkImage
import app.dippd.rockbox.sdk.ui.LoadingBox
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

val LocalSongMenu = staticCompositionLocalOf<(Track) -> Unit> { {} }

class BrowseNav(
    val openItem: (ItemId, String) -> Unit,
    val back: () -> Unit,
)

val LocalBrowseNav = staticCompositionLocalOf { BrowseNav({ _, _ -> }, {}) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackMenuSheet(track: Track, onDismiss: () -> Unit) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val nav = LocalBrowseNav.current
    val starred by container.library.starred.collectAsStateWithLifecycle()
    val ratings by container.library.ratings.collectAsStateWithLifecycle()
    val downloaded by container.offline.doneIds.collectAsStateWithLifecycle()
    val offline by container.isOffline.collectAsStateWithLifecycle()
    val caps = remember(track.id) { container.library.capabilitiesFor(track.id) }
    val liked = starred[track.id.toString()] ?: track.isStarred()
    val rating = ratings[track.id.toString()] ?: track.stats.rating ?: 0
    var pickPlaylist by remember { mutableStateOf(false) }
    val pluginActions = with(SlotLists) { rememberContributions().actions(Placement.SONG_MENU) }
        .filter { (_, action) -> runCatching { action.appliesTo(track) }.getOrDefault(false) }
    val isLocal = track.id.source == LocalSource.SOURCE
    val canReachSource = isLocal || !offline

    fun done(message: String? = null) {
        message?.let { showMessage(UiMessage(it)) }
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            ListItem(
                leadingContent = { ArtworkImage(track.artwork, size = 52.dp) },
                headlineContent = { Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(listOfNotNull(track.artistLine.ifBlank { null }, track.album?.name).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
            if (Capability.RATE in caps && canReachSource) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    (1..5).forEach { n ->
                        IconButton(onClick = {
                            scope.launch {
                                runCatching { container.library.rate(track.id, if (rating == n) 0 else n) }
                                    .onFailure { showMessage(UiMessage(it.shortMessage("Couldn't rate it"))) }
                            }
                        }) { Icon(if (n <= rating) Icons.Default.Star else Icons.Default.StarBorder, "$n stars", tint = MaterialTheme.colorScheme.primary) }
                    }
                }
            }
            HorizontalDivider()
            MenuRow(Icons.Default.PlaylistPlay, "Play next") {
                container.playNext(listOf(track))
                done("Playing next")
            }
            MenuRow(Icons.AutoMirrored.Filled.QueueMusic, "Add to queue") {
                container.addToQueue(listOf(track))
                done("Added to queue")
            }
            if (canReachSource && container.plugins.hasRadio(track.id)) {
                MenuRow(Icons.Default.Radio, "Start radio") {
                    showMessage(UiMessage("Starting radio from “${track.title}”…"))
                    container.appScope.launch {
                        container.plugins.radio(track.id)?.let { tracks -> container.mainScope.launch { container.play(tracks) } }
                    }
                    onDismiss()
                }
            }
            if (canReachSource) {
                MenuRow(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (liked) "Remove from liked songs" else "Like") {
                    scope.launch {
                        runCatching { container.library.setLiked(track, !liked) }
                            .onSuccess { done(if (liked) "Removed from liked songs" else "Added to liked songs") }
                            .onFailure { done(it.shortMessage("Couldn't update liked songs")) }
                    }
                }
                MenuRow(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to playlist") { pickPlaylist = true }
            }
            if (track.id.toString() in downloaded) {
                MenuRow(Icons.Default.OfflinePin, "Remove from this phone") {
                    container.appScope.launch { container.offline.remove(listOf(track.id)) }
                    done("Removed from this phone")
                }
            } else if (!offline && Capability.DOWNLOAD in caps) {
                MenuRow(Icons.Default.DownloadForOffline, "Download to this phone") {
                    container.appScope.launch { container.offline.add(listOf(track)) }
                    done("Downloading to this phone")
                }
            }
            track.album?.id?.let { id -> MenuRow(Icons.Default.Album, "Go to album") { nav.openItem(id, track.album?.name.orEmpty()); onDismiss() } }
            track.artists.firstOrNull()?.let { a -> a.id?.let { id -> MenuRow(Icons.Default.Person, "Go to artist") { nav.openItem(id, a.name); onDismiss() } } }
            if (canReachSource) {
                pluginActions.forEach { (c, action) ->
                    MenuRow(action.icon, action.label) {
                        container.plugins.runAction(c, listOf(track))
                        onDismiss()
                    }
                }
            }
        }
    }

    if (pickPlaylist) {
        PlaylistPicker(
            tracks = listOf(track),
            onDone = { message ->
                pickPlaylist = false
                done(message)
            },
            onDismiss = { pickPlaylist = false },
        )
    }
}

@Composable
fun PlaylistPicker(tracks: List<Track>, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    var targets by remember { mutableStateOf<List<Collection>?>(null) }
    var copies by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        targets = runCatching { container.library.playlistTargets() }.getOrDefault(emptyList()).filter { p ->
            p.id.source == LocalCollections.SOURCE || tracks.all { it.id.source == p.id.source && it.id.connection == p.id.connection }
        }
    }
    LaunchedEffect(targets) {
        val list = targets ?: return@LaunchedEffect
        val wanted = tracks.map { it.id }.toSet()
        val gate = Semaphore(4)
        list.forEach { p ->
            launch {
                gate.withPermit {
                    val entries = runCatching { container.library.playlistEntries(p.id) }.getOrNull() ?: return@withPermit
                    val present = entries.toSet()
                    val found = if (tracks.size == 1) entries.count { it in wanted } else wanted.count { it in present }
                    copies = copies + (p.id.toString() to found)
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            val list = targets
            if (list == null) {
                LoadingBox(Modifier.padding(16.dp))
            } else {
                LazyColumn {
                    item {
                        ListItem(
                            modifier = Modifier.clickable { creating = true },
                            leadingContent = { Icon(Icons.Default.Add, null) },
                            headlineContent = { Text("New playlist") },
                        )
                    }
                    items(list, key = { it.id.toString() }) { p ->
                        val found = copies[p.id.toString()] ?: 0
                        val already = alreadyText(found, tracks.size)
                        ListItem(
                            modifier = Modifier.clickable {
                                scope.launch {
                                    runCatching { container.library.addToPlaylist(p.id, tracks) }
                                        .onSuccess { onDone(if (tracks.size == 1 && found > 0) "Added another copy to ${p.title}" else "Added to ${p.title}") }
                                        .onFailure { onDone(it.shortMessage("Couldn't add it")) }
                                }
                            },
                            headlineContent = { Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = if (p.subtitle != null || already != null) {
                                {
                                    Column {
                                        p.subtitle?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        already?.let { Text(it, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    }
                                }
                            } else {
                                null
                            },
                            trailingContent = if (found > 0) {
                                { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (creating) {
        NameDialog("New playlist", "", onDismiss = { creating = false }) { name ->
            creating = false
            scope.launch {
                runCatching { container.library.createPlaylist(name, tracks) }
                    .onSuccess { onDone("Created $name") }
                    .onFailure { onDone(it.shortMessage("Couldn't create it")) }
            }
        }
    }
}

private fun alreadyText(found: Int, adding: Int): String? = when {
    found <= 0 -> null
    adding == 1 && found == 1 -> "Already in it"
    adding == 1 -> "In it $found times"
    found == adding -> "All $adding songs already in it"
    else -> "$found of $adding songs already in it"
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun MenuRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
