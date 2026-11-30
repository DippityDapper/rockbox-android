package app.dippd.rockbox.quarry

import android.content.ContentResolver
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.api.ApiException
import app.dippd.rockbox.quarry.api.LocalFileException
import app.dippd.rockbox.quarry.api.ProviderOut
import app.dippd.rockbox.quarry.api.QJson
import app.dippd.rockbox.quarry.api.SearchResultOut
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.data.Recommendations
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.ui.AdminScreen
import app.dippd.rockbox.quarry.ui.DOWNLOADS_OFF
import app.dippd.rockbox.quarry.ui.DiscoverySourceChips
import app.dippd.rockbox.quarry.ui.DownloadSheet
import app.dippd.rockbox.quarry.ui.DownloadTarget
import app.dippd.rockbox.quarry.ui.DownloadsScreen
import app.dippd.rockbox.quarry.ui.InitialQuery
import app.dippd.rockbox.quarry.ui.ListenTogetherScreen
import app.dippd.rockbox.quarry.ui.LoadNote
import app.dippd.rockbox.quarry.ui.Note
import app.dippd.rockbox.quarry.ui.OnlineAlbumScreen
import app.dippd.rockbox.quarry.ui.OnlineMixScreen
import app.dippd.rockbox.quarry.ui.PeopleScreen
import app.dippd.rockbox.quarry.ui.ProvidersScreen
import app.dippd.rockbox.quarry.ui.QuarryErrorBox
import app.dippd.rockbox.quarry.ui.QuarrySetup
import app.dippd.rockbox.quarry.ui.ResultRow
import app.dippd.rockbox.quarry.ui.SIGN_IN_EXPIRED
import app.dippd.rockbox.quarry.ui.SIGN_IN_HINT
import app.dippd.rockbox.quarry.ui.SearchScreen
import app.dippd.rockbox.quarry.ui.ServerFeaturesScreen
import app.dippd.rockbox.quarry.ui.SignInExpiredRow
import app.dippd.rockbox.quarry.ui.SmartPlaylistScreen
import app.dippd.rockbox.quarry.ui.SongRef
import app.dippd.rockbox.quarry.ui.SuggestionDetailScreen
import app.dippd.rockbox.quarry.ui.SuggestionsScreen
import app.dippd.rockbox.quarry.ui.TagEditorScreen
import app.dippd.rockbox.quarry.ui.providerNames
import app.dippd.rockbox.sdk.AcquireTarget
import app.dippd.rockbox.sdk.Acquirer
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.ConnectionDraft
import app.dippd.rockbox.sdk.ConnectionType
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.Lrc
import app.dippd.rockbox.sdk.Lyrics
import app.dippd.rockbox.sdk.LyricsProvider
import app.dippd.rockbox.sdk.Notice
import app.dippd.rockbox.sdk.NoticeAction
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
import app.dippd.rockbox.sdk.ui.songCount
import app.dippd.rockbox.sdk.vector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import java.util.Locale

class QuarryBundle : PluginBundle {
    override fun plugins(): List<Plugin> = listOf(QuarryCorePlugin(), QuarryDownloadsPlugin(), QuarryDiscoveryPlugin(), QuarryTogetherPlugin(), QuarryToolsPlugin())
}

private fun args(vararg pairs: Pair<String, String?>) = JsonObject(pairs.mapNotNull { (k, v) -> v?.let { k to JsonPrimitive(it) } }.toMap())

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content

private val LINK = Regex("https?://\\S+")

private const val UPLOAD_KEY = "upload"

private fun QuarryCore.downloadsAllowed(): Boolean = features.value?.downloadsEnabled != false

private fun HostUi.openSignIn() = openPlugin(QuarryCore.CORE, "sign-in")

class QuarryCorePlugin : Plugin {
    override val info = PluginInfo(
        id = QuarryCore.CORE,
        name = "Quarry",
        summary = "Connects to your Quarry server. The other Quarry plugins need it.",
        version = "1.0",
        requires = setOf("navidrome"),
        usesNetwork = true,
    )

    private var core: QuarryCore? = null

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val core = QuarryCore(ctx).also { this.core = it }
        Quarry.core = core
        registry.connectionType(object : ConnectionType {
            override val id = QuarryCore.TYPE
            override val label = "Quarry (with Navidrome)"
            override val summary = "Navidrome plus online search, downloads and discovery."
            override val icon = ctx.android.resources.vector(R.drawable.ic_quarry)

            @Composable
            override fun Setup(scope: SetupScope) = QuarrySetup(scope)

            override suspend fun onRemoved(connection: Connection) = core.logout(connection)
        })
        registry.notices(core.sessionExpired.map { expired ->
            if (expired) listOf(Notice("signin", "Quarry sign-in expired.", NoticeAction.Open("sign-in", "Sign in again"), urgent = true)) else emptyList()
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
            override val summary = "Account and server settings"

            override suspend fun run(ctx: TaskContext): TaskResult {
                if (!core.hasService) return TaskResult(false, if (core.connection.value == null) "Not signed in" else SIGN_IN_EXPIRED)
                return core.refreshMe().fold({ TaskResult(true, "Up to date") }, { TaskResult(false, it.userMessage) })
            }
        })
        registry.slot(Slot.SettingsPage(id = "quarry", title = "Quarry", summary = "Features, sources and tools") { scope -> QuarrySettings(core, scope) })
        registry.slot(Slot.Screen(id = "features", title = "Server features") { scope, _ -> ServerFeaturesScreen(onBack = { scope.back() }, onProviders = { scope.ui.open("providers") }) })
        registry.slot(Slot.Screen(id = "providers", title = "Search providers") { scope, _ -> ProvidersScreen(onBack = { scope.back() }) })
        registry.slot(Slot.Screen(id = "sign-in", title = "Sign in to Quarry") { scope, _ -> SignInScreen(core, ctx, scope) })
    }

    override fun onDestroy() {
        core?.close()
        core = null
    }

    @Composable
    private fun SignInScreen(core: QuarryCore, ctx: PluginContext, scope: ScreenScope) {
        val current = remember { core.connection.value }
        val setup = remember(current) {
            object : SetupScope {
                override val ui: HostUi = scope.ui
                override val existing: Connection? = current
                override suspend fun save(draft: ConnectionDraft): Connection = ctx.connections.save(QuarryCore.TYPE, draft)
                override fun done() = scope.back()
                override fun cancel() = scope.back()
            }
        }
        QuarrySetup(setup)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun QuarrySettings(core: QuarryCore, scope: ScreenScope) {
        val connection by core.connection.collectAsStateWithLifecycle()
        val signedIn by core.signedIn.collectAsStateWithLifecycle()
        val me by core.me.collectAsStateWithLifecycle()
        val features by core.features.collectAsStateWithLifecycle()
        val meFailed by core.meFailed.collectAsStateWithLifecycle()
        val off by core.phone.off.collectAsStateWithLifecycle()
        val sourcesOff by core.phone.sourcesOff.collectAsStateWithLifecycle()
        val discoverySources by core.discoverySources.collectAsStateWithLifecycle()
        val plugins by core.plugins.collectAsStateWithLifecycle()
        var providers by remember { mutableStateOf<List<ProviderOut>?>(null) }
        var providersFailed by remember { mutableStateOf(false) }
        var attempt by remember { mutableIntStateOf(0) }
        LaunchedEffect(connection?.id, signedIn, attempt) {
            if (connection == null || !signedIn) return@LaunchedEffect
            providersFailed = false
            core.refreshMe()
            apiCall { core.musicApi.providers() }
                .onSuccess { providers = it }
                .onFailure { providersFailed = true }
            if (PhoneFeature.DISCOVERY.onServer(core.features.value)) core.loadDiscoverySources()
        }
        Scaffold(topBar = { TopAppBar(title = { Text("Quarry") }, navigationIcon = { BackButton({ scope.back() }) }) }) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
                if (connection == null) {
                    Note(SIGN_IN_HINT)
                    return@Column
                }
                if (!signedIn) {
                    SignInExpiredRow { scope.ui.open("sign-in") }
                    return@Column
                }
                Text(
                    listOfNotNull(me?.user?.username, core.url()?.substringAfter("://")).joinToString(" · "),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(16.dp),
                )

                SettingsHeader("On this phone")
                Note("Only affects this phone.")
                if (features == null) {
                    LoadNote(failed = meFailed) { attempt++ }
                } else {
                    PhoneFeature.entries.forEach { feature ->
                        val server = feature.onServer(features)
                        SwitchRow(
                            feature.title,
                            server && feature !in off,
                            { core.phone.set(feature, it) },
                            when {
                                server -> feature.summary
                                core.isAdmin -> "Off on the server. Turn it on in Server features."
                                else -> "Off on the server. Ask an admin."
                            },
                            enabled = server,
                        )
                    }
                }

                SettingsHeader("Sources on this phone")
                val searching = features?.downloadsEnabled != false
                val discovering = PhoneFeature.DISCOVERY.onServer(features) && PhoneFeature.DISCOVERY !in off
                val sources = phoneSources(providers.takeIf { searching }, discoverySources.takeIf { discovering })
                when {
                    providers == null && searching -> LoadNote(failed = providersFailed, failedText = "Couldn't load the sources.") { attempt++ }
                    sources.isEmpty() -> Note("No sources are on.")
                    else -> {
                        Note("Sources turned off here aren't used for search or recommendations. Shared links still work.")
                        sources.forEach { source ->
                            providerNames[source.id] = source.name
                            SwitchRow(source.name, source.id !in sourcesOff, { core.phone.setSource(source.id, it) }, source.summary)
                        }
                    }
                }
                Note("To hide online search and Downloads, turn off Quarry downloads in Settings › Plugins.")

                SettingsHeader("For everyone on the server")
                LinkRow(
                    "Server features",
                    if (core.isAdmin) "What the server allows" else "What the server allows. Admins only.",
                    Icons.Default.Tune,
                ) { scope.ui.open("features") }
                if (core.isAdmin) {
                    LinkRow("Search providers", "Providers and their settings", Icons.Default.Search) { scope.ui.open("providers") }
                }

                val tools = QuarryCore.TOOLS in plugins
                val together = QuarryCore.TOGETHER in plugins && PhoneFeature.TOGETHER !in off
                if (tools || together) SettingsHeader("Tools")
                if (tools && PhoneFeature.FIXES.onServer(features) && PhoneFeature.FIXES !in off) {
                    LinkRow("Fixes", "Review suggested tag fixes", Icons.Default.AutoFixHigh) { scope.ui.openPlugin(QuarryCore.TOOLS, "fixes") }
                }
                if (tools) {
                    LinkRow("Smart playlists", "Playlists built from rules", Icons.Default.Tune) { scope.ui.openPlugin(QuarryCore.TOOLS, "smart-playlist") }
                }
                if (together) {
                    LinkRow("Listen together", "Listen in sync with friends", Icons.Default.Groups) { scope.ui.openPlugin(QuarryCore.TOGETHER, "together") }
                }
                if (tools && core.isAdmin) {
                    LinkRow("People", "Accounts and libraries", Icons.Default.Group) { scope.ui.openPlugin(QuarryCore.TOOLS, "people") }
                    LinkRow("Admin", "yt-dlp, cookies, AI and service keys", Icons.Default.AdminPanelSettings) { scope.ui.openPlugin(QuarryCore.TOOLS, "admin") }
                }
            }
        }
    }
}

class QuarryDownloadsPlugin : Plugin {
    override val info = PluginInfo(
        id = QuarryCore.DOWNLOADS,
        name = "Quarry downloads",
        summary = "Search YouTube, SoundCloud and more. Download to your library or this phone.",
        version = "1.0",
        requires = setOf(QuarryCore.CORE),
        usesNetwork = true,
        outsideServices = listOf("YouTube", "YouTube Music", "SoundCloud", "Internet Archive (if on)"),
    )

    private var core: QuarryCore? = null

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val core = Quarry.core.also { this.core = it }
        core.pluginOn(info.id, true)
        ctx.scope.launch { notifyFinishedJobs(ctx, core) }
        registry.slot(Slot.NavEntry(id = "downloads", label = "Downloads", icon = Icons.Default.CloudDownload, screen = "downloads", order = 50))
        registry.slot(Slot.Screen(id = "downloads", title = "Downloads") { scope, _ ->
            Gate(core, scope, "Downloads") {
                val plugins by core.plugins.collectAsStateWithLifecycle()
                DownloadsScreen(
                    onOpenSuggestion = if (QuarryCore.TOOLS in plugins) { id -> scope.ui.openPlugin(QuarryCore.TOOLS, "fix", args("id" to id)) } else null,
                )
            }
        })
        registry.slot(Slot.Screen(id = "search", title = "Search online") { scope, a ->
            Gate(core, scope, "Search online") {
                remember(a) { InitialQuery.value = a.str("q").orEmpty(); 0 }
                SearchScreen(onDownload = { t -> openSheet(scope.ui, t) }, onBack = { scope.back() })
            }
        })
        registry.slot(Slot.Screen(id = "download", title = "Download") { scope, a -> DownloadScreen(scope, a) })
        registry.slot(Slot.Tab(id = "online", area = TabArea.SEARCH, label = "Online", order = 10) { scope -> OnlineSearchTab(core, scope) })
        registry.share(object : ShareHandler {
            override val id = "download"
            override val label = "Download with Quarry"
            override fun accepts(text: String) = core.hasService && core.downloadsAllowed() && LINK.containsMatchIn(text)
            override suspend fun handle(text: String, ui: HostUi) = ui.openPlugin(QuarryCore.DOWNLOADS, "download", args("share" to text))
        })
        registry.acquirer(object : Acquirer {
            override val id = "quarry"
            override val label = "Download with Quarry"
            override fun accepts(target: AcquireTarget) = core.hasService && core.downloadsAllowed()
            override suspend fun acquire(target: AcquireTarget, ui: HostUi) {
                when (target) {
                    is AcquireTarget.Link -> ui.openPlugin(QuarryCore.DOWNLOADS, "download", args("share" to target.url))
                    is AcquireTarget.Hit -> ui.openPlugin(QuarryCore.DOWNLOADS, "download", args("share" to (target.hit.url ?: target.hit.title)))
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
            ) { _, items -> startUpload(core, ctx, items.filterIsInstance<Track>()) },
        )
    }

    override fun onDestroy() {
        core?.pluginOn(info.id, false)
        core = null
    }

    private fun openSheet(ui: HostUi, target: DownloadTarget) {
        when (target) {
            is DownloadTarget.FromResult -> ui.openPlugin(QuarryCore.DOWNLOADS, "download", args("result" to QJson.encodeToString(SearchResultOut.serializer(), target.result)))
            is DownloadTarget.FromLink -> ui.openPlugin(QuarryCore.DOWNLOADS, "download", args("link" to target.url, "title" to target.title, "playlist" to target.isPlaylist.toString()))
            is DownloadTarget.FromShare -> ui.openPlugin(QuarryCore.DOWNLOADS, "download", args("share" to target.text))
        }
    }

    @Composable
    private fun DownloadScreen(scope: ScreenScope, a: JsonObject) {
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
                    scope.ui.showMessage("Queued: ${job.title ?: "download"}" + if (job.target == "device") " (for this phone)" else "")
                    scope.back()
                },
            )
        }
    }

    @Composable
    private fun OnlineSearchTab(core: QuarryCore, scope: SlotScope) {
        val query by scope.searchQuery.collectAsStateWithLifecycle()
        val connection by core.connection.collectAsStateWithLifecycle()
        val signedIn by core.signedIn.collectAsStateWithLifecycle()
        val features by core.features.collectAsStateWithLifecycle()
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (connection == null) {
                Text(SIGN_IN_HINT)
                return@Column
            }
            if (!signedIn) {
                SignInExpiredRow { scope.ui.openSignIn() }
                return@Column
            }
            Text(
                if (features?.downloadsEnabled == false) "$DOWNLOADS_OFF You can still search and preview."
                else "Search YouTube, SoundCloud and more, then preview or download.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = { scope.ui.openPlugin(QuarryCore.DOWNLOADS, "search", args("q" to query)) }) {
                Icon(Icons.Default.TravelExplore, null)
                Text(if (query.isBlank()) "Search online" else "Search online for “$query”", Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun startUpload(core: QuarryCore, ctx: PluginContext, tracks: List<Track>) {
    if (tracks.isEmpty()) return
    ctx.ui.showMessage(if (tracks.size == 1) "Uploading “${tracks[0].title}”…" else "Uploading ${songCount(tracks.size)}…")
    ctx.scope.launch(Dispatchers.IO) { upload(core, ctx.ui, tracks) }
}

private suspend fun upload(core: QuarryCore, ui: HostUi, tracks: List<Track>) {
    val refreshed = if (core.me.value == null) core.refreshMe() else Result.success(Unit)
    val me = core.me.value
    if (me == null) {
        ui.showMessage(refreshed.exceptionOrNull()?.userMessage ?: "Couldn't load your libraries.")
        return
    }
    val library = me.libraries.firstOrNull { it.writable }
    if (library == null) {
        ui.showMessage("No server library you can add songs to.")
        return
    }
    val resolver = core.ctx.android.contentResolver
    var ok = 0
    var lastError: String? = null
    tracks.forEachIndexed { i, t ->
        ui.notify(UPLOAD_KEY, "Uploading to ${library.name}", "${i + 1} of ${tracks.size}: ${t.title}", i * 100 / tracks.size)
        apiCall { core.musicApi.upload(library.id.toString().toRequestBody(), audioPart(resolver, t)) }
            .onSuccess { ok++ }
            .onFailure { lastError = it.userMessage }
    }
    ui.cancelNotification(UPLOAD_KEY)
    if (ok > 0) core.songsChanged()
    val error = lastError
    val text = if (error == null) "Uploaded ${songCount(ok)} to ${library.name}" else "Uploaded $ok of ${tracks.size}. $error"
    if (ui.appVisible) ui.showMessage(text) else ui.notify(UPLOAD_KEY, if (error == null) "Upload finished" else "Upload didn't finish", text)
}

private fun unreadable(t: Track) = "Can't read “${t.title}” on this phone."

private fun audioPart(resolver: ContentResolver, t: Track): MultipartBody.Part {
    val uri = Uri.parse("content://media/external/audio/media/${t.id.key}")
    var name = "${t.title}.audio"
    var size = -1L
    try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                name = c.getString(0) ?: name
                size = if (c.isNull(1)) -1 else c.getLong(1)
            }
        }
        (resolver.openInputStream(uri) ?: throw LocalFileException(unreadable(t))).close()
    } catch (e: LocalFileException) {
        throw e
    } catch (e: Exception) {
        throw LocalFileException(unreadable(t), e)
    }
    val type = resolver.getType(uri)?.toMediaTypeOrNull()
    val body = object : RequestBody() {
        override fun contentType() = type
        override fun contentLength() = size
        override fun writeTo(sink: BufferedSink) {
            val input = try {
                resolver.openInputStream(uri)
            } catch (e: Exception) {
                throw LocalFileException(unreadable(t), e)
            } ?: throw LocalFileException(unreadable(t))
            input.source().use { sink.writeAll(it) }
        }
    }
    return MultipartBody.Part.createFormData("file", name, body)
}


class QuarryDiscoveryPlugin : Plugin {
    override val info = PluginInfo(
        id = QuarryCore.DISCOVERY,
        name = "Quarry discovery",
        summary = "Popular songs, new releases and mixes of music you don't have yet.",
        version = "1.0",
        requires = setOf(QuarryCore.CORE),
        usesNetwork = true,
        outsideServices = listOf("YouTube Music"),
    )

    private var core: QuarryCore? = null

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val core = Quarry.core.also { this.core = it }
        core.pluginOn(info.id, true)
        registry.slot(Slot.NavEntry(id = "discover", label = "Discover", icon = Icons.Default.Explore, screen = "discover", order = 40))
        registry.slot(Slot.Screen(id = "discover", title = "Discover") { scope, _ -> Gate(core, scope, "Discover") { DiscoverScreen(core, scope.ui) } })
        registry.slot(Slot.Screen(id = "online-mix", title = "Discover online") { scope, a ->
            Gate(core, scope) {
                val open = rememberDownloadOpener(core, scope.ui)
                OnlineMixScreen(
                    a.str("title") ?: "Discover online",
                    a.str("artist"),
                    a.str("song"),
                    onBack = { scope.back() },
                    onDownload = open,
                )
            }
        })
        registry.slot(Slot.Screen(id = "online-album", title = "Album") { scope, a ->
            Gate(core, scope) {
                val open = rememberDownloadOpener(core, scope.ui)
                val json = a.str("result")
                val album = remember(json) { json?.let { runCatching { QJson.decodeFromString(SearchResultOut.serializer(), it) }.getOrNull() } }
                if (album == null) {
                    QuarryErrorBox("Couldn't open this album.")
                    return@Gate
                }
                OnlineAlbumScreen(album, onBack = { scope.back() }, onDownload = open)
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

    override fun onDestroy() {
        core?.pluginOn(info.id, false)
        core = null
    }

    @Composable
    private fun rememberDownloadOpener(core: QuarryCore, ui: HostUi): ((SearchResultOut) -> Unit)? {
        val plugins by core.plugins.collectAsStateWithLifecycle()
        val features by core.features.collectAsStateWithLifecycle()
        if (QuarryCore.DOWNLOADS !in plugins || features?.downloadsEnabled == false) return null
        return { r -> ui.openPlugin(QuarryCore.DOWNLOADS, "download", args("result" to QJson.encodeToString(SearchResultOut.serializer(), r))) }
    }

    private data class DiscoveryData(val charts: List<SearchResultOut>, val releases: List<SearchResultOut>)

    private class Feed {
        var key by mutableStateOf<String?>(null)
        var data by mutableStateOf<DiscoveryData?>(null)
        var dataError by mutableStateOf<String?>(null)
        var recommended by mutableStateOf<List<SearchResultOut>?>(null)
        var recommendedError by mutableStateOf<String?>(null)
        var picking by mutableStateOf(false)
        val complete: Boolean get() = data != null && recommended != null
    }

    private val feed = Feed()

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun DiscoverScreen(core: QuarryCore, ui: HostUi) {
        val discovery = core.rememberEnabled(PhoneFeature.DISCOVERY)
        var attempt by rememberSaveable { mutableIntStateOf(0) }
        val refresh: () -> Unit = {
            core.nextRecommendations()
            core.forgetDiscovery()
            attempt++
        }
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Discover") },
                    actions = { if (discovery) IconButton(onClick = refresh) { Icon(Icons.Default.Refresh, "Refresh") } },
                )
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                if (discovery) DiscoverFeed(core, ui, attempt, refresh) else DiscoveryOff(core)
            }
        }
    }

    @Composable
    private fun DiscoveryOff(core: QuarryCore) {
        val features by core.features.collectAsStateWithLifecycle()
        val meFailed by core.meFailed.collectAsStateWithLifecycle()
        var attempt by remember { mutableIntStateOf(0) }
        val loaded = features
        if (loaded == null) {
            LaunchedEffect(attempt) { core.refreshMe() }
            LoadNote(failed = meFailed) { attempt++ }
            return
        }
        val onServer = PhoneFeature.DISCOVERY.onServer(loaded)
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(if (onServer) "Discovery is off on this phone." else "Discovery is off on your server.", textAlign = TextAlign.Center)
            if (onServer) TextButton(onClick = { core.phone.set(PhoneFeature.DISCOVERY, true) }) { Text("Turn on") }
        }
    }

    @Composable
    private fun DiscoverFeed(core: QuarryCore, ui: HostUi, attempt: Int, onRetry: () -> Unit) {
        val connection by core.connection.collectAsStateWithLifecycle()
        val sourcesOff by core.phone.sourcesOff.collectAsStateWithLifecycle()
        val chipsOff by core.phone.chipsOff.collectAsStateWithLifecycle()
        val off = sourcesOff + chipsOff
        val key = listOf(connection?.id.orEmpty(), off.sorted().joinToString(","), attempt.toString()).joinToString("|")
        LaunchedEffect(key) {
            if (feed.key == key && feed.complete) return@LaunchedEffect
            if (feed.key != key) {
                feed.recommended = null
                feed.recommendedError = null
            }
            feed.key = key
            launch {
                val country = Locale.getDefault().country.ifBlank { "ZZ" }
                val charts = async { apiCall { core.popularNow(country) } }
                val releases = async { apiCall { core.newReleases() } }
                val c = charts.await()
                val r = releases.await()
                feed.dataError = if (c.isFailure && r.isFailure) c.exceptionOrNull()?.userMessage else null
                feed.data = DiscoveryData(c.getOrDefault(emptyList()), r.getOrDefault(emptyList()))
            }
            launch {
                val result = apiCall { core.recommendedSongs() }
                feed.recommendedError = result.exceptionOrNull()?.userMessage
                feed.recommended = result.getOrDefault(emptyList())
            }
        }
        val data = feed.data
        val dataError = feed.dataError
        val recommended = feed.recommended
        val recommendedError = feed.recommendedError
        val open = rememberDownloadOpener(core, ui)
        val preview: (SearchResultOut) -> Unit = { r -> core.preview(r) }
        val openAlbum: (SearchResultOut) -> Unit = { r -> ui.open("online-album", args("result" to QJson.encodeToString(SearchResultOut.serializer(), r))) }
        val scope = rememberCoroutineScope()
        val newPicks: () -> Unit = {
            if (!feed.picking) {
                feed.picking = true
                scope.launch {
                    try {
                        apiCall { core.newRecommendations() }
                            .onSuccess {
                                feed.recommended = it
                                feed.recommendedError = null
                            }
                            .onFailure { ui.showMessage(it.userMessage) }
                    } finally {
                        feed.picking = false
                    }
                }
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            DiscoverySourceChips(core, setOf("similar", "charts", "releases"))
            val failed = dataError ?: recommendedError
            if (dataError != null && recommendedError != null && failed != null) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Couldn't load music from the web. $failed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetry) { Text("Try again", maxLines = 1) }
                }
                return@Column
            }
            RecommendedSongs(
                recommended,
                picking = feed.picking,
                onNewPicks = newPicks,
                onSeeAll = { ui.open("online-mix", args("title" to "Recommended songs")) },
                onPreview = preview,
                onOpen = open,
            )
            data?.let { d ->
                OnlineShelf("New releases from artists you play", d.releases, preview, openAlbum, open)
                OnlineShelf("Popular now", d.charts, preview, openAlbum, open)
                if (recommended?.isEmpty() == true && d.releases.isEmpty() && d.charts.isEmpty()) {
                    Note("Nothing here yet. Play and like a few songs, or turn on another source above.", Modifier.padding(16.dp))
                }
            }
        }
    }

    @Composable
    private fun RecommendedSongs(
        songs: List<SearchResultOut>?,
        picking: Boolean,
        onNewPicks: () -> Unit,
        onSeeAll: () -> Unit,
        onPreview: (SearchResultOut) -> Unit,
        onOpen: ((SearchResultOut) -> Unit)?,
    ) {
        if (songs != null && songs.isEmpty() && !picking) return
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Recommended songs", Modifier.weight(1f))
            if (songs != null) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (picking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = onNewPicks) { Icon(Icons.Default.Refresh, "New recommendations") }
                }
            }
            if (!songs.isNullOrEmpty()) TextButton(onClick = onSeeAll, modifier = Modifier.padding(end = 8.dp)) { Text("See all") }
        }
        if (songs == null) {
            Text(
                "Finding recommendations…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            return
        }
        songs.take(Recommendations.ON_SCREEN).forEach { r -> ResultRow(r, onPreview = { onPreview(r) }, onDownload = onOpen?.let { o -> { o(r) } }) }
    }

    @Composable
    private fun OnlineShelf(
        title: String,
        items: List<SearchResultOut>,
        onPreview: (SearchResultOut) -> Unit,
        onAlbum: (SearchResultOut) -> Unit,
        onDownload: ((SearchResultOut) -> Unit)?,
    ) {
        if (items.isEmpty()) return
        SectionTitle(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(items, key = { it.source + ":" + it.id }) { r ->
                val album = r.isCollection
                val tile = Modifier.width(150.dp).clickable(onClickLabel = if (album) "Open" else "Preview") { if (album) onAlbum(r) else onPreview(r) }
                Column(tile.padding(4.dp)) {
                    Box {
                        UrlImage(r.thumbnail, modifier = Modifier.fillMaxWidth().aspectRatio(1f), size = 150.dp)
                        if (!album && onDownload != null && r.unplayable == null) {
                            FilledTonalIconButton(onClick = { onDownload(r) }, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(36.dp)) {
                                Icon(Icons.Default.Download, "Download", Modifier.size(20.dp))
                            }
                        }
                    }
                    Text(r.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(
                        listOfNotNull(r.artists.joinToString(", ").ifBlank { null }, r.year?.toString(), if (r.inLibrary.isNotEmpty()) "In library" else null).joinToString(" · "),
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
        id = QuarryCore.TOGETHER,
        name = "Listen together",
        summary = "Listen in sync with friends.",
        version = "1.0",
        requires = setOf(QuarryCore.CORE),
        usesNetwork = true,
    )

    private var core: QuarryCore? = null

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val core = Quarry.core.also { this.core = it }
        core.pluginOn(info.id, true)
        registry.slot(Slot.Screen(id = "together", title = "Listen together") { scope, _ -> Gate(core, scope, "Listen together") { ListenTogetherScreen(onBack = { scope.back() }) } })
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

    override fun onDestroy() {
        core?.leaveRoom()
        core?.pluginOn(info.id, false)
        core = null
    }
}

class QuarryToolsPlugin : Plugin {
    override val info = PluginInfo(
        id = QuarryCore.TOOLS,
        name = "Quarry library tools",
        summary = "Edit tags, fix suggestions, smart playlists and admin tools.",
        version = "1.0",
        requires = setOf(QuarryCore.CORE),
        usesNetwork = true,
    )

    private var core: QuarryCore? = null

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val core = Quarry.core.also { this.core = it }
        core.pluginOn(info.id, true)
        registry.slot(Slot.Screen(id = "fixes", title = "Fixes") { scope, _ ->
            Gate(core, scope, "Fixes") { SuggestionsScreen(onOpen = { scope.ui.open("fix", args("id" to it)) }, onBack = { scope.back() }) }
        })
        registry.slot(Slot.Screen(id = "fix", title = "Suggested fixes") { scope, a -> Gate(core, scope, "Suggested fixes") { SuggestionDetailScreen(a.str("id").orEmpty(), onBack = { scope.back() }) } })
        registry.slot(Slot.Screen(id = "smart-playlist", title = "Smart playlist") { scope, _ -> Gate(core, scope, "Smart playlist") { SmartPlaylistScreen(onBack = { scope.back() }) } })
        registry.slot(Slot.Screen(id = "people", title = "People") { scope, _ -> Gate(core, scope, "People") { PeopleScreen(onBack = { scope.back() }) } })
        registry.slot(Slot.Screen(id = "admin", title = "Admin") { scope, _ -> Gate(core, scope, "Admin") { AdminScreen(onBack = { scope.back() }) } })
        registry.slot(Slot.Screen(id = "edit-tags", title = "Edit tags") { scope, a ->
            Gate(core, scope, "Edit tags") { TagEditorScreen(SongRef(a.str("id").orEmpty(), a.str("title").orEmpty()), onClose = { scope.back() }) }
        })
        registry.slot(Slot.Screen(id = "delete", title = "Delete") { scope, a -> DeleteScreen(core, scope, a.str("id").orEmpty(), a.str("title").orEmpty()) })
        val isNavidrome: (Item) -> Boolean = { it is Track && it.id.source == "navidrome" && it.id.connection == core.navidromeConnectionId() && core.hasService }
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
                    .onFailure { e -> scope.ui.showMessage(if ((e as? ApiException)?.code == "nothing_to_fix") "No fixes found for “${t.title}”" else e.userMessage) }
            },
        )
        registry.slot(
            Slot.Action(id = "delete", label = "Delete from the server", icon = Icons.Default.Delete, placements = setOf(Placement.SONG_MENU), appliesTo = isNavidrome) { scope, items ->
                val t = items.first()
                scope.ui.open("delete", args("id" to t.id.key, "title" to t.title))
            },
        )
    }

    override fun onDestroy() {
        core?.pluginOn(info.id, false)
        core = null
    }

    @Composable
    private fun DeleteScreen(core: QuarryCore, scope: ScreenScope, id: String, title: String) {
        val coroutines = rememberCoroutineScope()
        Box(Modifier.fillMaxSize()) {
            AlertDialog(
                onDismissRequest = { scope.back() },
                title = { Text("Delete “$title”?", maxLines = 3, overflow = TextOverflow.Ellipsis) },
                text = { Text("The file is deleted from the server for everyone.") },
                confirmButton = {
                    TextButton(onClick = {
                        coroutines.launch {
                            apiCall { core.musicApi.deleteSong(id) }
                                .onSuccess {
                                    core.songsChanged(listOf(id))
                                    scope.ui.showMessage("Deleted “$title”")
                                }
                                .onFailure { scope.ui.showMessage(it.userMessage) }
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
private fun Gate(core: QuarryCore, scope: ScreenScope, title: String = "Quarry", content: @Composable () -> Unit) {
    val connection by core.connection.collectAsStateWithLifecycle()
    val signedIn by core.signedIn.collectAsStateWithLifecycle()
    if (connection != null && signedIn) {
        content()
        return
    }
    Scaffold(topBar = { TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { BackButton({ scope.back() }) }) }) { padding ->
        Column(Modifier.padding(padding)) {
            if (connection == null) Note(SIGN_IN_HINT) else SignInExpiredRow { scope.ui.openSignIn() }
        }
    }
}

private suspend fun notifyFinishedJobs(ctx: PluginContext, core: QuarryCore) {
    core.events.events.collect { event ->
        val job = (event as? ServerEvent.Job)?.job ?: return@collect
        if (job.parentId != null || ctx.ui.appVisible) return@collect
        when (job.status) {
            "done" -> if (job.target != "device") ctx.ui.notify("server-download", "Added to your library", job.title ?: "Download finished")
            "failed" -> ctx.ui.notify("server-download", "Download failed", job.title ?: job.error ?: "")
        }
    }
}
