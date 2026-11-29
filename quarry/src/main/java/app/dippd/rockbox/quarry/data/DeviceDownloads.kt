package app.dippd.rockbox.quarry.data

import app.dippd.rockbox.quarry.data.EventStream
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.data.StreamItem
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.quarry.api.MusicApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DeviceDownloads(
    private val events: EventStream,
    private val api: () -> MusicApi,
    private val saver: DeviceSaver,
    private val scope: CoroutineScope,
) {
    private val pending = MutableStateFlow<Set<String>>(emptySet())

    private val _saved = MutableStateFlow<Map<String, String>>(emptyMap())
    val saved: StateFlow<Map<String, String>> = _saved.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    private val lock = Mutex()
    private var collector: Job? = null

    fun watch(jobId: String) {
        pending.update { it + jobId }
        if (collector?.isActive == true) return
        collector = scope.launch {
            events.items.collect { item ->
                when (item) {
                    StreamItem.Connected -> pending.value.forEach { id -> apiCall { api().download(id) }.onSuccess { resync(it) } }
                    is StreamItem.Event -> (item.event as? ServerEvent.Job)?.let { handle(it.job) }
                    is StreamItem.Disconnected -> Unit
                }
                if (pending.value.isEmpty()) collector?.cancel()
            }
        }
    }

    suspend fun save(job: JobOut): Result<String> = lock.withLock {
        _saved.value[job.id]?.let { return Result.success(it) }
        apiCall { saver.save(api(), job) }
            .onSuccess { where -> _saved.update { it + (job.id to where) } }
    }

    private suspend fun resync(job: JobOut) {
        handle(job)
        job.children.forEach { handle(it) }
    }

    private suspend fun handle(job: JobOut) {
        val watchedId = job.id.takeIf { it in pending.value } ?: job.parentId?.takeIf { it in pending.value } ?: return
        if (job.kind == "track" && job.target == "device" && job.status == "done" && job.fileAvailable) {
            save(job)
                .onSuccess { _messages.emit("Saved to $it") }
                .onFailure { _messages.emit("Couldn't save “${job.title ?: job.id}”: ${it.message}") }
        }
        val terminal = !job.isActive
        if (terminal && job.id == watchedId) pending.update { it - watchedId }
    }
}
