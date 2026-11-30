package app.dippd.music.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.dippd.music.MusicApp
import app.dippd.music.data.db.DownloadEntity
import app.dippd.music.data.db.KeepRuleEntity
import app.dippd.music.AppContainer
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.NotFoundException
import java.util.concurrent.TimeUnit

object KeepRules {
    private const val PERIODIC = "rockbox-keep-downloaded"
    private const val NOW = "rockbox-keep-downloaded-now"

    fun ruleId(collection: ItemId) = "keep:$collection"

    suspend fun keep(container: AppContainer, collection: Collection) {
        container.db.keepRules().upsert(KeepRuleEntity(ruleId(collection.id), collection.id.connection, collection.id.toString(), collection.title, 1000))
        runNow(container.app)
    }

    suspend fun stop(container: AppContainer, rule: KeepRuleEntity) {
        container.db.keepRules().delete(rule.id)
        container.offline.removeTrackIds(container.db.downloads().byReason(rule.id).map { it.trackId })
    }

    suspend fun sync(container: AppContainer, rule: KeepRuleEntity) {
        val collection = ItemId.parse(rule.collectionId) ?: return
        val tracks = container.library.tracks(collection, rule.limit)
        val wanted = tracks.map { it.id.toString() }.toSet()
        val dao = container.db.downloads()
        val gone = dao.byReason(rule.id).filter { it.trackId !in wanted }.map { it.trackId }
        container.offline.removeTrackIds(gone)
        val bitrate = container.prefs.current.downloadBitrate
        dao.insertIfAbsent(tracks.map { DownloadEntity.of(it, bitrate, rule.id) })
        container.offline.requeueFailed(wanted.toList())
        container.db.keepRules().synced(rule.id, System.currentTimeMillis())
        container.offline.start()
    }

    suspend fun syncAll(container: AppContainer): Int {
        var problems = 0
        for (rule in container.db.keepRules().everything()) {
            val collection = ItemId.parse(rule.collectionId)
            if (collection == null || container.library.sourceFor(collection.source) == null) continue
            runCatching { sync(container, rule) }.onFailure { e ->
                if (e is NotFoundException) stop(container, rule) else problems++
            }
        }
        return problems
    }

    fun schedule(context: Context, wifiOnly: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<KeepWorker>(6, TimeUnit.HOURS).setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<KeepWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}

class KeepWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as MusicApp).container
        container.plugins.awaitReady()
        container.sync.recordKeepRun(KeepRules.syncAll(container))
        if (!container.isOffline.value && !container.sync.detailsCheckedRecently()) container.sync.executeDetails()
        return Result.success()
    }
}
