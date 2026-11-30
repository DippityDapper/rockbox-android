package app.dippd.music

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import app.dippd.music.connections.ConnectionStore
import app.dippd.music.connections.PluginSecrets
import app.dippd.music.data.NetworkMonitor
import app.dippd.music.data.Notifications
import app.dippd.music.data.db.AppDatabase
import app.dippd.music.data.db.trackFromJson
import app.dippd.music.data.prefs.UserPrefs
import app.dippd.music.library.ArtworkProvider
import app.dippd.music.library.EmbeddedLyrics
import app.dippd.music.library.LibraryService
import app.dippd.music.library.IdMigration
import app.dippd.music.library.ListeningHistory
import app.dippd.music.library.LocalCollections
import app.dippd.music.library.LocalSource
import app.dippd.music.library.LyricsService
import app.dippd.music.library.TrackRefresher
import app.dippd.music.offline.KeepRules
import app.dippd.music.offline.OfflineManager
import app.dippd.music.player.EqualizerController
import app.dippd.music.player.MediaItems
import app.dippd.music.player.PlayReporter
import app.dippd.music.player.PlayerConnection
import app.dippd.music.player.PreviewRegistry
import app.dippd.music.player.SleepTimer
import app.dippd.music.player.StreamResolver
import app.dippd.music.plugins.BuiltInPlugins
import app.dippd.music.plugins.HostServices
import app.dippd.music.plugins.PluginHost
import app.dippd.music.sync.SyncService
import app.dippd.music.ui.home.DismissedNotices
import app.dippd.music.updates.UpdateManager
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.History
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.NetworkState
import app.dippd.rockbox.sdk.PlayRecord
import app.dippd.rockbox.sdk.PlayerControl
import app.dippd.rockbox.sdk.PreviewInfo
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class AppContainer(val app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val mediaClient: OkHttpClient = baseClient.newBuilder().readTimeout(30, TimeUnit.SECONDS).build()

    val downloadClient: OkHttpClient = baseClient.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()

    val prefs = UserPrefs(app, appScope)

    val db: AppDatabase = AppDatabase.create(app)

    val connections = ConnectionStore(app)

    val player = PlayerConnection(app, mainScope)

    val engine = MutableStateFlow<ExoPlayer?>(null)

    val equalizer = EqualizerController(app)

    val sleepTimer = SleepTimer(engine, mainScope)

    val previews = PreviewRegistry()

    val local = LocalSource(app)

    val offline = OfflineManager(app, db, prefs, appScope)

    val artworkAuthority = "${app.packageName}.art"

    fun artworkUri(art: Artwork, size: Int): Uri = ArtworkProvider.uri(artworkAuthority, art, size)

    lateinit var plugins: PluginHost
        private set

    private fun pluginsOrNull(): PluginHost? = if (::plugins.isInitialized) plugins else null

    val library = LibraryService(connections, { pluginsOrNull()?.sources().orEmpty() }, local)

    val trackRefresher = TrackRefresher(library, db)

    val listeningHistory = ListeningHistory(connections, library, db) { prefs.current }

    val network = NetworkMonitor(app, appScope) {
        if (library.activeSource() == null) return@NetworkMonitor true
        try {
            withTimeout(8_000) { library.ping() }
        } catch (e: IOException) {
            false
        } catch (e: TimeoutCancellationException) {
            false
        } catch (e: Exception) {
            true
        }
    }

    val isOffline: StateFlow<Boolean> = combine(prefs.prefs, network.online) { p, online -> p.offlineMode || !online }
        .stateIn(appScope, SharingStarted.Eagerly, false)

    private val networkState = object : NetworkState {
        override val online: StateFlow<Boolean> = network.online
        override val offlineMode: StateFlow<Boolean> = prefs.prefs.map { it.offlineMode }.stateIn(appScope, SharingStarted.Eagerly, false)
        override fun reachable(connection: String): StateFlow<Boolean> = isOffline.map { !it }.stateIn(appScope, SharingStarted.Eagerly, true)
    }

    private val history = object : History {
        override suspend fun recent(limit: Int): List<PlayRecord> =
            db.plays().recentNow(limit).mapNotNull { p -> p.track()?.let { PlayRecord(it, p.playedAt, p.counted) } }

        override suspend fun topTracks(sinceMs: Long, limit: Int): List<Pair<Track, Int>> =
            db.plays().topTracks(sinceMs, limit).mapNotNull { r -> trackFromJson(r.trackJson)?.let { it to r.plays } }

        override suspend fun listening(): List<Track>? = listeningHistory.tracks()
    }

    val pluginPlayer: PlayerControl = object : PlayerControl {
        override val nowPlaying: StateFlow<Track?> = player.state.map { it.track }.stateIn(appScope, SharingStarted.Eagerly, null)
        override val isPlaying: StateFlow<Boolean> = player.state.map { it.isPlaying }.stateIn(appScope, SharingStarted.Eagerly, false)
        override fun positionMs(): Long = player.positionMs()
        override fun play(tracks: List<Track>, startIndex: Int) {
            mainScope.launch { player.play(MediaItems.tracks(tracks), startIndex, false) }
        }
        override fun playNext(tracks: List<Track>) {
            mainScope.launch { player.playNext(MediaItems.tracks(tracks)) }
        }
        override fun addToQueue(tracks: List<Track>) {
            mainScope.launch { player.addToQueue(MediaItems.tracks(tracks)) }
        }
        override fun pause() {
            mainScope.launch { player.pause() }
        }
        override fun resume() {
            mainScope.launch { player.resume() }
        }
        override fun seekTo(positionMs: Long) {
            mainScope.launch { player.seekTo(positionMs) }
        }
        override fun playStream(request: StreamRequest.Http, title: String, subtitle: String, artworkUrl: String?) {
            val token = previews.put(request)
            mainScope.launch { player.play(listOf(MediaItems.preview(token, title, subtitle, artworkUrl)), 0, false) }
        }
        override fun playPreview(request: StreamRequest.Http, preview: PreviewInfo) {
            val token = previews.put(request, preview.key, preview.download)
            mainScope.launch { player.play(listOf(MediaItems.preview(token, preview.title, preview.subtitle, preview.artworkUrl)), 0, false) }
        }
        override fun previewDownloaded(key: String, track: ItemId) {
            appScope.launch {
                if (previews.tokens(key).isEmpty()) return@launch
                repeat(PREVIEW_LOOKUPS) { attempt ->
                    if (attempt > 0) delay(PREVIEW_RETRY_MS)
                    if (track.source == LocalSource.SOURCE) library.local.invalidate()
                    val found = runCatching { library.item(track) as? Track }.getOrNull()
                    if (found != null) {
                        val tokens = previews.tokens(key)
                        mainScope.launch { player.replacePreview(tokens, MediaItems.track(found)) }
                        return@launch
                    }
                }
            }
        }
    }

    private val hostServices: HostServices by lazy {
        HostServices(
            connections = connections,
            library = library,
            history = history,
            offline = offline,
            network = networkState,
            player = pluginPlayer,
            okHttp = baseClient,
            notify = { pluginId, key, title, text, progress ->
                val name = pluginsOrNull()?.nameOf(pluginId) ?: pluginId
                Notifications.showForPlugin(app, pluginId, name, key, title, text, progress)
            },
            cancelNotification = { pluginId, key -> Notifications.cancel(app, Notifications.pluginNotificationId(pluginId, key)) },
            appVisible = { inForeground },
            calls = mapOf(UpdateManager.CHECK_SERVICE to { _ -> updates.checkWhenTold() }),
        )
    }

    val lyrics = LyricsService(app, { pluginsOrNull()?.lyricsProviders().orEmpty() }, { offline.pathFor(it.id) != null }, { isOffline.value }, listOf(EmbeddedLyrics(app)))

    lateinit var sync: SyncService
        private set

    val updates: UpdateManager by lazy {
        UpdateManager(
            app, downloadClient, plugins, appScope,
            isPlaying = { pluginPlayer.isPlaying.value },
            inForeground = { inForeground },
            pausePlayback = { pluginPlayer.pause() },
            resumePlayback = { pluginPlayer.resume() },
        )
    }

    @Volatile
    var playReporter: PlayReporter? = null

    val streamCache: SimpleCache? by lazy {
        val mb = prefs.current.streamCacheMb
        if (mb <= 0) null else SimpleCache(File(app.cacheDir, "stream-cache"), LeastRecentlyUsedCacheEvictor(mb * 1024L * 1024L), StandaloneDatabaseProvider(app))
    }

    val streamResolver by lazy {
        StreamResolver(
            offlinePath = { offline.pathFor(it) },
            library = library,
            previews = previews,
            prefs = { prefs.current },
            metered = StreamResolver.meteredCheck(app),
            awaitPlugins = { plugins.awaitReady() },
        )
    }

    val sharedText = MutableStateFlow<String?>(null)

    val dismissedNotices by lazy { DismissedNotices(app) }

    val openUpdates = MutableStateFlow(false)

    @Volatile
    var inForeground = false

    suspend fun resolveTrack(id: ItemId): Track? =
        db.downloads().get(id.toString())?.track() ?: runCatching { library.item(id) as? Track }.getOrNull()

    suspend fun setDownloadOnWifiOnly(wifiOnly: Boolean) {
        prefs.update { it.copy(downloadOnWifiOnly = wifiOnly) }
        prefs.prefs.first { it.downloadOnWifiOnly == wifiOnly }
        KeepRules.schedule(app, wifiOnly)
        offline.start(replace = true)
    }

    suspend fun removeConnection(connection: Connection) {
        val removed = connections.all.value.filter { it.linkedTo == connection.id } + connection
        removed.forEach { c ->
            plugins.connectionTypes().firstOrNull { it.value.id == c.type }?.let { t ->
                plugins.guarded(t.pluginId) { t.value.onRemoved(c) }
            }
            runCatching { PluginSecrets(app, c.pluginId).put("connection.${c.id}", null) }
            db.keepRules().everything().filter { it.connectionId == c.id }.forEach { db.keepRules().delete(it.id) }
        }
        connections.remove(connection.id)
    }

    init {
        plugins = PluginHost(app, appScope, { hostServices }, { BuiltInPlugins.all() })
        library.collections = LocalCollections(db) { resolveTrack(it) }
        library.migrations = IdMigration(db, prefs, app.filesDir) { OfflineManager.folder(app, it) }
        library.onRekeyed = { listeningHistory.invalidate() }
        library.collections.current = { library.current(it) }
        offline.current = { library.current(it) }
        sync = SyncService(
            context = app,
            host = plugins,
            scope = appScope,
            runKeep = { KeepRules.syncAll(this) },
            runDetails = { progress -> trackRefresher.refresh(progress) { track -> if (inForeground) player.updateTrack(track) } },
        )
        MediaItems.artworkUri = { art, size -> artworkUri(art, size) }
        appScope.launch {
            library.changes.collect { id ->
                val rule = db.keepRules().forCollection(id.toString())
                    ?: if (id.kind == Kind.FOLDER) db.keepRules().forCollection(id.toString()) else null
                rule?.let { r -> runCatching { KeepRules.sync(this@AppContainer, r) }.onFailure { KeepRules.runNow(app) } }
            }
        }
        appScope.launch {
            connections.active.map { it?.id }.collect { network.check() }
        }
        appScope.launch {
            connections.signedIn.collect { library.signedIn(it) }
        }
        appScope.launch {
            connections.saved.collect { listeningHistory.invalidate() }
        }
    }

    private companion object {
        const val PREVIEW_LOOKUPS = 3
        const val PREVIEW_RETRY_MS = 2_000L
    }
}
