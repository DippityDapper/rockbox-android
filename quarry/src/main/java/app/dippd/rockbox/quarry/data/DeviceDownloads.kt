package app.dippd.rockbox.quarry.data

import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.sdk.PluginSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DeviceDownloads(
    private val items: Flow<StreamItem>,
    private val fetch: suspend (String) -> JobOut,
    private val saveFile: suspend (JobOut) -> SavedFile,
    private val settings: PluginSettings,
    private val scope: CoroutineScope,
    private val report: (JobOut, Throwable?) -> Unit,
    private val onSaved: (JobOut, SavedFile) -> Unit = { _, _ -> },
) {
    private val pending = MutableStateFlow(read(PENDING))

    private val _saved = MutableStateFlow(read(SAVED))
    val saved: StateFlow<Set<String>> = _saved.asStateFlow()

    private val lock = Mutex()
    private var collector: Job? = null

    init {
        if (pending.value.isNotEmpty()) listen()
    }

    fun watch(job: JobOut) {
        pending.update { it + job.id }
        persist()
        scope.launch { resync(job) }
        listen()
    }

    suspend fun save(job: JobOut): Result<Unit> = lock.withLock {
        if (job.id in _saved.value) return Result.success(Unit)
        apiCall { saveFile(job) }.map { file ->
            onSaved(job, file)
            _saved.update { ids -> (ids + job.id).toList().takeLast(MAX_SAVED).toSet() }
            persist()
        }
    }

    @Synchronized
    private fun listen() {
        if (collector?.isActive == true) return
        collector = scope.launch {
            items.collect { item ->
                when (item) {
                    StreamItem.Connected -> pending.value.forEach { id -> apiCall { fetch(id) }.onSuccess { resync(it) } }
                    is StreamItem.Event -> (item.event as? ServerEvent.Job)?.let { handle(it.job) }
                    is StreamItem.Disconnected -> Unit
                }
            }
        }
    }

    private suspend fun resync(job: JobOut) {
        handle(job)
        job.children.forEach { handle(it) }
    }

    private suspend fun handle(job: JobOut) {
        val watchedId = job.id.takeIf { it in pending.value } ?: job.parentId?.takeIf { it in pending.value } ?: return
        if (job.kind == "track" && job.target == "device" && job.status == "done" && job.fileAvailable && job.id !in _saved.value) {
            save(job)
                .onSuccess { report(job, null) }
                .onFailure { report(job, it) }
        }
        if (!job.isActive && job.id == watchedId) {
            pending.update { it - watchedId }
            persist()
        }
    }

    private fun read(key: String): Set<String> = settings.string(key).orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    private fun persist() {
        settings.putString(PENDING, pending.value.joinToString(","))
        settings.putString(SAVED, _saved.value.joinToString(","))
    }

    companion object {
        const val PENDING = "device.pending"
        const val SAVED = "device.saved"
        const val MAX_SAVED = 300
    }
}
