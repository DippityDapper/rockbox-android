package app.dippd.music.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import app.dippd.music.AppContainer
import app.dippd.music.MainActivity
import app.dippd.music.MusicApp
import app.dippd.music.plugins.HostEvent
import app.dippd.rockbox.sdk.MixRequest
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private lateinit var container: AppContainer
    private lateinit var player: ExoPlayer
    private lateinit var sessionPlayer: ShufflingPlayer
    private lateinit var volume: VolumeController
    private lateinit var reporter: PlayReporter
    private lateinit var tree: LibraryTree
    private val queueStore by lazy { QueueStore(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val handler = Handler(Looper.getMainLooper())

    private var restoring = false

    private val retriedFromCache = mutableSetOf<String>()
    private var savedQueue: QueueStore.Snapshot? = null

    @Volatile
    private var queueChanged = true
    private var lastSkipNotice = 0L

    override fun onCreate() {
        super.onCreate()
        container = (application as MusicApp).container
        val prefs = container.prefs.current

        val http = OkHttpDataSource.Factory(container.mediaClient)
            .setContentTypePredicate { type -> PlaybackErrors.isPlayableContentType(type) }
        val network: DataSource.Factory = container.streamCache?.let { cache ->
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(http)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } ?: http
        val dataSources = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, network), container.streamResolver)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSources).setLoadErrorHandlingPolicy(NoRetryOnRefusal()))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.audioSessionId = Util.generateAudioSessionIdV21(this)
        sessionPlayer = ShufflingPlayer(player)
        player.skipSilenceEnabled = prefs.skipSilence
        container.engine.value = player

        volume = VolumeController(player) { container.prefs.current }.also { it.start() }
        container.equalizer.attach(player.audioSessionId, prefs)
        reporter = PlayReporter(
            player = player,
            plays = container.db.plays(),
            deliveries = container.db.deliveries(),
            listeners = { container.plugins.playListeners() },
            enabled = { container.prefs.current.scrobble },
            io = io,
            normalize = { container.library.current(it) },
        ).also { it.start() }
        container.playReporter = reporter
        tree = LibraryTree(
            library = container.library,
            downloaded = { container.offline.doneTracks() },
            artworkUri = { container.artworkUri(it, 300) },
            hasMixes = { container.plugins.hasMixes() },
            mixes = { container.plugins.mixes(MixRequest(container.connections.active.value)) },
        )

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (PlaybackErrors.isFormatError(error)) {
                    val item = failedItem(error)
                    val retry = item != null && retriedFromCache.add(item.mediaId)
                    val again = if (retry) ({ player.prepare(); player.play() }) else null
                    if (forgetCached(item, again) && retry) return
                }
                val networkError = error.errorCode in NETWORK_ERRORS
                if (networkError) container.network.check()
                val offline = container.isOffline.value
                if (offline || networkError) {
                    val next = nextPlayableOffline(player.currentMediaItemIndex)
                    if (next != null) {
                        if (!container.prefs.current.offlineMode) noticeSkipping()
                        player.seekTo(next, 0L)
                        player.prepare()
                        player.play()
                        return
                    }
                    if (offline) {
                        PlaybackErrors.message.value = "You're offline and nothing else in the queue is downloaded"
                        return
                    }
                }
                PlaybackErrors.message.value = PlaybackErrors.describe(error)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                PlaybackErrors.message.value = null
                retriedFromCache.clear()
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) =
                container.equalizer.attach(audioSessionId, container.prefs.current)

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED)) {
                    io.launch { kotlinx.coroutines.delay(300); app.dippd.music.widget.PlayerWidget.refresh(this@PlaybackService) }
                }
                if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) {
                    queueChanged = true
                }
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                    )
                ) scheduleSave()
            }
        })

        scope.launch {
            container.prefs.prefs.collect { p ->
                player.skipSilenceEnabled = p.skipSilence
                container.equalizer.apply(p)
                volume.refresh()
            }
        }
        if (container.prefs.current.resumeQueue && player.mediaItemCount == 0) restore()
        handler.postDelayed(periodicSave, 15_000)

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, sessionPlayer, LibraryCallback())
            .setSessionActivity(openApp)
            .setBitmapLoader(androidx.media3.datasource.DataSourceBitmapLoader.Builder(this).build())
            .build()
        container.player.connect()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        saveNow(blocking = true)
        if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        saveNow(blocking = true)
        handler.removeCallbacksAndMessages(null)
        reporter.stop()
        volume.stop()
        container.equalizer.release()
        container.engine.value = null
        session?.run {
            player.release()
            release()
        }
        session = null
        scope.cancel()
        super.onDestroy()
    }

    private fun nextPlayableOffline(from: Int): Int? {
        val count = player.mediaItemCount
        for (step in 1 until count) {
            val i = (from + step) % count
            if (i <= from && player.repeatMode == Player.REPEAT_MODE_OFF) return null
            val item = player.getMediaItemAt(i)
            val id = MediaItems.idOf(item)
            val playable = id != null && (id.source == app.dippd.music.library.LocalSource.SOURCE || container.offline.pathFor(id) != null)
            if (playable) return i
        }
        return null
    }

    private val saveRunnable = Runnable { saveNow() }
    private val periodicSave = object : Runnable {
        override fun run() {
            if (player.isPlaying) saveNow()
            handler.postDelayed(this, 15_000)
        }
    }

    private fun scheduleSave() {
        if (restoring) return
        handler.removeCallbacks(saveRunnable)
        handler.postDelayed(saveRunnable, 1_000)
    }

    private fun saveNow(blocking: Boolean = false) {
        if (restoring) return
        runCatching {
            val previous = savedQueue
            val full = queueChanged || previous == null
            val snapshot = if (full || previous == null) {
                queueStore.snapshot(player) { sessionPlayer.savedRanks(it) }.also {
                    savedQueue = it
                    queueChanged = false
                }
            } else {
                previous
            }
            val position = queueStore.position(player, snapshot)
            val write = {
                runCatching { if (full) queueStore.writeFull(snapshot, position) else queueStore.writePosition(snapshot, position) }
                    .onFailure {
                        queueChanged = true
                        android.util.Log.w("PlaybackService", "queue not saved", it)
                    }
                Unit
            }
            if (blocking) runBlocking(writer) { write() } else io.launch(writer) { write() }
        }.onFailure { android.util.Log.w("PlaybackService", "queue not saved", it) }
    }

    private fun noticeSkipping() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!container.inForeground || now - lastSkipNotice < SKIP_NOTICE_MS) return
        lastSkipNotice = now
        container.plugins.emit(HostEvent.Message("Can't reach your server. Playing downloaded songs."))
    }

    private fun failedItem(error: PlaybackException): MediaItem? {
        val uid = (error as? ExoPlaybackException)?.mediaPeriodId?.periodUid
        if (uid != null) {
            val timeline = player.currentTimeline
            val index = timeline.getIndexOfPeriod(uid)
            if (index != C.INDEX_UNSET) {
                val window = timeline.getPeriod(index, Timeline.Period()).windowIndex
                return timeline.getWindow(window, Timeline.Window()).mediaItem
            }
        }
        return player.currentMediaItem
    }

    private fun forgetCached(item: MediaItem?, then: (() -> Unit)? = null): Boolean {
        val cache = container.streamCache ?: return false
        val uri = (item?.localConfiguration?.uri ?: item?.requestMetadata?.mediaUri)?.toString() ?: return false
        val keys = container.streamResolver.cacheKeysFor(uri)
        if (keys.isEmpty()) return false
        io.launch {
            keys.forEach { key ->
                runCatching { cache.removeResource(key) }.onFailure { android.util.Log.w("PlaybackService", "cache entry not removed", it) }
            }
            if (then != null) scope.launch { then() }
        }
        return true
    }

    private fun restore() {
        val saved = queueStore.load() ?: return
        if (saved.tracks.isEmpty()) return
        restoring = true
        try {
            sessionPlayer.restore(
                queueStore.mediaItems(saved.copy(tracks = saved.tracks.map { container.library.current(it) })), saved.index.coerceIn(0, saved.tracks.lastIndex), saved.positionMs, saved.shuffle, saved.order,
            )
            player.repeatMode = saved.repeatMode
            player.prepare()
        } finally {
            restoring = false
        }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(tree.root, params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            runCatching { tree.children(parentId) }.fold(
                onSuccess = { all ->
                    val from = (page * pageSize).coerceAtMost(all.size)
                    LibraryResult.ofItemList(all.subList(from, (from + pageSize).coerceAtMost(all.size)), params)
                },
                onFailure = { LibraryResult.ofError(SessionError.ERROR_IO) },
            )
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            tree.item(mediaId)?.let { LibraryResult.ofItem(it, null) } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.future {
            val count = runCatching { tree.search(query).size }.getOrDefault(0)
            session.notifySearchResultChanged(browser, query, count, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            runCatching { tree.search(query) }.fold(
                onSuccess = { all ->
                    val from = (page * pageSize).coerceAtMost(all.size)
                    LibraryResult.ofItemList(all.subList(from, (from + pageSize).coerceAtMost(all.size)), params)
                },
                onFailure = { LibraryResult.ofError(SessionError.ERROR_IO) },
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future { resolve(mediaItems).toMutableList() }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            mediaItems.singleOrNull()?.requestMetadata?.searchQuery?.let { query ->
                val tracks = runCatching { voiceSearch(query) }.getOrDefault(emptyList())
                if (tracks.isNotEmpty()) {
                    return@future MediaSession.MediaItemsWithStartPosition(MediaItems.tracks(tracks), 0, C.TIME_UNSET)
                }
            }
            val bare = mediaItems.all { it.localConfiguration == null && it.requestMetadata.mediaUri == null }
            if (bare) {
                tree.expand(mediaItems.map { it.mediaId })?.let { (list, index) ->
                    return@future MediaSession.MediaItemsWithStartPosition(list, index, C.TIME_UNSET)
                }
            }
            MediaSession.MediaItemsWithStartPosition(resolve(mediaItems), startIndex, startPositionMs)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val saved = queueStore.load()
            if (saved == null || saved.tracks.isEmpty()) return Futures.immediateFailedFuture(UnsupportedOperationException("nothing to resume"))
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(queueStore.mediaItems(saved), saved.index, saved.positionMs),
            )
        }

        private suspend fun voiceSearch(query: String): List<app.dippd.rockbox.sdk.Track> {
            container.plugins.awaitReady()
            if (query.isBlank()) {
                return container.offline.doneTracks().shuffled().take(50)
                    .ifEmpty { container.library.local.tracks().shuffled().take(50) }
            }
            val q = query.trim().lowercase()
            val results = container.library.search(query, app.dippd.rockbox.sdk.Page(0, 40)).items
            results.filterIsInstance<app.dippd.rockbox.sdk.Collection>().firstOrNull { it.title.lowercase() == q }?.let { c ->
                if (c.id.kind == app.dippd.rockbox.sdk.Kind.ARTIST) {
                    container.plugins.radio(c.id)?.let { return it }
                }
                return container.library.tracks(c.id)
            }
            return results.filterIsInstance<app.dippd.rockbox.sdk.Track>()
                .ifEmpty { container.library.searchLocal(query).filterIsInstance<app.dippd.rockbox.sdk.Track>() }
        }

        private suspend fun resolve(items: List<MediaItem>): List<MediaItem> = items.mapNotNull { item ->
            val uri = item.requestMetadata.mediaUri ?: item.localConfiguration?.uri
            when {
                uri != null -> item.buildUpon().setUri(uri).build()
                else -> tree.item(item.mediaId)
            }
        }
    }
}

@UnstableApi
private class NoRetryOnRefusal : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val e = loadErrorInfo.exception
        if (e is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException && e.responseCode in 400..499) return C.TIME_UNSET
        if (e is androidx.media3.datasource.HttpDataSource.InvalidContentTypeException) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

private const val SKIP_NOTICE_MS = 60_000L

private val NETWORK_ERRORS = setOf(
    androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
)
