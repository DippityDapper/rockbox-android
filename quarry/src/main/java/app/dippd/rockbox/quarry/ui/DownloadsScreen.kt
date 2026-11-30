package app.dippd.rockbox.quarry.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.rockbox.quarry.QuarryCore
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.data.StreamItem
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.quarry.ui.MessageQueue
import app.dippd.rockbox.quarry.ui.ShowMessages
import app.dippd.rockbox.sdk.ui.Tag
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.quarry.PhoneFeature
import app.dippd.rockbox.quarry.rememberEnabled
import app.dippd.rockbox.sdk.ui.formatBytes
import app.dippd.rockbox.sdk.ui.formatDuration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DownloadsUi(
    val loading: Boolean = true,
    val error: String? = null,
    val jobs: List<JobOut> = emptyList(),
    val children: Map<String, List<JobOut>> = emptyMap(),
)

class DownloadsViewModel(private val container: QuarryCore) : ViewModel() {
    private val _ui = MutableStateFlow(DownloadsUi())
    val ui: StateFlow<DownloadsUi> = _ui.asStateFlow()
    val messages = MessageQueue()
    val live: StateFlow<Boolean> = container.events.connected
    val saved: StateFlow<Set<String>> = container.deviceDownloads.saved

    init {
        load()
        viewModelScope.launch {
            container.events.items.collect { item ->
                when (item) {
                    StreamItem.Connected -> resync()
                    is StreamItem.Event -> (item.event as? ServerEvent.Job)?.let { upsert(it.job) }
                    is StreamItem.Disconnected -> Unit
                }
            }
        }
    }

    fun load() = viewModelScope.launch {
        _ui.update { it.copy(loading = true, error = null) }
        apiCall { container.musicApi.downloads(limit = 50) }
            .onSuccess { list -> _ui.update { it.copy(loading = false, jobs = list.items) } }
            .onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage) } }
    }

    private suspend fun resync() {
        val active = apiCall { container.musicApi.downloads(status = "active", limit = 200) }.getOrNull() ?: return
        val activeIds = active.items.map { it.id }.toSet()
        active.items.forEach { upsert(it) }
        _ui.value.jobs.filter { it.isActive && it.id !in activeIds }.forEach { stale ->
            apiCall { container.musicApi.download(stale.id) }.onSuccess { upsert(it) }
        }
    }

    private fun upsert(job: JobOut) = _ui.update { ui ->
        val parent = job.parentId
        if (parent != null) {
            val list = ui.children[parent] ?: return@update ui
            val next = if (list.any { it.id == job.id }) list.map { if (it.id == job.id) job else it } else list + job
            ui.copy(children = ui.children + (parent to next.sortedBy { it.position ?: 0 }))
        } else {
            val exists = ui.jobs.any { it.id == job.id }
            val jobs = if (exists) ui.jobs.map { if (it.id == job.id) job.withChildrenOf(it) else it } else listOf(job) + ui.jobs
            ui.copy(jobs = jobs)
        }
    }

    private fun JobOut.withChildrenOf(old: JobOut) = if (children.isEmpty()) copy(children = old.children) else this

    fun toggleExpanded(job: JobOut) {
        if (_ui.value.children.containsKey(job.id)) {
            _ui.update { it.copy(children = it.children - job.id) }
            return
        }
        viewModelScope.launch {
            apiCall { container.musicApi.download(job.id) }
                .onSuccess { detail -> _ui.update { it.copy(children = it.children + (job.id to detail.children)) } }
                .onFailure { messages.show(it.userMessage) }
        }
    }

    fun cancel(job: JobOut) = viewModelScope.launch {
        apiCall { container.musicApi.cancelDownload(job.id) }.onSuccess { upsert(it) }.onFailure { messages.show(it.userMessage) }
    }

    fun retry(job: JobOut) = viewModelScope.launch {
        apiCall { container.musicApi.retryDownload(job.id) }.onSuccess { upsert(it) }.onFailure { messages.show(it.userMessage) }
    }

    fun play(job: JobOut) {
        val songId = job.navidromeSongId ?: return
        viewModelScope.launch {
            apiCall { container.trackId(songId)?.let { container.ctx.library.item(it) as? app.dippd.rockbox.sdk.Track } ?: error(NOT_YET) }
                .onSuccess { track -> container.ctx.player.play(listOf(track)) }
                .onFailure { messages.show(NOT_YET) }
        }
    }

    fun playPlaylist(job: JobOut) {
        val playlistId = job.navidromePlaylistId ?: return
        viewModelScope.launch {
            apiCall { container.playlistId(playlistId)?.let { container.ctx.library.tracks(it) }.orEmpty() }
                .onSuccess { tracks -> if (tracks.isNotEmpty()) container.ctx.player.play(tracks) else messages.show(NOT_YET) }
                .onFailure { messages.show(it.userMessage) }
        }
    }

    fun saveToPhone(job: JobOut) = viewModelScope.launch {
        container.deviceDownloads.save(job)
            .onSuccess { messages.show("Saved to this phone") }
            .onFailure { messages.show("Couldn't save “${job.title ?: "download"}”. ${it.userMessage}") }
    }

    fun storageDenied() = messages.show("Allow storage access to save to this phone.")

    private companion object {
        const val NOT_YET = "Not in your library yet. Try again in a minute."
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(onOpenSuggestion: ((String) -> Unit)?) {
    val container = quarry()
    val vm: DownloadsViewModel = viewModel { DownloadsViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val fixes = container.rememberEnabled(PhoneFeature.FIXES)
    val features by container.features.collectAsStateWithLifecycle()
    val openSuggestion = onOpenSuggestion.takeIf { fixes }
    ShowMessages(vm.messages)

    val context = LocalContext.current
    var pendingSave by remember { mutableStateOf<JobOut?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingSave?.let { if (granted) vm.saveToPhone(it) else vm.storageDenied() }
        pendingSave = null
    }
    fun save(job: JobOut) {
        val needs = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needs) {
            pendingSave = job
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            vm.saveToPhone(job)
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Downloads") },
            actions = {
                if (!live) Tag("Reconnecting…", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(onClick = { vm.load() }) { Icon(Icons.Default.Refresh, "Reload") }
            },
        )
        if (features?.downloadsEnabled == false) {
            Text(
                DOWNLOADS_OFF,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        when {
            ui.loading && ui.jobs.isEmpty() -> LoadingBox()
            ui.error != null && ui.jobs.isEmpty() -> QuarryErrorBox(ui.error!!, onRetry = { vm.load() })
            ui.jobs.isEmpty() -> EmptyBox("No downloads yet. Find something in Search.")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(ui.jobs, key = { it.id }) { job ->
                    JobRow(job, vm, openSuggestion, saved, { save(it) })
                    ui.children[job.id]?.forEach { child ->
                        Row(Modifier.padding(start = 24.dp)) { JobRow(child, vm, openSuggestion, saved, { save(it) }) }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobRow(job: JobOut, vm: DownloadsViewModel, onOpenSuggestion: ((String) -> Unit)?, saved: Set<String>, save: (JobOut) -> Unit) {
    val playable = job.status == "done" && job.navidromeSongId != null
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = playable || job.kind == "playlist") { if (job.kind == "playlist") vm.toggleExpanded(job) else vm.play(job) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(job.title ?: job.playlist?.title ?: job.url, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(listOfNotNull(job.artist, job.source?.let { providerName(it) }, if (job.target == "device") "To phone" else null, job.username).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            StatusTag(job)
        }

        if (job.status == "running") {
            val p = job.progress
            if (p != null) LinearProgressIndicator(progress = { p.toFloat() }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            val details = listOfNotNull(
                job.stage?.takeUnless { it.equals("downloading", ignoreCase = true) }?.let { readable(it) },
                p?.let { "${(it * 100).toInt()}%" },
                job.speed?.let { formatBytes(it) + "/s" },
                job.eta?.let { formatDuration(it) + " left" },
            )
            if (details.isNotEmpty()) {
                Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        job.playlist?.let { pl ->
            Text("${pl.done} of ${pl.total} done" + (if (pl.failed > 0) " · ${pl.failed} failed" else ""), style = MaterialTheme.typography.bodySmall)
        }
        job.error?.let { ErrorText(it) }
        errorKindLabel(job.errorKind)?.let { Tag(it, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) }
        job.warning?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
            if (onOpenSuggestion != null && job.suggestionsPending > 0 && job.suggestionId != null) {
                AssistChip(onClick = { onOpenSuggestion(job.suggestionId) }, label = { Text(fixesSuggested(job.suggestionsPending), maxLines = 1) })
            }
            if (job.isActive) TextButton(onClick = { vm.cancel(job) }) { Text("Cancel") }
            if (job.canRetry) TextButton(onClick = { vm.retry(job) }) { Text("Retry") }
            if (playable) TextButton(onClick = { vm.play(job) }) { Text("Play") }
            if (job.navidromePlaylistId != null) TextButton(onClick = { vm.playPlaylist(job) }) { Text("Play playlist") }
            if (job.target == "device" && job.status == "done") {
                when {
                    job.id in saved -> Text("Saved to phone", style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
                    job.fileAvailable -> TextButton(onClick = { save(job) }) { Text("Save to phone") }
                    else -> Text("No longer on the server", style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
        }
    }
}

@Composable
private fun StatusTag(job: JobOut) {
    val c = MaterialTheme.colorScheme
    val label = jobStatusLabel(job.status)
    when (job.status) {
        "done" -> Tag(label, c.tertiaryContainer, c.onTertiaryContainer)
        "failed" -> Tag(label, c.errorContainer, c.onErrorContainer)
        "running" -> Tag(label, c.primaryContainer, c.onPrimaryContainer)
        else -> Tag(label, c.surfaceVariant, c.onSurfaceVariant)
    }
}
