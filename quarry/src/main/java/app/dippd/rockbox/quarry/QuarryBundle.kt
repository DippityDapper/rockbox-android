package app.dippd.rockbox.quarry

import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.api.ApiException
import app.dippd.rockbox.quarry.api.ProviderOut
import app.dippd.rockbox.quarry.api.QJson
import app.dippd.rockbox.quarry.api.SearchResultOut
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.ui.AdminScreen
import app.dippd.rockbox.quarry.ui.DiscoverySourceChips
import app.dippd.rockbox.quarry.ui.DownloadSheet
import app.dippd.rockbox.quarry.ui.DownloadTarget
import app.dippd.rockbox.quarry.ui.DownloadsScreen
import app.dippd.rockbox.quarry.ui.ListenTogetherScreen
import app.dippd.rockbox.quarry.ui.OnlineMixScreen
import app.dippd.rockbox.quarry.ui.PeopleScreen
import app.dippd.rockbox.quarry.ui.ProvidersScreen
import app.dippd.rockbox.quarry.ui.providerNames
import app.dippd.rockbox.quarry.ui.QuarrySetup
import app.dippd.rockbox.quarry.ui.ResultRow
import app.dippd.rockbox.quarry.ui.SearchScreen
import app.dippd.rockbox.quarry.ui.ServerFeaturesScreen
import app.dippd.rockbox.quarry.ui.SmartPlaylistScreen
import app.dippd.rockbox.quarry.ui.SongRef
import app.dippd.rockbox.quarry.ui.SuggestionDetailScreen
import app.dippd.rockbox.quarry.ui.SuggestionsScreen
import app.dippd.rockbox.quarry.ui.TagEditorScreen
import app.dippd.rockbox.sdk.AcquireTarget
import app.dippd.rockbox.sdk.Acquirer
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.ConnectionType
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.Lrc
import app.dippd.rockbox.sdk.Lyrics
import app.dippd.rockbox.sdk.LyricsProvider
import app.dippd.rockbox.sdk.Placement
import app.dippd.rockbox.sdk.Plugin
import app.dippd.rockbox.sdk.PluginBundle
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.PluginInfo
import app.dippd.rockbox.sdk.Registry
import app.dippd.rockbox.sdk.ScreenScope
import app.dippd.rockbox.sdk.SetupScope
import app.dippd.rockbox.sdk.ShareHandler
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.SlotScope
import app.dippd.rockbox.sdk.SyncTask
import app.dippd.rockbox.sdk.TabArea
import app.dippd.rockbox.sdk.TaskContext
import app.dippd.rockbox.sdk.TaskResult
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.LinkRow
import app.dippd.rockbox.sdk.ui.SectionTitle
import app.dippd.rockbox.sdk.ui.SettingsHeader
import app.dippd.rockbox.sdk.ui.SwitchRow
import app.dippd.rockbox.sdk.ui.UrlImage
import app.dippd.rockbox.sdk.vector
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source

class QuarryBundle : PluginBundle {
    override fun plugins(): List<Plugin> = listOf(QuarryCorePlugin(), QuarryDownloadsPlugin(), QuarryDiscoveryPlugin(), QuarryTogetherPlugin(), QuarryToolsPlugin())
}

private fun args(vararg pairs: Pair<String, String?>) = JsonObject(pairs.mapNotNull { (k, v) -> v?.let { k to JsonPrimitive(it) } }.toMap())

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content

private val LINK = Regex("https?://\\S+")

class QuarryCorePlugin : Plugin {
    override val info = PluginInfo(
        id = "quarry",
        name = "Quarry",
        summary = "Connects to your Quarry server, next to Navidrome. The other Quarry plugins need this one.",
        version = "1.0",
        requires = setOf("navidrome"),
        usesNetwork = true,
    )

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        Quarry.core = QuarryCore(ctx)
        val core = Quarry.core
        registry.connectionType(object : ConnectionType {
            override val id = QuarryCore.TYPE
            override val label = "Quarry (with Navidrome)"
            override val summary = "Your Navidrome server plus Quarry: online search, downloads, discovery and library tools."
            override val icon = ctx.android.resources.vector(R.drawable.ic_quarry)

            @Composable
            override fun Setup(scope: SetupScope) = QuarrySetup(scope)

            override suspend fun onRemoved(connection: Connection) {
                runCatching { core.musicApi.logout() }
                ctx.connections.setSecrets(connection.id, emptyMap())
            }
        })
        registry.lyrics(object : LyricsProvider {
            override val id = "lrclib"
            override val label = "LRCLIB (through Quarry)"
            override val priority = 50
            override fun accepts(track: Track) = core.hasService && core.enabled(PhoneFeature.LYRICS)

            override suspend fun lyrics(track: Track): Lyrics? {
                val out = core.musicApi.lyrics(track.id.key, track.artistLine.ifBlank { null }, track.title, track.album?.name, track.durationMs?.let { (it / 1000).toInt() })
                if (!out.found) return null
                return Lrc.parse(out.synced ?: out.plain.orEmpty())
            }
        })
        registry.sync(object : SyncTask {
            override val id = "server"
            override val label = "Quarry server"
            override val summary = "Your account, server switches and libraries"

            override suspend fun run(ctx: TaskContext): TaskResult {
                if (!core.hasService) return TaskResult(false, "Not signed in to Quarry")
                core.refreshMe()
                return if (core.me.value != null) TaskResult(true, "Up to date") else TaskResult(false, "Couldn't reach Quarry")
            }
        })
        registry.slot(Slot.SettingsPage(id = "quarry", title = "Quarry", summary = "What this phone uses, search providers, server switches and tools") { scope -> QuarrySettings(core, scope) })
        registry.slot(Slot.Screen(id = "features", title = "Server features") { scope, _ -> ServerFeaturesScreen(onBack = { scope.back() }, onProviders = { scope.ui.open("providers") }) })
        registry.slot(Slot.Screen(id = "providers", title = "Search providers") { scope, _ -> ProvidersScreen(onBack = { scope.back() }) })
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun QuarrySettings(core: QuarryCore, scope: ScreenScope) {
        val connection by core.connection.collectAsStateWithLifecycle()
        val me by core.me.collectAsStateWithLifecycle()
        val features by core.features.collectAsStateWithLifecycle()
        val off by core.phone.off.collectAsStateWithLifecycle()
        val searchOff by core.phone.searchOff.collectAsStateWithLifecycle()
        val discoverySources by core.discoverySources.collectAsStateWithLifecycle()
        val discoveryOff by core.discoveryOff.collectAsStateWithLifecycle()
        var providers by remember { mutableStateOf<List<ProviderOut>?>(null) }
        LaunchedEffect(connection?.id) {
            if (connection == null || !core.hasService) return@LaunchedEffect
            core.refreshMe()
            providers = apiCall { core.musicApi.providers() }.getOrNull()
            core.loadDiscoverySources()
        }
        Scaffold(topBar = { TopAppBar(title = { Text("Quarry") }, navigationIcon = { BackButton({ scope.back() }) }) }) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
                if (connection == null || !core.hasService) {
                    Note("Not signed in. Add a “Quarry (with Navidrome)” connection in Settings › Connections.")
                    return@Column
                }
                Text("${me?.user?.username ?: ""} · ${core.url().orEmpty().substringAfter("://")}", modifier = Modifier.padding(16.dp))

                SettingsHeader("On this phone")
                Note("These change only this phone. Your other phones and everyone else on the server keep their own choices.")
                PhoneFeature.entries.forEach { feature ->
                    val server = feature.onServer(features)
                    SwitchRow(
                        feature.title,
                        server && feature !in off,
                        { core.phone.set(feature, it) },
                        when {
                            server -> feature.summary
                            core.isAdmin -> "Off on the server for everyone. Turn it on in Server features first."
                            else -> "Off on the server for everyone. Only an admin can turn it on."
                        },
                        enabled = server,
                    )
                }

                SettingsHeader("Search providers on this phone")
                val list = providers
                when {
                    features?.downloadsEnabled == false -> Note("Online search and downloads are off on the server.")
                    list == null -> Note("Loading…")
                    list.isEmpty() -> Note("The server has no search providers turned on.")
                    else -> {
                        Note("Where online search looks from this phone. Links you paste or share still work.")
                        list.forEach { p ->
                            providerNames[p.id] = p.name
                            SwitchRow(
                                p.name,
                                p.id !in searchOff,
                                { core.phone.setProvider(p.id, it) },
                                p.contacts.ifBlank { null }?.let { "Searches go to $it" } ?: p.description.ifBlank { null },
                            )
                        }
                    }
                }
                Note("To remove online search and the Downloads tab from this phone completely, turn off “Quarry downloads” in Settings › Plugins.")

                val sources = discoverySources.orEmpty()
                if (PhoneFeature.DISCOVERY.onServer(features) && PhoneFeature.DISCOVERY !in off && sources.size >= 2) {
                    SettingsHeader("Discovery sources on this phone")
                    sources.forEach { s ->
                        SwitchRow(s.name, s.id !in discoveryOff, { core.setDiscoverySource(s.id, it) }, discoveryKinds(s.discovers))
                    }
                }

                SettingsHeader("For everyone on the server")
                LinkRow(
                    "Server features",
                    if (core.isAdmin) "Downloads, providers, tag cleanup and lookups for everyone" else "What the server allows. Only admins can change these.",
                    Icons.Default.Tune,
                ) { scope.ui.open("features") }
                if (core.isAdmin) {
                    LinkRow("Search providers", "Which providers the server offers, and their settings", Icons.Default.Search) { scope.ui.open("providers") }
                }

                SettingsHeader("Tools")
                if (PhoneFeature.FIXES.onServer(features) && PhoneFeature.FIXES !in off) {
                    LinkRow("Fixes inbox", "Review suggested tag fixes", Icons.Default.AutoFixHigh) { scope.ui.openPlugin("quarry-tools", "fixes") }
                }
                LinkRow("Smart playlists", "Playlists that fill themselves from rules", Icons.Default.Tune) { scope.ui.openPlugin("quarry-tools", "smart-playlist") }
                if (PhoneFeature.TOGETHER !in off) {
                    LinkRow("Listen together", "Play in sync with friends", Icons.Default.Groups) { scope.ui.openPlugin("quarry-together", "together") }
                }
                if (core.isAdmin) {
                    LinkRow("People", "Accounts for family and friends, and their libraries", Icons.Default.Group) { scope.ui.openPlugin("quarry-tools", "people") }
                    LinkRow("Admin", "yt-dlp updates, cookies, AI, service keys", Icons.Default.AdminPanelSettings) { scope.ui.openPlugin("quarry-tools", "admin") }
                }
            }
        }
    }

    private fun discoveryKinds(kinds: List<String>): String? = kinds.mapNotNull {
        when (it) {
            "similar" -> "similar songs"
            "charts" -> "popular now"
            "releases" -> "new releases"
            else -> null
        }
    }.joinToString(", ").replaceFirstChar { it.uppercase() }.ifBlank { null }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

class QuarryDownloadsPlugin : Plugin {
    override val info = PluginInfo(
        id = "quarry-downloads",
        name = "Quarry downloads",
        summary = "Search YouTube, SoundCloud and other providers, and download to your library or this phone. Adds the Downloads tab and share-menu downloads.",
        version = "1.0",
        requires = setOf("quarry"),
        usesNetwork = true,
        outsideServices = listOf("YouTube", "YouTube Music", "SoundCloud", "Internet Archive (if on)"),
    )

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val core = Quarry.core
        ctx.scope.launch { notifyFinishedJobs(ctx, core) }
        registry.slot(Slot.NavEntry(id = "downloads", label = "Downloads", icon = Icons.Default.CloudDownload, screen = "downloads", order = 50))
        registry.slot(Slot.Screen(id = "downloads", title = "Downloads") { scope, _ ->
            Gate(core, scope) { DownloadsScreen(onOpenSuggestion = { scope.ui.openPlugin("quarry-tools", "fix", args("id" to it)) }) }
        })
        registry.slot(Slot.Screen(id = "search", title = "Search online") { scope, a ->
            Gate(core, scope) {
                remember(a) { app.dippd.rockbox.quarry.ui.InitialQuery.value = a.str("q").orEmpty(); 0 }
                SearchScreen(onDownload = { t -> openSheet(scope.ui, t) }, onBack = { scope.back() })
            }
        })
        registry.slot(Slot.Screen(id = "download", title = "Download") { scope, a -> DownloadScreen(core, scope, a) })
        registry.slot(Slot.Tab(id = "online", area = TabArea.SEARCH, label = "Online", order = 10) { scope -> OnlineSearchTab(core, scope) })
        registry.share(object : ShareHandler {
            override val id = "download"
            override val label = "Download with Quarry"
            override fun accepts(text: String) = core.hasService && LINK.containsMatchIn(text)
            override suspend fun handle(text: String, ui: HostUi) = ui.openPlugin("quarry-downloads", "download", args("share" to text))
        })
        registry.acquirer(object : Acquirer {
            override val id = "quarry"
            override val label = "Download with Quarry"
            override fun accepts(target: AcquireTarget) = core.hasService
            override suspend fun acquire(target: AcquireTarget, ui: HostUi) {
                when (target) {
                    is AcquireTarget.Link -> ui.openPlugin("quarry-downloads", "download", args("share" to target.url))
                    is AcquireTarget.Hit -> ui.openPlugin("quarry-downloads", "download", args("share" to (target.hit.url ?: target.hit.title)))
                }
            }
        })
        registry.slot(
            Slot.Action(
                id = "upload",
                label = "Upload to your server",
                icon = Icons.Default.CloudUpload,
                placements = setOf(Placement.SONG_MENU),
                appliesTo = { it.id.source == "local" && core.hasService && core.enabled(PhoneFeature.UPLOADS) },
            ) { scope, items -> upload(core, scope.ui, items.filterIsInstance<Track>()) },
        )
    }

    private fun openSheet(ui: HostUi, target: DownloadTarget) {
        when (target) {
            is DownloadTarget.FromResult -> ui.openPlugin("quarry-downloads", "download", args("result" to QJson.encodeToString(SearchResultOut.serializer(), target.result)))
            is DownloadTarget.FromLink -> ui.openPlugin("quarry-downloads", "download", args("link" to target.url, "title" to target.title, "playlist" to target.isPlaylist.toString()))
            is DownloadTarget.FromShare -> ui.openPlugin("quarry-downloads", "download", args("share" to target.text))
        }
    }

    @Composable
    private fun DownloadScreen(core: QuarryCore, scope: ScreenScope, a: JsonObject) {
        val target = remember(a) {
            when {
                a.str("result") != null -> DownloadTarget.FromResult(QJson.decodeFromString(SearchResultOut.serializer(), a.str("result")!!))
                a.str("link") != null -> DownloadTarget.FromLink(a.str("link")!!, a.str("title"), a.str("playlist") == "true")
                else -> DownloadTarget.FromShare(a.str("share").orEmpty())
            }
        }
        Box(Modifier.fillMaxSize()) {
            DownloadSheet(
                target = target,
                key = "download-${a.hashCode()}",
                onDismiss = { scope.back() },
                onQueued = { job ->
                    scope.ui.showMessage("Queued: ${job.title ?: "download"}" + if (job.target == "device") " (will be saved to this phone)" else "")
                    scope.back()
                },
            )
        }
    }

    @Composable
    private fun OnlineSearchTab(core: QuarryCore, scope: SlotScope) {
        val query by scope.searchQuery.collectAsStateWithLifecycle()
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!core.hasService) {
                Text("Sign in to Quarry in Settings › Connections to search online.")
                return@Column
            }
            Text("Search YouTube Music, YouTube, SoundCloud and other providers, then preview or download into your library.", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { scope.ui.openPlugin("quarry-downloads", "search", args("q" to query)) }) {
                Icon(Icons.Default.TravelExplore, null)
                Text(if (query.isBlank()) "Search online" else "Search online for “$query”", Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    private suspend fun upload(core: QuarryCore, ui: HostUi, tracks: List<Track>) {
        val library = core.me.value?.libraries.orEmpty().firstOrNull { it.writable }
        if (library == null) {
            ui.showMessage("You have no library on the server you can add songs to.")
            return
        }
        val resolver = core.ctx.android.contentResolver
        var ok = 0
        var lastError: String? = null
        for (t in tracks) {
            val uri = Uri.parse("content://media/external/audio/media/${t.id.key}")
            var name = "${t.title}.audio"
            var size = -1L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0) ?: name
                    size = if (c.isNull(1)) -1 else c.getLong(1)
                }
            }
            val type = resolver.getType(uri)?.toMediaTypeOrNull()
            val body = object : RequestBody() {
                override fun contentType() = type
                override fun contentLength() = size
                override fun writeTo(sink: BufferedSink) {
                    resolver.openInputStream(uri)!!.source().use { sink.writeAll(it) }
                }
            }
            apiCall { core.musicApi.upload(library.id.toString().toRequestBody(), MultipartBody.Part.createFormData("file", name, body)) }
                .onSuccess { ok++ }
                .onFailure { lastError = it.message }
        }
        ui.showMessage(if (lastError == null) "Uploaded $ok to ${library.name}" else "Uploaded $ok of ${tracks.size}: $lastError")
    }
}

private const val RECOMMENDED_ON_HOME = 6

class QuarryDiscoveryPlugin : Plugin {
    override val info = PluginInfo(
        id = "quarry-discovery",
        name = "Quarry discovery",
        summary = "Popular now, new releases from artists you follow, and online mixes of songs you don't have yet (when Discovery is on in Quarry).",
        version = "1.0",
        requires = setOf("quarry"),
        usesNetwork = true,
        outsideServices = listOf("YouTube Music"),
    )

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val core = Quarry.core
        registry.slot(Slot.HomeSection(id = "online", title = "From the web", order = 30) { scope -> DiscoveryHome(core, scope) })
        registry.slot(Slot.Screen(id = "online-mix", title = "Discover online") { scope, a ->
            Gate(core, scope) {
                OnlineMixScreen(
                    a.str("title") ?: "Discover online",
                    a.str("artist"),
                    a.str("song"),
                    onBack = { scope.back() },
                    onDownload = { r -> scope.ui.openPlugin("quarry-downloads", "download", args("result" to QJson.encodeToString(SearchResultOut.serializer(), r))) },
                )
            }
        })
        registry.slot(
            Slot.Action(
                id = "similar",
                label = "Find similar songs online",
                icon = Icons.Default.TravelExplore,
                placements = setOf(Placement.SONG_MENU),
                appliesTo = { core.hasService && core.enabled(PhoneFeature.DISCOVERY) && it is Track },
            ) { scope, items ->
                val t = items.filterIsInstance<Track>().firstOrNull() ?: return@Action
                scope.ui.open("online-mix", args("title" to "Like “${t.title}”", "artist" to t.artistLine, "song" to t.title))
            },
        )
    }

    private data class DiscoveryData(val charts: List<SearchResultOut>, val releases: List<SearchResultOut>)

    @Composable
    private fun DiscoveryHome(core: QuarryCore, scope: SlotScope) {
        val connection by core.connection.collectAsStateWithLifecycle()
        val discovery = core.rememberEnabled(PhoneFeature.DISCOVERY)
        if (connection == null || !discovery) return
        val off by core.discoveryOff.collectAsStateWithLifecycle()
        var data by remember { mutableStateOf<DiscoveryData?>(null) }
        var recommended by remember { mutableStateOf<List<SearchResultOut>?>(null) }
        LaunchedEffect(connection?.id, off) {
            data = coroutineScope {
                val charts = async {
                    runCatching {
                        core.cachedDiscovery("charts") {
                            val sources = core.discoverySourcesFor("charts")
                            if (sources?.isEmpty() == true) emptyList()
                            else core.musicApi.discoverCharts(java.util.Locale.getDefault().country.ifBlank { "ZZ" }, sources?.joinToString(",")).songs.take(20)
                        }
                    }.getOrDefault(emptyList())
                }
                val releases = async {
                    runCatching {
                        core.cachedDiscovery("releases") {
                            val names = core.ctx.history.favouriteArtists(15)
                            val sources = core.discoverySourcesFor("releases")
                            if (names.isEmpty() || sources?.isEmpty() == true) emptyList()
                            else core.musicApi.discoverNewReleases(names.joinToString(","), sources?.joinToString(",")).results.filter { it.inLibrary.isEmpty() }
                        }
                    }.getOrDefault(emptyList())
                }
                DiscoveryData(charts.await(), releases.await())
            }
        }
        LaunchedEffect(connection?.id, off) {
            recommended = null
            recommended = runCatching { core.recommendedSongs() }.getOrDefault(emptyList())
        }
        val open: (SearchResultOut) -> Unit = { r -> scope.ui.openPlugin("quarry-downloads", "download", args("result" to QJson.encodeToString(SearchResultOut.serializer(), r))) }
        Column {
            SectionTitle("From the web")
            DiscoverySourceChips(core, setOf("similar", "charts", "releases"))
            RecommendedSongs(recommended, onSeeAll = { scope.ui.open("online-mix", args("title" to "Recommended songs")) }, onPreview = { core.preview(it) }, onOpen = open)
            data?.let { d ->
                OnlineShelf("New releases from artists you play", d.releases, open)
                OnlineShelf("Popular now", d.charts, open)
            }
        }
    }

    @Composable
    private fun RecommendedSongs(
        songs: List<SearchResultOut>?,
        onSeeAll: () -> Unit,
        onPreview: (SearchResultOut) -> Unit,
        onOpen: (SearchResultOut) -> Unit,
    ) {
        if (songs != null && songs.isEmpty()) return
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Recommended songs", Modifier.weight(1f))
            if (!songs.isNullOrEmpty()) TextButton(onClick = onSeeAll, modifier = Modifier.padding(end = 8.dp)) { Text("See all") }
        }
        if (songs == null) {
            Text(
                "Finding songs like the ones you play\u2026",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            return
        }
        songs.take(RECOMMENDED_ON_HOME).forEach { r -> ResultRow(r, onPreview = { onPreview(r) }, onDownload = { onOpen(r) }) }
    }

    @Composable
    private fun OnlineShelf(title: String, items: List<SearchResultOut>, onClick: (SearchResultOut) -> Unit) {
        if (items.isEmpty()) return
        SectionTitle(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(items, key = { it.source + ":" + it.id }) { r ->
                Column(Modifier.width(150.dp).clickable { onClick(r) }.padding(4.dp)) {
                    UrlImage(r.thumbnail, modifier = Modifier.fillMaxWidth().aspectRatio(1f), size = 150.dp)
                    Text(r.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(
                        listOfNotNull(r.artists.joinToString(", ").ifBlank { null }, r.year?.toString(), if (r.inLibrary.isNotEmpty()) "in library" else null).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

class QuarryTogetherPlugin : Plugin {
    override val info = PluginInfo(
        id = "quarry-together",
        name = "Listen together",
        summary = "Rooms on your Quarry server: one person plays, everyone hears the same thing on their own phone.",
        version = "1.0",
        requires = setOf("quarry"),
        usesNetwork = true,
    )

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val core = Quarry.core
        registry.slot(Slot.Screen(id = "together", title = "Listen together") { scope, _ -> Gate(core, scope) { ListenTogetherScreen(onBack = { scope.back() }) } })
        registry.slot(
            Slot.Action(
                id = "together",
                label = "Listen together",
                icon = Icons.Default.Groups,
                placements = setOf(Placement.NOW_PLAYING),
                appliesTo = { core.hasService && core.enabled(PhoneFeature.TOGETHER) },
            ) { scope, _ -> scope.ui.open("together") },
        )
    }
}

class QuarryToolsPlugin : Plugin {
    override val info = PluginInfo(
        id = "quarry-tools",
        name = "Quarry library tools",
        summary = "Edit tags, the fixes inbox, smart playlists, deleting songs, and (for admins) people and server admin.",
        version = "1.0",
        requires = setOf("quarry"),
        usesNetwork = true,
    )

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val core = Quarry.core
        registry.slot(Slot.Screen(id = "fixes", title = "Fixes inbox") { scope, _ ->
            Gate(core, scope) { SuggestionsScreen(onOpen = { scope.ui.open("fix", args("id" to it)) }) }
        })
        registry.slot(Slot.Screen(id = "fix", title = "Fix") { scope, a -> Gate(core, scope) { SuggestionDetailScreen(a.str("id").orEmpty(), onBack = { scope.back() }) } })
        registry.slot(Slot.Screen(id = "smart-playlist", title = "Smart playlist") { scope, _ -> Gate(core, scope) { SmartPlaylistScreen(onBack = { scope.back() }) } })
        registry.slot(Slot.Screen(id = "people", title = "People") { scope, _ -> Gate(core, scope) { PeopleScreen(onBack = { scope.back() }) } })
        registry.slot(Slot.Screen(id = "admin", title = "Admin") { scope, _ -> Gate(core, scope) { AdminScreen(onSettings = { scope.back() }) } })
        registry.slot(Slot.Screen(id = "edit-tags", title = "Edit tags") { scope, a ->
            Gate(core, scope) { TagEditorScreen(SongRef(a.str("id").orEmpty(), a.str("title").orEmpty()), onClose = { scope.back() }) }
        })
        registry.slot(Slot.Screen(id = "delete", title = "Delete") { scope, a -> DeleteScreen(core, scope, a.str("id").orEmpty(), a.str("title").orEmpty()) })
        val isNavidrome: (app.dippd.rockbox.sdk.Item) -> Boolean = { it is Track && it.id.source == "navidrome" && it.id.connection == core.navidromeConnectionId() && core.hasService }
        registry.slot(
            Slot.Action(id = "edit-tags", label = "Edit tags", icon = Icons.Default.Edit, placements = setOf(Placement.SONG_MENU), appliesTo = isNavidrome) { scope, items ->
                val t = items.first()
                scope.ui.open("edit-tags", args("id" to t.id.key, "title" to t.title))
            },
        )
        registry.slot(
            Slot.Action(
                id = "suggest",
                label = "Suggest fixes",
                icon = Icons.Default.AutoFixHigh,
                placements = setOf(Placement.SONG_MENU),
                appliesTo = { isNavidrome(it) && core.enabled(PhoneFeature.FIXES) },
            ) { scope, items ->
                val t = items.first()
                scope.ui.showMessage("Looking for fixes…")
                apiCall { core.musicApi.suggestFixes(t.id.key) }
                    .onSuccess { scope.ui.open("fix", args("id" to it.id)) }
                    .onFailure { e -> scope.ui.showMessage(if ((e as? ApiException)?.code == "nothing_to_fix") "No fixes found for “${t.title}”" else e.message ?: "Failed") }
            },
        )
        registry.slot(
            Slot.Action(id = "delete", label = "Delete from the server", icon = Icons.Default.Delete, placements = setOf(Placement.SONG_MENU), appliesTo = isNavidrome) { scope, items ->
                val t = items.first()
                scope.ui.open("delete", args("id" to t.id.key, "title" to t.title))
            },
        )
    }

    @Composable
    private fun DeleteScreen(core: QuarryCore, scope: ScreenScope, id: String, title: String) {
        val coroutines = rememberCoroutineScope()
        Box(Modifier.fillMaxSize()) {
            AlertDialog(
                onDismissRequest = { scope.back() },
                title = { Text("Delete “$title”?") },
                text = { Text("The file is deleted from the server for everyone.") },
                confirmButton = {
                    TextButton(onClick = {
                        coroutines.launch {
                            apiCall { core.musicApi.deleteSong(id) }
                                .onSuccess { scope.ui.showMessage("Deleted “$title”") }
                                .onFailure { scope.ui.showMessage(it.message ?: "Delete failed") }
                            scope.back()
                        }
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { scope.back() }) { Text("Cancel") } },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Gate(core: QuarryCore, scope: ScreenScope, content: @Composable () -> Unit) {
    val connection by core.connection.collectAsStateWithLifecycle()
    if (connection != null && core.hasService) {
        content()
        return
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Quarry") }, navigationIcon = { BackButton({ scope.back() }) }) }) { padding ->
        Text(
            "Sign in to Quarry first: Settings › Connections › “Quarry (with Navidrome)”.",
            modifier = Modifier.padding(padding).padding(16.dp),
        )
    }
}

private suspend fun notifyFinishedJobs(ctx: PluginContext, core: QuarryCore) {
    core.events.events.collect { event ->
        val job = (event as? ServerEvent.Job)?.job ?: return@collect
        if (job.parentId != null || ctx.ui.appVisible) return@collect
        when (job.status) {
            "done" -> ctx.ui.notify("server-download", "Added to your library", job.title ?: "Download finished")
            "failed" -> ctx.ui.notify("server-download", "Download failed", job.title ?: job.error ?: "")
        }
    }
}
