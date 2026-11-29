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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.rockbox.quarry.QuarryCore
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.DownloadRequest
import app.dippd.rockbox.quarry.api.JobOut
import app.dippd.rockbox.quarry.api.LibraryOut
import app.dippd.rockbox.quarry.api.SearchResultOut
import app.dippd.rockbox.sdk.ui.Tag
import app.dippd.rockbox.quarry.quarry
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
            if (container.me.value == null) container.refreshMe()
            val writable = container.me.value?.libraries.orEmpty().filter { it.writable }
            _ui.update { it.copy(libraries = writable, libraryId = writable.firstOrNull()?.id) }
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
                    if (r.kind == "playlist") it.copy(title = r.title ?: "Playlist", subtitle = "${r.entries.size} tracks" + (r.uploader?.let { u -> " · $u" } ?: ""), isCollection = true)
                    else it.copy(title = track?.title ?: r.title ?: "Track", subtitle = track?.artists?.joinToString(", ")?.ifBlank { null } ?: track?.uploader ?: r.uploader,
                        snippet = track?.snippet == true, inLibrary = track?.inLibrary?.isNotEmpty() == true)
                }
            }
            .onFailure { e -> _ui.update { it.copy(subtitle = text, error = "Couldn't look up the link (${e.message}). You can still try to download it.") } }
    }

    fun setTarget(t: String) = _ui.update { it.copy(target = t, error = null) }
    fun setLibrary(id: Int) = _ui.update { it.copy(libraryId = id) }
    fun setCreatePlaylist(v: Boolean) = _ui.update { it.copy(createPlaylist = v) }

    fun submit() {
        val ui = _ui.value
        if (ui.target == "library" && ui.libraryId == null) {
            _ui.update { it.copy(error = "You have no writable library. Ask an admin, or download to this phone.") }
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
                    if (job.target == "device") container.deviceDownloads.watch(job.id)
                    _done.value = job
                }
                .onFailure { e -> _ui.update { it.copy(busy = false, error = e.message) } }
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
    LaunchedEffect(done) { done?.let(onQueued) }

    val context = LocalContext.current
    val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) vm.submit() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(ui.title, style = MaterialTheme.typography.titleLarge)
            ui.subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 3) }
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
                            "SoundCloud Go+ track: only a 30-second clip is available. Downloading it fails unless an admin " +
                                "adds a SoundCloud login (Admin → Cookies) or allows clips.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            Text("Save to", style = MaterialTheme.typography.titleSmall)
            TargetOption("Server library (shows up in Navidrome)", selected = ui.target == "library") { vm.setTarget("library") }
            TargetOption("This phone (Music/Rockbox)", selected = ui.target == "device") { vm.setTarget("device") }

            if (ui.target == "library") LibraryPicker(ui.libraries, ui.libraryId, { vm.setLibrary(it) })
            if (ui.isCollection && ui.target == "library") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Also create a Navidrome playlist", Modifier.weight(1f))
                    Switch(checked = ui.createPlaylist, onCheckedChange = { vm.setCreatePlaylist(it) })
                }
            }
            if (ui.isCollection) Text("Playlist tracks download one at a time, about 20 s apart.", style = MaterialTheme.typography.bodySmall)

            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { if (ui.target == "device" && needsPermission) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else vm.submit() },
                enabled = !ui.busy,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) { Text(if (ui.busy) "Queueing…" else "Download") }
        }
    }
}

@Composable
private fun TargetOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@Composable
private fun LibraryPicker(libraries: List<LibraryOut>, selectedId: Int?, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val selected = libraries.firstOrNull { it.id == selectedId }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Library:", Modifier.padding(end = 8.dp))
        OutlinedButton(onClick = { open = true }, enabled = libraries.isNotEmpty()) {
            Text(selected?.name ?: if (libraries.isEmpty()) "No writable library" else "Choose")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            libraries.forEach { lib ->
                DropdownMenuItem(text = { Text(lib.name) }, onClick = { onSelect(lib.id); open = false })
            }
        }
    }
}
