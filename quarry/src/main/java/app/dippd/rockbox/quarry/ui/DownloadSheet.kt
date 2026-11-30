package app.dippd.rockbox.quarry.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.api.DownloadRequest
import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.quarry.api.LibraryOut
import app.dippd.rockbox.quarry.api.SearchResultOut
import app.dippd.rockbox.sdk.ui.Tag
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.ui.songCount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface DownloadTarget {
    data class FromResult(val result: SearchResultOut) : DownloadTarget

    data class FromLink(val url: String, val title: String?, val isPlaylist: Boolean) : DownloadTarget

    data class FromShare(val text: String) : DownloadTarget
}

data class DownloadSheetUi(
    val title: String,
    val subtitle: String? = null,
    val isCollection: Boolean = false,
    val snippet: Boolean = false,
    val inLibrary: Boolean = false,
    val libraries: List<LibraryOut> = emptyList(),
    val libraryId: Int? = null,
    val librariesLoaded: Boolean = false,
    val target: String = "library",
    val createPlaylist: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
)

class DownloadSheetViewModel(private val container: QuarryCore, private val target: DownloadTarget) : ViewModel() {
    private val _ui = MutableStateFlow(initialUi())
    val ui: StateFlow<DownloadSheetUi> = _ui.asStateFlow()

    private val _done = MutableStateFlow<JobOut?>(null)
    val done: StateFlow<JobOut?> = _done.asStateFlow()

    init {
        viewModelScope.launch {
            container.me.collect { me ->
                if (me == null) {
                    container.refreshMe().onFailure { e -> _ui.update { it.copy(librariesLoaded = true, error = it.error ?: e.userMessage) } }
                    return@collect
                }
                val writable = me.libraries.filter { it.writable }
                _ui.update { ui ->
                    ui.copy(
                        libraries = writable,
                        librariesLoaded = true,
                        libraryId = ui.libraryId?.takeIf { id -> writable.any { it.id == id } } ?: writable.firstOrNull()?.id,
                    )
                }
            }
        }
        if (target is DownloadTarget.FromShare) lookUpSharedLink(target.text)
    }

    private fun initialUi(): DownloadSheetUi = when (target) {
        is DownloadTarget.FromResult -> DownloadSheetUi(
            title = target.result.title,
            subtitle = target.result.artists.joinToString(", ").ifBlank { target.result.uploader },
            isCollection = target.result.isCollection,
            snippet = target.result.snippet,
            inLibrary = target.result.inLibrary.isNotEmpty(),
        )
        is DownloadTarget.FromLink -> DownloadSheetUi(title = target.title ?: target.url, subtitle = target.url, isCollection = target.isPlaylist)
        is DownloadTarget.FromShare -> DownloadSheetUi(title = "Shared link", subtitle = target.text)
    }

    private fun lookUpSharedLink(text: String) = viewModelScope.launch {
        _ui.update { it.copy(subtitle = "Looking up the link…") }
        apiCall { container.musicApi.resolve(text) }
            .onSuccess { r ->
                val track = r.track
                _ui.update {
                    if (r.kind == "playlist") it.copy(title = r.title ?: "Playlist", subtitle = listOfNotNull(songCount(r.entries.size), r.uploader).joinToString(" · "), isCollection = true)
                    else it.copy(title = track?.title ?: r.title ?: "Song", subtitle = track?.artists?.joinToString(", ")?.ifBlank { null } ?: track?.uploader ?: r.uploader,
                        snippet = track?.snippet == true, inLibrary = track?.inLibrary?.isNotEmpty() == true)
                }
            }
            .onFailure { _ui.update { it.copy(subtitle = text, error = "Couldn't look up this link. You can still try downloading it.") } }
    }

    fun setTarget(t: String) = _ui.update { it.copy(target = t, error = null) }
    fun setLibrary(id: Int) = _ui.update { it.copy(libraryId = id) }
    fun setCreatePlaylist(v: Boolean) = _ui.update { it.copy(createPlaylist = v) }
    fun storageDenied() = _ui.update { it.copy(error = "Allow storage access to save to this phone.") }

    fun submit() {
        val ui = _ui.value
        if (container.features.value?.downloadsEnabled == false) {
            _ui.update { it.copy(error = DOWNLOADS_OFF) }
            return
        }
        if (ui.target == "library" && ui.libraryId == null) {
            _ui.update { it.copy(error = "No library you can add to. Ask an admin or save to this phone.") }
            return
        }
        val url = when (target) {
            is DownloadTarget.FromResult -> target.result.url
            is DownloadTarget.FromLink -> target.url
            is DownloadTarget.FromShare -> target.text
        }
        val request = DownloadRequest(
            url = url,
            libraryId = if (ui.target == "library") ui.libraryId else null,
            target = ui.target,
            createPlaylist = ui.createPlaylist && ui.target == "library",
        )
        _ui.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            apiCall { container.musicApi.createDownload(request) }
                .onSuccess { job ->
                    if (target is DownloadTarget.FromResult) container.watchPreview(target.result.url, job)
                    if (job.target == "device") container.deviceDownloads.watch(job)
                    _done.value = job
                }
                .onFailure { e -> _ui.update { it.copy(busy = false, error = e.userMessage) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(target: DownloadTarget, key: String, onDismiss: () -> Unit, onQueued: (JobOut) -> Unit) {
    val container = quarry()
    val vm: DownloadSheetViewModel = viewModel(key = key) { DownloadSheetViewModel(container, target) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val features by container.features.collectAsStateWithLifecycle()
    val allowed = features?.downloadsEnabled != false
    LaunchedEffect(done) { done?.let { onQueued(it) } }

    val context = LocalContext.current
    val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) vm.submit() else vm.storageDenied() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(ui.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            ui.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            if (ui.inLibrary) Tag("In library", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
            if (ui.snippet) {
                androidx.compose.material3.Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(androidx.compose.material.icons.Icons.Default.Info, contentDescription = null)
                        Text(
                            "Only a 30-second clip is available. An admin can add a SoundCloud login.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            Text("Save to", style = MaterialTheme.typography.titleSmall)
            TargetOption("Server library", selected = ui.target == "library") { vm.setTarget("library") }
            TargetOption("This phone", selected = ui.target == "device") { vm.setTarget("device") }

            if (ui.target == "library") LibraryPicker(ui.libraries, ui.libraryId, ui.librariesLoaded, { vm.setLibrary(it) })
            if (ui.isCollection && ui.target == "library") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Also make a playlist", Modifier.weight(1f))
                    Switch(checked = ui.createPlaylist, onCheckedChange = { vm.setCreatePlaylist(it) })
                }
            }
            if (ui.isCollection) Text("Songs download one at a time.", style = MaterialTheme.typography.bodySmall)

            val error = ui.error ?: DOWNLOADS_OFF.takeIf { !allowed }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Button(
                onClick = { if (ui.target == "device" && needsPermission) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else vm.submit() },
                enabled = !ui.busy && allowed,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) { Text(if (ui.busy) "Queueing…" else "Download") }
        }
    }
}

@Composable
private fun TargetOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LibraryPicker(libraries: List<LibraryOut>, selectedId: Int?, loaded: Boolean, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selected = libraries.firstOrNull { it.id == selectedId }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Library:", Modifier.padding(end = 8.dp))
        OutlinedButton(onClick = { open = true }, enabled = libraries.isNotEmpty()) {
            Text(
                selected?.name ?: when {
                    !loaded -> "Loading…"
                    libraries.isEmpty() -> "None available"
                    else -> "Choose"
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            libraries.forEach { lib ->
                DropdownMenuItem(text = { Text(lib.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, onClick = { onSelect(lib.id); open = false })
            }
        }
    }
}
