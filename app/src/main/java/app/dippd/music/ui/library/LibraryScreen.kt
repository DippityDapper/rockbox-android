package app.dippd.music.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.music.AppContainer
import app.dippd.music.library.LocalCollections
import app.dippd.music.ui.common.CollectionCard
import app.dippd.music.ui.common.CollectionRow
import app.dippd.music.ui.common.LocalBrowseNav
import app.dippd.music.ui.common.LocalShowMessage
import app.dippd.music.ui.common.NameDialog
import app.dippd.music.ui.common.PlayShuffleButtons
import app.dippd.music.ui.common.UiMessage
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.shortMessage
import app.dippd.music.ui.common.trackItems
import app.dippd.music.ui.plugins.PluginTab
import app.dippd.music.ui.plugins.rememberContributions
import app.dippd.music.ui.plugins.slots
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.TabArea
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.ErrorBox
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.sdk.ui.friendlyMessage
import app.dippd.rockbox.sdk.ui.songCount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private sealed interface LibraryTab {
    val title: String
    val key: String

    data class Folder(val folder: Collection) : LibraryTab {
        override val title get() = folder.title
        override val key get() = folder.id.toString()
    }

    data object Playlists : LibraryTab {
        override val title = "Playlists"
        override val key = "playlists"
    }

    data object Downloaded : LibraryTab {
        override val title = "Downloaded"
        override val key = "downloaded"
    }

    data object OnDevice : LibraryTab {
        override val title = "Local files"
        override val key = "device"
    }

    data class Plugin(val contribution: app.dippd.music.plugins.Contribution, val slot: Slot.Tab) : LibraryTab {
        override val title get() = slot.label
        override val key get() = "plugin:${contribution.pluginId}:${slot.id}"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onSettings: () -> Unit) {
    val container = appContainer()
    val nav = LocalBrowseNav.current
    val offline by container.isOffline.collectAsStateWithLifecycle()
    val active by container.connections.active.collectAsStateWithLifecycle()
    val version by container.plugins.version.collectAsStateWithLifecycle()
    var roots by remember(active?.id, version) { mutableStateOf<List<Collection>>(emptyList()) }
    LaunchedEffect(active?.id, version) { roots = runCatching { container.library.roots() }.getOrDefault(emptyList()) }
    val pluginTabs = rememberContributions().slots<Slot.Tab>().filter { it.second.area == TabArea.LIBRARY }.sortedBy { it.second.order }

    val tabs: List<LibraryTab> = buildList {
        if (!offline) {
            roots.filter { it.id.key != Folders.LIKED && it.id.key != Folders.RECENT }.forEach { r ->
                if (r.id.key == Folders.PLAYLISTS) add(LibraryTab.Playlists) else add(LibraryTab.Folder(r))
            }
            if (none { it is LibraryTab.Playlists }) add(LibraryTab.Playlists)
            pluginTabs.forEach { (c, s) -> add(LibraryTab.Plugin(c, s)) }
        }
        add(LibraryTab.Downloaded)
        add(LibraryTab.OnDevice)
    }
    var selectedKey by rememberSaveable { mutableStateOf("") }
    val selected = tabs.firstOrNull { it.key == selectedKey } ?: tabs.first()
    val likedId = remember(active?.id, offline) {
        val c = active
        if (c != null && !offline && container.library.activeSource() != null) ItemId(Kind.FOLDER, c.type, c.id, Folders.LIKED) else LocalCollections.LIKED
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Library") },
                actions = {
                    IconButton(onClick = { nav.openItem(likedId, "Liked songs") }) { Icon(Icons.Default.Favorite, "Liked songs") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryScrollableTabRow(selectedTabIndex = tabs.indexOf(selected).coerceAtLeast(0), edgePadding = 8.dp) {
                tabs.forEach { tab -> Tab(selected = tab == selected, onClick = { selectedKey = tab.key }, text = { Text(tab.title) }) }
            }
            when (val t = selected) {
                is LibraryTab.Folder -> if (t.folder.id.key == Folders.SONGS) SongsTab(t.folder.id) else FolderTab(t.folder.id)
                LibraryTab.Playlists -> PlaylistsTab()
                LibraryTab.Downloaded -> DownloadedTab()
                LibraryTab.OnDevice -> OnDeviceTab()
                is LibraryTab.Plugin -> PluginTab(t.contribution, t.slot)
            }
        }
    }
}

class PagedViewModel(private val load: suspend (Page) -> app.dippd.rockbox.sdk.PageOf<Item>) : ViewModel() {
    data class State(val items: List<Item> = emptyList(), val loading: Boolean = true, val hasMore: Boolean = true, val error: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        more()
    }

    fun more() {
        val current = _state.value
        if (current.loading && current.items.isNotEmpty()) return
        _state.value = current.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { load(Page(current.items.size, PAGE)) }
                .onSuccess { page -> _state.value = State(current.items + page.items, false, page.hasMore && page.items.isNotEmpty()) }
                .onFailure { _state.value = current.copy(loading = false, error = it.friendlyMessage()) }
        }
    }

    fun refresh() {
        _state.value = State()
        more()
    }

    companion object {
        const val PAGE = 100
    }
}

@Composable
fun rememberPaged(key: String, load: suspend (Page) -> app.dippd.rockbox.sdk.PageOf<Item>): PagedViewModel = viewModel(key = key) { PagedViewModel(load) }

@Composable
fun FolderTab(folder: ItemId) {
    val container = appContainer()
    val nav = LocalBrowseNav.current
    val paged = rememberPaged("folder-$folder") { page -> container.library.browse(folder, page) }
    val state by paged.state.collectAsStateWithLifecycle()
    when {
        state.items.isEmpty() && state.loading -> LoadingBox()
        state.items.isEmpty() && state.error != null -> ErrorBox(state.error!!, onRetry = paged::refresh)
        state.items.isEmpty() -> EmptyBox("Nothing here yet")
        else -> PagedItems(state, paged::more, container, onOpen = { nav.openItem(it.id, it.title) })
    }
}

@Composable
private fun PagedItems(state: PagedViewModel.State, onMore: () -> Unit, container: AppContainer, onOpen: (Collection) -> Unit) {
    val tracks = state.items.filterIsInstance<Track>()
    val collections = state.items.filterIsInstance<Collection>()
    val grid = collections.isNotEmpty() && collections.all { it.id.kind == Kind.ALBUM }
    if (grid) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(collections, key = { it.id.toString() }) { c -> CollectionCard(c, onClick = { onOpen(c) }) }
            val error = state.error
            when {
                error != null -> item(span = { GridItemSpan(maxLineSpan) }) { MoreFailed(error, onMore) }
                state.hasMore -> item { LaunchedEffect(collections.size) { onMore() } }
            }
        }
    } else {
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
            if (tracks.isNotEmpty()) item { PlayShuffleButtons(tracks, Modifier.padding(16.dp)) }
            items(collections, key = { "c-${it.id}" }) { c -> CollectionRow(c, onClick = { onOpen(c) }) }
            trackItems(tracks, container)
            val error = state.error
            when {
                error != null -> item { MoreFailed(error, onMore) }
                state.hasMore -> item { LaunchedEffect(state.items.size) { onMore() } }
            }
        }
    }
}

@Composable
private fun MoreFailed(error: String, onRetry: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Some items didn't load: $error",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

class PlaylistsTabState : ViewModel() {
    val playlists = mutableStateOf<List<Collection>?>(null)
    val error = mutableStateOf<String?>(null)
}

@Composable
fun PlaylistsTab() {
    val container = appContainer()
    val nav = LocalBrowseNav.current
    val showMessage = LocalShowMessage.current
    val version by container.library.playlistsVersion.collectAsStateWithLifecycle()
    val active by container.connections.active.collectAsStateWithLifecycle()
    val saved: PlaylistsTabState = viewModel()
    var playlists by saved.playlists
    var error by saved.error
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(version, active?.id) {
        val remote = runCatching {
            container.library.activeSource()?.let { (s, c) -> s.browse(ItemId(Kind.FOLDER, s.id, c.id, Folders.PLAYLISTS), Page(0, 500)).items.filterIsInstance<Collection>() }.orEmpty()
        }
        error = remote.exceptionOrNull()?.friendlyMessage()
        playlists = remote.getOrDefault(emptyList()) + container.library.collections.playlists()
    }
    Box(Modifier.fillMaxSize()) {
        val list = playlists
        when {
            list == null -> LoadingBox()
            list.isEmpty() && error != null -> ErrorBox(error!!)
            list.isEmpty() -> EmptyBox("No playlists yet")
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                error?.let { item { Text(it, Modifier.padding(16.dp)) } }
                items(list, key = { it.id.toString() }) { p -> CollectionRow(p, onClick = { nav.openItem(p.id, p.title) }) }
            }
        }
        FloatingActionButton(
            onClick = { creating = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Default.Add, contentDescription = "New playlist") }
    }
    if (creating) {
        NameDialog("New playlist", "", onDismiss = { creating = false }) { name ->
            creating = false
            scope.launch {
                runCatching { container.library.createPlaylist(name, emptyList()) }
                    .onSuccess { showMessage(UiMessage("Created $name")) }
                    .onFailure { showMessage(UiMessage(it.shortMessage("Couldn't create it"))) }
            }
        }
    }
}
