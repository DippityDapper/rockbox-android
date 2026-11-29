package app.dippd.music.sync

import android.content.Context
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.dippd.music.MusicApp
import app.dippd.music.library.TrackRefresher
import app.dippd.music.offline.KeepRules
import app.dippd.music.plugins.PluginHost
import app.dippd.music.plugins.Registered
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.SyncTask
import app.dippd.rockbox.sdk.TaskContext
import app.dippd.rockbox.sdk.TaskResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

data class SyncStatus(val running: Boolean = false, val lastRun: Long? = null, val ok: Boolean = true, val message: String? = null)

class SyncService(
    private val context: Context,
    private val host: PluginHost,
    private val scope: CoroutineScope,
    private val runKeep: suspend () -> Int,
    private val runDetails: suspend (progress: (String) -> Unit) -> TrackRefresher.Result,
) {
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val _status = MutableStateFlow(loadStatuses())
    val status: StateFlow<Map<String, SyncStatus>> = _status.asStateFlow()

    fun key(pluginId: String, taskId: String) = "$pluginId/$taskId"

    fun tasks(): List<Registered<SyncTask>> = host.syncTasks()

    fun runTask(pluginId: String, taskId: String) {
        val task = tasks().firstOrNull { it.pluginId == pluginId && it.value.id == taskId } ?: return
        scope.launch { execute(task) }
    }

    fun runKeepRules() {
        scope.launch { executeKeep() }
    }

    fun runSongDetails() {
        scope.launch { executeDetails() }
    }

    fun runAll() {
        scope.launch {
            executeKeep()
            executeDetails()
            tasks().forEach { execute(it) }
        }
    }

    suspend fun executeDetails() {
        if (_status.value[DETAILS]?.running == true) return
        mark(DETAILS, running = true, message = "Checking songs")
        val result = try {
            runDetails { mark(DETAILS, running = true, message = it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            record(DETAILS, SyncStatus(false, System.currentTimeMillis(), false, e.message ?: "Didn't finish"))
            return
        }
        val parts = listOfNotNull(
            when (result.updated) {
                0 -> if (result.checked == 0) "No saved songs to check" else "Everything is up to date"
                1 -> "1 song updated"
                else -> "${result.updated} songs updated"
            },
            result.unreachable.takeIf { it > 0 }?.let { "$it couldn't be reached" },
            result.gone.takeIf { it > 0 }?.let { "$it no longer on the server" },
        )
        record(DETAILS, SyncStatus(false, System.currentTimeMillis(), result.unreachable == 0, parts.joinToString(", ")))
    }

    fun recordKeepRun(problems: Int = 0) = record(KEEP, SyncStatus(false, System.currentTimeMillis(), problems == 0, if (problems == 0) null else "$problems couldn't be checked"))

    suspend fun execute(task: Registered<SyncTask>): TaskResult {
        val key = key(task.pluginId, task.value.id)
        mark(key, running = true)
        val ctx = host.contextFor(task.pluginId)
        val taskContext = object : TaskContext {
            override val ui: HostUi = ctx?.ui ?: object : HostUi {
                override fun showMessage(text: String) {}
                override fun open(screen: String, args: kotlinx.serialization.json.JsonObject) {}
            }

            override fun progress(text: String) = mark(key, running = true, message = text)
        }
        val result = host.guarded(task.pluginId, 10 * 60_000L) { task.value.run(taskContext) } ?: TaskResult(false, "Didn't finish")
        record(key, SyncStatus(false, System.currentTimeMillis(), result.ok, result.message))
        return result
    }

    private suspend fun executeKeep() {
        mark(KEEP, running = true)
        val problems = runCatching { runKeep() }.getOrDefault(1)
        recordKeepRun(problems)
    }

    fun schedule() {
        val work = WorkManager.getInstance(context)
        for (task in tasks()) {
            val schedule = task.value.schedule ?: continue
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (schedule.needsUnmetered) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<PluginTaskWorker>(schedule.everyMinutes.coerceAtLeast(15), TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setInputData(workDataOf(PluginTaskWorker.PLUGIN to task.pluginId, PluginTaskWorker.TASK to task.value.id))
                .addTag("plugin:${task.pluginId}")
                .build()
            work.enqueueUniquePeriodicWork("p:${task.pluginId}:${task.value.id}", ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }

    private fun mark(key: String, running: Boolean, message: String? = null) {
        _status.update { it + (key to (it[key] ?: SyncStatus()).copy(running = running, message = message ?: it[key]?.message)) }
    }

    private fun record(key: String, status: SyncStatus) {
        _status.update { it + (key to status) }
        prefs.edit {
            putLong("$key.at", status.lastRun ?: 0)
            putBoolean("$key.ok", status.ok)
            putString("$key.msg", status.message)
        }
    }

    private fun loadStatuses(): Map<String, SyncStatus> =
        prefs.all.keys.filter { it.endsWith(".at") }.map { it.removeSuffix(".at") }.associateWith { k ->
            SyncStatus(false, prefs.getLong("$k.at", 0).takeIf { it > 0 }, prefs.getBoolean("$k.ok", true), prefs.getString("$k.msg", null))
        }

    companion object {
        const val KEEP = "rockbox/keep-downloaded"
        const val DETAILS = "rockbox/song-details"
    }
}

class PluginTaskWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as MusicApp).container
        container.plugins.awaitReady()
        val plugin = inputData.getString(PLUGIN) ?: return Result.failure()
        val task = inputData.getString(TASK) ?: return Result.failure()
        val registered = container.sync.tasks().firstOrNull { it.pluginId == plugin && it.value.id == task } ?: return Result.success()
        container.sync.execute(registered)
        return Result.success()
    }

    companion object {
        const val PLUGIN = "plugin"
        const val TASK = "task"
    }
}

fun keepRulesRunner(app: MusicApp): suspend () -> Int = { KeepRules.syncAll(app.container) }
