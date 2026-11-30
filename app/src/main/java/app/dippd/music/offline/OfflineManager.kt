package app.dippd.music.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.dippd.music.MusicApp
import app.dippd.music.data.Notifications
import app.dippd.music.data.db.AppDatabase
import app.dippd.music.data.db.DownloadEntity
import app.dippd.music.data.db.DownloadState
import app.dippd.music.data.prefs.UserPrefs
import app.dippd.music.ui.common.shortMessage
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.OfflineAccess
import app.dippd.rockbox.sdk.Quality
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class DownloadRefusedException(message: String) : Exception(message)

data class DownloadSummary(
    val tracks: List<Track> = emptyList(),
    val done: Int = 0,
    val pending: Int = 0,
    val failed: Int = 0,
    val firstError: String? = null,
)

class OfflineManager(
    private val context: Context,
    private val db: AppDatabase,
    private val prefs: UserPrefs,
    scope: CoroutineScope,
) : OfflineAccess {
    var current: (Track) -> Track = { it }

    private val doneRows = db.downloads().done()
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val doneIds: StateFlow<Set<String>> = doneRows.map { rows -> rows.map { it.trackId }.toSet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    override val downloaded: StateFlow<Set<String>> get() = doneIds

    val paths: StateFlow<Map<String, String>> = doneRows.map { rows ->
        rows.mapNotNull { d -> d.path?.takeIf { File(it).exists() }?.let { d.trackId to it } }.toMap()
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    val covers: StateFlow<Map<String, String>> = doneRows.map { rows ->
        rows.mapNotNull { d -> val art = d.artwork; val cover = d.coverPath; if (art != null && cover != null) art to cover else null }.toMap()
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    val all = db.downloads().all()
    val pendingCount = db.downloads().pendingCount()
    val totalBytes = db.downloads().totalBytes()

    private val decoded = ConcurrentHashMap<String, Pair<String, Track?>>()

    fun trackOf(download: DownloadEntity): Track? {
        decoded[download.trackId]?.let { (json, track) -> if (json === download.trackJson || json == download.trackJson) return track }
        val track = download.track()
        decoded[download.trackId] = download.trackJson to track
        return track
    }

    suspend fun doneTracks(): List<Track> = withContext(Dispatchers.Default) { db.downloads().doneNow().mapNotNull { trackOf(it) } }

    val summary: Flow<DownloadSummary> = all.map { rows ->
        val failed = rows.filter { it.state == DownloadState.FAILED }
        DownloadSummary(
            tracks = rows.filter { it.state == DownloadState.DONE }.mapNotNull { trackOf(it) },
            done = rows.count { it.state == DownloadState.DONE },
            pending = rows.count { it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING },
            failed = failed.size,
            firstError = failed.firstNotNullOfOrNull { it.error?.takeIf { e -> e.isNotBlank() } },
        )
    }.flowOn(Dispatchers.Default)

    val working: Flow<Boolean> by lazy {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(WORK_NAME).map { infos -> infos.any { it.state == WorkInfo.State.RUNNING } }
    }

    fun pathFor(id: ItemId): String? = paths.value[id.toString()]

    suspend fun add(tracks: List<Track>, reason: String = "manual") {
        val bitrate = prefs.current.downloadBitrate
        val wanted = tracks.filter { it.id.source != "local" }.map { current(it) }
        db.downloads().insertIfAbsent(wanted.map { DownloadEntity.of(it, bitrate, reason) })
        requeueFailed(wanted.map { it.id.toString() })
        start()
    }

    suspend fun requeueFailed(trackIds: List<String>) {
        trackIds.chunked(SQL_CHUNK).forEach { db.downloads().requeueFailed(it) }
    }

    override suspend fun download(tracks: List<Track>) = add(tracks)

    override suspend fun remove(ids: List<ItemId>) = removeTrackIds(ids.map { it.toString() })

    suspend fun removeTrackIds(trackIds: List<String>) {
        if (trackIds.isEmpty()) return
        val done = db.downloads().doneNow()
        for (id in trackIds) {
            db.downloads().get(id)?.let { d ->
                d.path?.let { File(it).delete() }
                d.coverPath?.let { cover ->
                    if (done.none { it.coverPath == cover && it.trackId !in trackIds }) File(cover).delete()
                }
                ItemId.parse(id)?.let { SavedLyrics.file(context, it).delete() }
            }
        }
        db.downloads().delete(trackIds)
        trackIds.forEach { decoded.remove(it) }
    }

    suspend fun retryFailed() {
        db.downloads().retryAll()
        start()
    }

    fun start(replace: Boolean = false) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (prefs.current.downloadOnWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()
        val request = OneTimeWorkRequestBuilder<DownloadWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    companion object {
        const val WORK_NAME = "rockbox-downloads"
        private const val SQL_CHUNK = 500

        fun folder(context: Context, connectionId: String): File =
            File(context.getExternalFilesDir(null) ?: context.filesDir, "offline/${safe(connectionId)}").apply { mkdirs() }

        fun safe(text: String): String = text.replace(Regex("[^A-Za-z0-9_.-]"), "_")
    }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as MusicApp).container
        container.plugins.awaitReady()
        val dao = container.db.downloads()
        val client = container.downloadClient
        var finished = 0
        var failed = 0
        var retry = false
        var networkFailures = 0
        for (d in dao.doneNow()) {
            if (d.path == null || !File(d.path).exists()) dao.setState(d.trackId, DownloadState.QUEUED)
        }
        while (!isStopped) {
            val next = dao.nextQueued() ?: break
            val track = next.track()
            if (track == null) {
                dao.setState(next.trackId, DownloadState.FAILED, "Unknown song")
                failed++
                continue
            }
            if (container.library.sourceFor(track.id.source) == null) {
                dao.setState(next.trackId, DownloadState.FAILED, "Its plugin is missing or off")
                failed++
                continue
            }
            dao.setState(next.trackId, DownloadState.RUNNING)
            try {
                val format = container.prefs.current.transcodeFormat
                val request = container.library.download(track.id, Quality(next.bitrate, if (next.bitrate > 0) format else null))
                val (file, bytes) = fetchAudio(client, request, track)
                val cover = track.artwork?.let { art ->
                    runCatching {
                        container.library.artwork(art, 600)?.let { fetchCover(client, it, track, art.key) }
                    }.getOrNull()
                }
                dao.markDone(next.trackId, file.absolutePath, cover?.absolutePath, bytes)
                finished++
                networkFailures = 0
                runCatching { container.lyrics.saveFor(track) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IOException) {
                if (runAttemptCount < MAX_ATTEMPTS) {
                    dao.setState(next.trackId, DownloadState.QUEUED)
                    retry = true
                    break
                }
                dao.setState(next.trackId, DownloadState.FAILED, "Couldn't reach the server")
                failed++
                networkFailures++
                if (networkFailures >= MAX_NETWORK_FAILURES) break
            } catch (e: Exception) {
                dao.setState(next.trackId, DownloadState.FAILED, e.shortMessage("Download failed"))
                failed++
            }
        }
        dao.doneNow().filter { d -> ItemId.parse(d.trackId)?.let { !SavedLyrics.file(applicationContext, it).exists() } == true }
            .take(40)
            .forEach { d -> if (!isStopped) d.track()?.let { runCatching { container.lyrics.saveFor(it) } } }
        if (!retry && (finished > 0 || failed > 0) && dao.nextQueued() == null) {
            val parts = listOfNotNull(
                finished.takeIf { it > 0 }?.let { if (it == 1) "1 song downloaded" else "$it songs downloaded" },
                failed.takeIf { it > 0 }?.let { "$it failed" },
            )
            Notifications.show(
                applicationContext,
                Notifications.ID_PHONE_DOWNLOADS,
                if (finished == 0) "Downloads failed" else "Downloads finished",
                parts.joinToString(", ") + if (failed > 0) ". Retry in Library › Downloaded." else "",
            )
        }
        return if (retry) Result.retry() else Result.success()
    }

    private fun fetchAudio(client: OkHttpClient, request: StreamRequest, track: Track): Pair<File, Long> {
        val http = request as? StreamRequest.Http ?: throw DownloadRefusedException("This song can't be downloaded")
        val builder = Request.Builder().url(http.url)
        http.headers.forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { res ->
            if (!res.isSuccessful) {
                if (res.code >= 500) throw IOException("Server error (${res.code})")
                throw DownloadRefusedException(if (res.code == 404) "Not on the server anymore" else "The server refused it (${res.code})")
            }
            val type = res.header("Content-Type").orEmpty()
            if (!app.dippd.music.player.PlaybackErrors.isPlayableContentType(type)) throw DownloadRefusedException("The server sent an error instead of the song")
            val ext = extensionFor(type) ?: track.format?.suffix ?: "audio"
            val dir = OfflineManager.folder(applicationContext, track.id.connection)
            val name = OfflineManager.safe(track.id.key)
            val target = File(dir, "$name.$ext")
            val tmp = File(dir, "$name.part")
            res.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(target)) throw DownloadRefusedException("Couldn't save the file")
            return target to target.length()
        }
    }

    private fun fetchCover(client: OkHttpClient, request: StreamRequest, track: Track, key: String): File? {
        val dir = File(OfflineManager.folder(applicationContext, track.id.connection), "covers").apply { mkdirs() }
        val target = File(dir, "${OfflineManager.safe(key)}.jpg")
        if (target.exists()) return target
        when (request) {
            is StreamRequest.Http -> {
                val builder = Request.Builder().url(request.url)
                request.headers.forEach { (k, v) -> builder.header(k, v) }
                client.newCall(builder.build()).execute().use { res ->
                    if (!res.isSuccessful) throw IOException("cover: HTTP ${res.code}")
                    res.body!!.byteStream().use { input -> target.outputStream().use { input.copyTo(it) } }
                }
            }
            is StreamRequest.Local -> return null
        }
        return target
    }

    companion object {
        private const val MAX_ATTEMPTS = 5
        private const val MAX_NETWORK_FAILURES = 2
    }

    private fun extensionFor(contentType: String): String? = when {
        "opus" in contentType || "ogg" in contentType -> "ogg"
        "mpeg" in contentType || "mp3" in contentType -> "mp3"
        "flac" in contentType -> "flac"
        "mp4" in contentType || "m4a" in contentType || "aac" in contentType -> "m4a"
        "wav" in contentType -> "wav"
        else -> null
    }
}
