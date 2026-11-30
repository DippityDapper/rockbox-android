package app.dippd.music.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.AppContainer
import app.dippd.music.library.ListView
import app.dippd.music.library.LocalCollections
import app.dippd.music.library.SongList
import app.dippd.music.offline.KeepRules
import app.dippd.music.offline.OfflineViews
import app.dippd.music.ui.common.CollectionCard
import app.dippd.music.ui.common.LocalBrowseNav
import app.dippd.music.ui.common.LocalShowMessage
import app.dippd.music.ui.common.NameDialog
import app.dippd.music.ui.common.PlayShuffleButtons
import app.dippd.music.ui.common.ReloadWhenChanged
import app.dippd.music.ui.common.shortMessage
import app.dippd.music.ui.common.TrackItem
import app.dippd.music.ui.common.TrackLeading
import app.dippd.music.ui.common.UiMessage
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.isStarred
import app.dippd.music.ui.common.play
import app.dippd.music.ui.plugins.SlotLists
import app.dippd.music.ui.plugins.rememberContributions
import app.dippd.rockbox.sdk.Capability
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.Placement
import app.dippd.rockbox.sdk.PlaylistEdit
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.ArtworkImage
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.Loaded
import app.dippd.rockbox.sdk.ui.SectionTitle
import app.dippd.rockbox.sdk.ui.formatDurationMs
import app.dippd.rockbox.sdk.ui.rememberLoader
import app.dippd.rockbox.sdk.ui.songCount
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive

data class CollectionPage(val header: Collection?, val items: List<Item>, val hasMore: Boolean)

suspend fun loadCollection(container: AppContainer, id: ItemId, offline: Boolean): CollectionPage {
    if (offline) {
        val header = OfflineViews.item(container, id) as? Collection ?: throw IllegalStateException("Not on this phone. Download it to play it offline.")
        return CollectionPage(header, OfflineViews.browse(container, id), false)
    }
    val header = container.library.item(id) as? Collection
    val wholeList = id.kind == Kind.PLAYLIST || (id.kind == Kind.FOLDER && id.key == Folders.LIKED)
    val page = if (wholeList) container.library.allTracksOf(id) else container.library.browse(id, Page(0, 500))
    var items = page.items
    if (id.kind == Kind.FOLDER && id.key == Folders.LIKED && id.source != LocalCollections.SOURCE) {
        items = items + container.library.collections.likedTracks().filter { t -> items.none { it.id == t.id } }
    }
    return CollectionPage(header, items, page.hasMore)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(id: ItemId, title: String) {
    val container = appContainer()
    val nav = LocalBrowseNav.current
    val showMessage = LocalShowMessage.current
    val offline by container.isOffline.collectAsStateWithLifecycle()
    val version by container.library.playlistsVersion.collectAsStateWithLifecycle()
    val loader = rememberLoader("item-$id") { loadCollection(container, id, container.isOffline.value) }
    ReloadWhenChanged(loader, "$offline")
    LaunchedEffect(version) { if (version > 0 && id.kind == Kind.PLAYLIST) loader.reload(quiet = true) }
    val scope = rememberCoroutineScope()
    val starred by container.library.starred.collectAsStateWithLifecycle()
    val keepRules by container.db.keepRules().all().collectAsStateWithLifecycle(emptyList())
    val kept = keepRules.firstOrNull { it.collectionId == id.toString() }
    val caps = remember(id) { container.library.capabilitiesFor(id) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Collection?>(null) }
    var deleting by remember { mutableStateOf<Collection?>(null) }
    var editing by remember { mutableStateOf<List<Track>?>(null) }
    val placement = when (id.kind) {
        Kind.ALBUM -> Placement.ALBUM_MENU
        Kind.ARTIST -> Placement.ARTIST_MENU
        Kind.PLAYLIST -> Placement.PLAYLIST_MENU
        else -> null
    }
    val pluginActions = placement?.let { p -> with(SlotLists) { rememberContributions().actions(p) } }.orEmpty()
    val state by loader.state.collectAsStateWithLifecycle()
    val page = (state as? app.dippd.rockbox.sdk.ui.LoadState.Ready)?.data
    val header = page?.header
    val tracks = page?.items?.filterIsInstance<Track>().orEmpty()
    val editable = !offline && id.kind == Kind.PLAYLIST && header?.readOnly == false && page?.hasMore == false && (Capability.PLAYLISTS in caps)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (editing != null) "Edit playlist" else "") },
                navigationIcon = { BackButton(nav.back) },
                actions = {
                    val edits = editing
                    if (edits != null) {
                        IconButton(onClick = { editing = null }) { Icon(Icons.Default.Close, "Cancel") }
                        IconButton(onClick = {
                            editing = null
                            scope.launch {
                                runCatching { container.library.editPlaylist(id, PlaylistEdit.Replace(edits.map { it.id })) }
                                    .onSuccess { loader.reload(quiet = true) }
                                    .onFailure { showMessage(UiMessage(it.shortMessage("Couldn't save the playlist"))) }
                            }
                        }) { Icon(Icons.Default.Check, "Save") }
                        return@TopAppBar
                    }
                    if (!offline && header != null && Capability.LIKE in caps && (id.kind == Kind.ALBUM || id.kind == Kind.ARTIST)) {
                        val liked = starred[id.toString()] ?: header.isStarred()
                        IconButton(onClick = {
                            scope.launch {
                                runCatching { container.library.setCollectionLiked(id, !liked) }
                                    .onFailure { showMessage(UiMessage(it.shortMessage("Couldn't change it"))) }
                            }
                        }) { Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (liked) "Unlike" else "Like") }
                    }
                    if (!offline && header != null && Capability.DOWNLOAD in caps && (id.kind == Kind.PLAYLIST || id.kind == Kind.ALBUM || (id.kind == Kind.FOLDER && id.key == Folders.LIKED))) {
                        IconButton(onClick = {
                            scope.launch {
                                if (kept != null) {
                                    KeepRules.stop(container, kept)
                                    showMessage(UiMessage("No longer kept on this phone"))
                                } else {
                                    KeepRules.keep(container, header)
                                    showMessage(UiMessage("Kept on this phone. New songs download automatically."))
                                }
                            }
                        }) { Icon(if (kept != null) Icons.Default.OfflinePin else Icons.Default.DownloadForOffline, if (kept != null) "Stop keeping downloaded" else "Keep downloaded") }
                    }
                    if (header != null && (editable || pluginActions.isNotEmpty() || (!offline && container.plugins.hasRadio(id)))) {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (!offline && container.plugins.hasRadio(id)) {
                                    DropdownMenuItem(text = { Text("Start radio") }, onClick = {
                                        menu = false
                                        showMessage(UiMessage("Starting radio…"))
                                        container.appScope.launch {
                                            container.plugins.radio(id)?.let { t -> container.mainScope.launch { container.play(t) } }
                                        }
                                    })
                                }
                                if (editable) {
                                    DropdownMenuItem(text = { Text("Edit songs") }, onClick = { menu = false; editing = tracks })
                                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = header })
                                    DropdownMenuItem(text = { Text("Delete playlist") }, onClick = { menu = false; deleting = header })
                                }
                                pluginActions.forEach { (c, action) ->
                                    DropdownMenuItem(text = { Text(action.label) }, leadingIcon = { Icon(action.icon, null) }, onClick = {
                                        menu = false
                                        container.plugins.runAction(c, listOf(header))
                                    })
                                }
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val edits = editing
            if (edits != null) {
                EditList(edits) { editing = it }
            } else {
                Loaded(loader) { data -> CollectionContent(container, id, title, data) }
            }
        }
    }

    renaming?.let { p ->
        NameDialog("Rename playlist", p.title, onDismiss = { renaming = null }) { name ->
            renaming = null
            scope.launch {
                runCatching { container.library.editPlaylist(id, PlaylistEdit.Rename(name)) }
                    .onSuccess { loader.reload(quiet = true) }
                    .onFailure { showMessage(UiMessage(it.shortMessage("Couldn't rename it"))) }
            }
        }
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete “${p.title}”?") },
            text = { Text("The songs stay in your library.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        runCatching { container.library.deletePlaylist(id) }
                            .onSuccess { nav.back() }
                            .onFailure { showMessage(UiMessage(it.shortMessage("Couldn't delete it"))) }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CollectionContent(container: AppContainer, id: ItemId, title: String, data: CollectionPage) {
    val nav = LocalBrowseNav.current
    val prefs by container.prefs.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val sortable = id.kind == Kind.PLAYLIST
    val view = if (sortable) prefs.playlistViews[id.toString()] ?: ListView() else ListView()
    val inOrder = data.items.filterIsInstance<Track>()
    val tracks = remember(inOrder, view) { SongList.view(inOrder, view.sort, view.reversed) }
    val collections = data.items.filterIsInstance<Collection>()
    val header = data.header
    val leading = if (id.kind == Kind.ALBUM) TrackLeading.TrackNumber else TrackLeading.Cover
    val biography = (header?.extras?.get("biography") as? JsonPrimitive)?.content
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (header?.artwork != null || tracks.isNotEmpty()) {
                    ArtworkImage(header?.artwork ?: tracks.firstOrNull()?.artwork, size = 220.dp, pixels = 600)
                }
                Text(
                    header?.title ?: title,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 12.dp),
                )
                header?.owner?.let { owner ->
                    val ownerId = owner.id
                    Text(
                        owner.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (ownerId != null) Modifier.clickable { nav.openItem(ownerId, owner.name) } else Modifier,
                    )
                }
                val details = listOfNotNull(
                    header?.year?.toString(),
                    (header?.extras?.get("genre") as? JsonPrimitive)?.content,
                    if (tracks.isNotEmpty()) songCount(tracks.size) else null,
                    formatDurationMs(tracks.sumOf { it.durationMs ?: 0 }.takeIf { it > 0 }).ifEmpty { null },
                    if (header?.readOnly == true && id.kind == Kind.PLAYLIST) "Read-only" else null,
                )
                if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                if (tracks.isNotEmpty()) PlayShuffleButtons(tracks, Modifier.padding(top = 12.dp))
            }
        }
        biography?.takeIf { it.isNotBlank() }?.let { bio ->
            item {
                var expanded by remember { mutableStateOf(false) }
                Text(
                    bio,
                    maxLines = if (expanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp).clickable { expanded = !expanded },
                )
            }
        }
        if (id.kind == Kind.ARTIST && tracks.isNotEmpty()) item { SectionTitle("Top songs") }
        if (sortable && tracks.size > 1) {
            item(key = "sort") {
                SortControls(
                    view.sort,
                    view.reversed,
                    originalLabel = "Playlist order",
                    modifier = Modifier.padding(horizontal = 8.dp),
                    onChange = { sort, reversed ->
                        val key = id.toString()
                        scope.launch {
                            container.prefs.update { p ->
                                val next = ListView(sort, reversed)
                                p.copy(playlistViews = if (next == ListView()) p.playlistViews - key else p.playlistViews + (key to next))
                            }
                        }
                    },
                )
            }
        }
        itemsIndexed(tracks, key = { i, t -> "${t.id}#$i" }) { i, t ->
            TrackItem(t, onClick = { container.play(tracks, i) }, leading = leading)
        }
        if (collections.isNotEmpty()) {
            if (id.kind == Kind.ARTIST) item { SectionTitle("Albums") }
            if (collections.all { it.id.kind == Kind.ALBUM }) {
                items(collections.chunked(2), key = { row -> "row-${row.first().id}" }) { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { c -> Box(Modifier.weight(1f)) { CollectionCard(c, onClick = { nav.openItem(c.id, c.title) }, width = 170.dp) } }
                        if (row.size == 1) Box(Modifier.weight(1f))
                    }
                }
            } else {
                items(collections, key = { "c-${it.id}" }) { c -> app.dippd.music.ui.common.CollectionRow(c, onClick = { nav.openItem(c.id, c.title) }) }
            }
        }
        if (tracks.isEmpty() && collections.isEmpty()) item { EmptyBox("Nothing here yet", Modifier.padding(32.dp)) }
    }
}

@Composable
private fun EditList(tracks: List<Track>, onChange: (List<Track>) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(tracks, key = { i, t -> "${t.id}#$i" }) { i, t ->
            ListItem(
                leadingContent = { ArtworkImage(t.artwork) },
                headlineContent = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(t.artistLine, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingContent = {
                    Row {
                        IconButton(onClick = { if (i > 0) onChange(tracks.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0) {
                            Icon(Icons.Default.ArrowUpward, "Move up")
                        }
                        IconButton(onClick = { if (i < tracks.lastIndex) onChange(tracks.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < tracks.lastIndex) {
                            Icon(Icons.Default.ArrowDownward, "Move down")
                        }
                        IconButton(onClick = { onChange(tracks.toMutableList().apply { removeAt(i) }) }) { Icon(Icons.Default.Close, "Remove") }
                    }
                },
            )
        }
    }
}

@Composable
fun ShelfOfItems(title: String, items: List<Item>, onMore: (() -> Unit)?) {
    val container = appContainer()
    val nav = LocalBrowseNav.current
    if (items.isEmpty()) return
    app.dippd.music.ui.common.Shelf(title, items, onMore) { item ->
        app.dippd.music.ui.common.ItemCard(item, onOpen = { nav.openItem(it.id, it.title) }, onPlay = { t -> container.play(listOf(t)) })
    }
}
