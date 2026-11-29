package app.dippd.music.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.dippd.music.MusicApp
import app.dippd.music.data.Notifications
import app.dippd.music.data.db.AppDatabase
import app.dippd.music.data.db.DownloadEntity
import app.dippd.music.data.db.DownloadState
import app.dippd.music.data.prefs.UserPrefs
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.OfflineAccess
import app.dippd.rockbox.sdk.Quality
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

class OfflineManager(
    private val context: Context,
    private val db: AppDatabase,
    private val prefs: UserPrefs,
    scope: CoroutineScope,
) : OfflineAccess {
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

    fun pathFor(id: ItemId): String? = paths.value[id.toString()]

    suspend fun add(tracks: List<Track>, reason: String = "manual") {
        val bitrate = prefs.current.downloadBitrate
        db.downloads().insertIfAbsent(tracks.filter { it.id.source != "local" }.map { DownloadEntity.of(it, bitrate, reason) })
        start()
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
    }

    suspend fun retryFailed() {
        db.downloads().retryAll()
        start()
    }

    fun start() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (prefs.current.downloadOnWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()
        val request = OneTimeWorkRequestBuilder<DownloadWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    companion object {
        const val WORK_NAME = "rockbox-downloads"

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
        for (d in dao.doneNow()) {
            if (d.path == null || !File(d.path).exists()) dao.setState(d.trackId, DownloadState.QUEUED)
        }
        while (!isStopped) {
            val next = dao.nextQueued() ?: break
            val track = next.track()
            if (track == null) {
                dao.setState(next.trackId, DownloadState.FAILED, "Unknown song")
                continue
            }
            if (container.library.sourceFor(track.id.source) == null) {
                dao.setState(next.trackId, DownloadState.FAILED, "The plugin for this song isn't installed or is off")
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
                runCatching { container.lyrics.saveFor(track) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                dao.setState(next.trackId, DownloadState.FAILED, e.message ?: "Download failed")
            }
        }
        dao.doneNow().filter { d -> ItemId.parse(d.trackId)?.let { !SavedLyrics.file(applicationContext, it).exists() } == true }
            .take(40)
            .forEach { d -> if (!isStopped) d.track()?.let { runCatching { container.lyrics.saveFor(it) } } }
        if (finished > 0 && dao.nextQueued() == null) {
            Notifications.show(
                applicationContext,
                Notifications.ID_PHONE_DOWNLOADS,
                "Downloads finished",
                if (finished == 1) "1 song is on this phone now" else "$finished songs are on this phone now",
            )
        }
        return Result.success()
    }

    private fun fetchAudio(client: OkHttpClient, request: StreamRequest, track: Track): Pair<File, Long> {
        val http = request as? StreamRequest.Http ?: throw IOException("This song can't be downloaded")
        val builder = Request.Builder().url(http.url)
        http.headers.forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            val type = res.header("Content-Type").orEmpty()
            if (type.contains("json") || type.contains("xml")) throw IOException("The server refused: ${res.body?.string()?.take(200)}")
            val ext = extensionFor(type) ?: track.format?.suffix ?: "audio"
            val dir = OfflineManager.folder(applicationContext, track.id.connection)
            val name = OfflineManager.safe(track.id.key)
            val target = File(dir, "$name.$ext")
            val tmp = File(dir, "$name.part")
            res.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(target)) throw IOException("Couldn't save the file")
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

    private fun extensionFor(contentType: String): String? = when {
        "opus" in contentType || "ogg" in contentType -> "ogg"
        "mpeg" in contentType || "mp3" in contentType -> "mp3"
        "flac" in contentType -> "flac"
        "mp4" in contentType || "m4a" in contentType || "aac" in contentType -> "m4a"
        "wav" in contentType -> "wav"
        else -> null
    }
}
