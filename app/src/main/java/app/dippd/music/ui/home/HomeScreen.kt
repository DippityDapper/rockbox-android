package app.dippd.music.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.AppContainer
import app.dippd.music.library.LocalCollections
import app.dippd.music.ui.common.LocalBrowseNav
import app.dippd.music.ui.common.LocalShowMessage
import app.dippd.music.ui.common.ReloadWhenChanged
import app.dippd.music.ui.common.UiMessage
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.play
import app.dippd.music.ui.common.shortMessage
import app.dippd.music.ui.library.ShelfOfItems
import app.dippd.music.ui.library.rememberAudioPermission
import app.dippd.music.ui.plugins.PluginHomeSection
import app.dippd.music.ui.plugins.SlotLists
import app.dippd.music.ui.plugins.rememberContributions
import app.dippd.music.ui.settings.UpdatesAvailableCard
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Shelf
import app.dippd.rockbox.sdk.SignInRequiredException
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.ErrorBox
import app.dippd.rockbox.sdk.ui.LoadState
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.sdk.ui.friendlyMessage
import app.dippd.rockbox.sdk.ui.rememberLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

data class HomeData(val offlineAlbums: List<Collection>, val jumpBackIn: List<Collection>, val shelves: List<Shelf>, val shelvesError: String? = null)

suspend fun AppContainer.loadHome(offlineOnly: Boolean): HomeData {
    val (offlineAlbums, recent) = withContext(Dispatchers.Default) { saved(offlineOnly) }
    if (offlineOnly) return HomeData(offlineAlbums, recent, emptyList())
    val shelves = try {
        library.home()
    } catch (e: CancellationException) {
        throw e
    } catch (e: SignInRequiredException) {
        return HomeData(offlineAlbums, recent, emptyList())
    } catch (e: Exception) {
        return HomeData(offlineAlbums, recent, emptyList(), e.friendlyMessage())
    }
    return HomeData(offlineAlbums, recent, shelves)
}

private suspend fun AppContainer.saved(offlineOnly: Boolean): Pair<List<Collection>, List<Collection>> {
    val offlineAlbums = if (!offlineOnly) {
        emptyList()
    } else {
        offline.doneTracks().filter { it.album?.id != null }.groupBy { it.album!!.id!! }.map { (id, tracks) ->
            Collection(id, tracks.first().album?.name ?: "", tracks.first().artistLine, tracks.first().artwork, tracks.size, tracks.first().year)
        }
    }
    val offlineIds = offlineAlbums.map { it.id }.toSet()
    val recent = db.plays().recentNow(300).filter { it.albumId != null }.distinctBy { it.albumId }.mapNotNull { p ->
        val id = ItemId.parse(p.albumId!!) ?: return@mapNotNull null
        if (offlineOnly && id !in offlineIds) return@mapNotNull null
        if (!offlineOnly && library.sourceFor(id.source) == null) return@mapNotNull null
        Collection(id, p.album ?: "", p.artist, p.artwork?.let { Artwork.parse(it) })
    }.take(20)
    return offlineAlbums to recent
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onStats: () -> Unit, onSettings: () -> Unit, onConnections: () -> Unit, onUpdates: () -> Unit, onNotice: (NoticeTarget) -> Unit) {
    val container = appContainer()
    val nav = LocalBrowseNav.current
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val prefs by container.prefs.prefs.collectAsStateWithLifecycle()
    val offline by container.isOffline.collectAsStateWithLifecycle()
    val active by container.connections.active.collectAsStateWithLifecycle()
    val connections by container.connections.all.collectAsStateWithLifecycle()
    val version by container.plugins.version.collectAsStateWithLifecycle()
    val (granted, askAudio) = rememberAudioPermission()
    val signInNeeded by container.library.signInNeeded.collectAsStateWithLifecycle()
    val welcome = connections.none { it.linkedTo == null } && !granted
    val notices = rememberHomeNotices(welcome, signInNeeded)
    val loader = rememberLoader("home") { container.loadHome(container.isOffline.value) }
    ReloadWhenChanged(loader, "$offline-${active?.id}-$version-${signInNeeded.sorted()}")
    val state by loader.state.collectAsStateWithLifecycle()
    val sections = with(SlotLists) { rememberContributions().homeSections() }
    val hasSource = active != null && container.library.activeSource() != null

    fun playTracks(load: suspend () -> List<Track>) = scope.launch {
        runCatching { load() }
            .onSuccess { if (it.isEmpty()) showMessage(UiMessage("Nothing to play")) else container.play(it, shuffle = true) }
            .onFailure { showMessage(UiMessage(it.shortMessage("Couldn't load songs"))) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(greeting()) },
                actions = {
                    IconButton(onClick = onStats) { Icon(Icons.Default.BarChart, "Listening stats") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings") }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state is LoadState.Loading,
            onRefresh = { loader.reload() },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                if (welcome) {
                    item { Welcome(askAudio, onConnections) }
                }
                item(key = "notices") {
                    Column {
                        notices.forEach { notice ->
                            key(notice.id) {
                                HomeNoticeCard(notice) { target ->
                                    when (target) {
                                        is NoticeTarget.SetPluginEnabled -> container.plugins.entries.value
                                            .firstOrNull { it.key == target.entryKey && it.pluginId == target.pluginId }
                                            ?.let { container.plugins.setEnabled(it, target.enabled) }
                                        is NoticeTarget.Dismiss -> container.dismissedNotices.dismiss(target.noticeId)
                                        else -> onNotice(target)
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "updates") { UpdatesAvailableCard(onDetails = onUpdates) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            AssistChip(
                                onClick = {
                                    playTracks {
                                        val a = container.library.activeSource()
                                        if (!offline && a != null) container.library.tracks(ItemId(Kind.FOLDER, a.first.id, a.second.id, Folders.RANDOM_SONGS), 60)
                                        else container.library.local.tracks().shuffled().take(100)
                                    }
                                },
                                label = { Text("Quick mix") },
                                leadingIcon = { Icon(Icons.Default.Shuffle, null) },
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    val a = active
                                    val liked = if (!offline && a != null && hasSource) ItemId(Kind.FOLDER, a.type, a.id, Folders.LIKED) else LocalCollections.LIKED
                                    nav.openItem(liked, "Liked songs")
                                },
                                label = { Text("Liked songs") },
                                leadingIcon = { Icon(Icons.Default.Favorite, null) },
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { playTracks { container.offline.doneTracks() } },
                                label = { Text("Shuffle downloads") },
                                leadingIcon = { Icon(Icons.Default.OfflinePin, null) },
                            )
                        }
                    }
                }
                if (offline && hasSource) {
                    item {
                        Row(Modifier.padding(16.dp)) {
                            Icon(Icons.Default.CloudOff, null, Modifier.padding(end = 8.dp))
                            Text(
                                if (prefs.offlineMode) "Offline mode is on. Showing music on this phone."
                                else "Can't reach your server. Showing music on this phone.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                when (val s = state) {
                    LoadState.Loading -> item { LoadingBox(Modifier.padding(32.dp)) }
                    is LoadState.Error -> item { ErrorBox(s.message, onRetry = { loader.reload() }) }
                    is LoadState.Ready -> {
                        val d = s.data
                        item { ShelfOfItems("On this phone", d.offlineAlbums, null) }
                        item { ShelfOfItems("Jump back in", d.jumpBackIn, null) }
                        if (!offline && (active == null || hasSource)) {
                            sections.forEach { (c, section) ->
                                item(key = "plugin-${c.pluginId}-${section.id}") { PluginHomeSection(c, section) }
                            }
                            d.shelves.filter { sh -> sh.id != Folders.RECENT || d.jumpBackIn.isEmpty() }.forEach { shelf ->
                                item(key = "shelf-${shelf.id}") {
                                    ShelfOfItems(shelf.title, shelf.items, shelf.more?.let { more -> { nav.openItem(more, shelf.title) } })
                                }
                            }
                            d.shelvesError?.let { error ->
                                item(key = "shelves-error") { ErrorBox(error, onRetry = { loader.reload() }) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Welcome(askAudio: () -> Unit, onConnections: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Welcome to Rockbox", style = MaterialTheme.typography.titleLarge)
            Text("Play music on this phone or from your own server.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = askAudio) { Text("Use this phone") }
                FilledTonalButton(onClick = onConnections) { Text("Add a server") }
            }
        }
    }
}
