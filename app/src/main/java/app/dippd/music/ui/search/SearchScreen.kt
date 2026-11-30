package app.dippd.music.ui.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.ui.common.CollectionRow
import app.dippd.music.ui.common.LocalBrowseNav
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.trackItems
import app.dippd.music.ui.plugins.PluginTab
import app.dippd.music.ui.plugins.rememberContributions
import app.dippd.music.ui.plugins.slots
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.TabArea
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.sdk.ui.SectionTitle
import app.dippd.rockbox.sdk.ui.friendlyMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

object SearchQuery {
    val text = MutableStateFlow("")
    val current: StateFlow<String> get() = text
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen() {
    val container = appContainer()
    val query by SearchQuery.text.collectAsStateWithLifecycle()
    val offline by container.isOffline.collectAsStateWithLifecycle()
    val contributions = rememberContributions()
    val pluginTabs = contributions.slots<Slot.Tab>().filter { it.second.area == TabArea.SEARCH }.sortedBy { it.second.order }
    val providers = remember(contributions) { container.plugins.searchProviders() }
    val tabs = listOf("Library") + if (offline) emptyList() else pluginTabs.map { it.second.label } + providers.map { it.value.label }
    var selected by rememberSaveable { mutableStateOf(0) }
    if (selected >= tabs.size) selected = 0

    Scaffold(topBar = { TopAppBar(title = { Text("Search") }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { SearchQuery.text.value = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                singleLine = true,
                placeholder = { Text(if (offline) "Search music on this phone" else "Songs, albums, artists") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { SearchQuery.text.value = "" }) { Icon(Icons.Default.Clear, "Clear") } },
            )
            if (tabs.size > 1) {
                PrimaryScrollableTabRow(selectedTabIndex = selected, edgePadding = 8.dp) {
                    tabs.forEachIndexed { i, t -> Tab(selected = selected == i, onClick = { selected = i }, text = { Text(t) }) }
                }
            }
            when {
                selected == 0 -> LibraryResults(query, offline)
                selected <= pluginTabs.size -> {
                    val (c, slot) = pluginTabs[selected - 1]
                    PluginTab(c, slot)
                }
                else -> ProviderResults(providers[selected - 1 - pluginTabs.size], query)
            }
        }
    }
}

@Composable
private fun LibraryResults(query: String, offline: Boolean) {
    val container = appContainer()
    val nav = LocalBrowseNav.current
    var results by remember { mutableStateOf<List<Item>?>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query, offline) {
        if (query.isBlank()) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(300)
        results = null
        error = null
        val local = container.library.searchLocal(query)
        val downloaded = if (!offline) {
            emptyList()
        } else {
            val q = query.lowercase()
            withContext(Dispatchers.Default) {
                container.offline.doneTracks().filter { t ->
                    t.title.lowercase().contains(q) || t.artistLine.lowercase().contains(q) || t.album?.name?.lowercase()?.contains(q) == true
                }
            }
        }
        val remote = if (offline) {
            Result.success(emptyList())
        } else {
            runCatching { container.library.activeSource()?.let { container.library.search(query, Page(0, 60)).items }.orEmpty() }
        }
        error = remote.exceptionOrNull()?.friendlyMessage()
        val playlists = container.library.collections.search("local", query, Page(0, 50)).items
        results = (remote.getOrDefault(emptyList()) + downloaded + playlists + local).distinctBy { it.id }
    }
    val list = results
    when {
        query.isBlank() -> EmptyBox(if (offline) "Search music on this phone" else "Search your library")
        list == null -> LoadingBox()
        list.isEmpty() -> EmptyBox(error ?: "Nothing found")
        else -> {
            val collections = list.filterIsInstance<Collection>()
            val tracks = list.filterIsInstance<Track>()
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                error?.let { item { Text(it, Modifier.padding(16.dp)) } }
                if (collections.isNotEmpty()) {
                    item { SectionTitle("Artists, albums and playlists") }
                    items(collections, key = { "c-${it.id}" }) { c -> CollectionRow(c, onClick = { nav.openItem(c.id, c.title) }) }
                }
                if (tracks.isNotEmpty()) {
                    item { SectionTitle("Songs") }
                    trackItems(tracks, container, keyPrefix = "s")
                }
            }
        }
    }
}
