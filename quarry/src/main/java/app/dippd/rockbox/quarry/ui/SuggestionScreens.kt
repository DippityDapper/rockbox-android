package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.rockbox.quarry.QuarryCore
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.data.StreamItem
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.ApplyOut
import app.dippd.rockbox.quarry.api.ApplyRequest
import app.dippd.rockbox.quarry.api.SuggestionEntryOut
import app.dippd.rockbox.quarry.api.SuggestionOut
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.ErrorBox
import app.dippd.rockbox.sdk.ui.LoadState
import app.dippd.rockbox.sdk.ui.LoadingBox
import app.dippd.rockbox.quarry.ui.MessageQueue
import app.dippd.rockbox.quarry.ui.ShowMessages
import app.dippd.rockbox.sdk.ui.Tag
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.ui.display
import app.dippd.rockbox.sdk.ui.formatTime
import app.dippd.rockbox.sdk.ui.BackButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val STATUS_FILTERS = listOf("pending", "applied", "partially_applied", "dismissed", "obsolete", "all")

class SuggestionsViewModel(private val container: QuarryCore) : ViewModel() {
    private val _state = MutableStateFlow<LoadState<List<SuggestionOut>>>(LoadState.Loading)
    val state: StateFlow<LoadState<List<SuggestionOut>>> = _state.asStateFlow()
    private val _status = MutableStateFlow("pending")
    val status: StateFlow<String> = _status.asStateFlow()

    init {
        load()
        viewModelScope.launch {
            container.events.items.collect { item ->
                val changed = item is StreamItem.Connected || (item as? StreamItem.Event)?.event is ServerEvent.Suggestion
                if (changed) load(showSpinner = false)
            }
        }
    }

    fun setStatus(s: String) {
        _status.value = s
        load()
    }

    fun load(showSpinner: Boolean = true) = viewModelScope.launch {
        if (showSpinner) _state.value = LoadState.Loading
        _state.value = apiCall { container.musicApi.suggestions(status = _status.value) }
            .fold({ LoadState.Ready(it.items) }, { LoadState.Error(it.message ?: "Failed") })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuggestionsScreen(onOpen: (String) -> Unit) {
    val container = quarry()
    val vm: SuggestionsViewModel = viewModel { SuggestionsViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Fix suggestions") }, actions = { IconButton(onClick = { vm.load() }) { Icon(Icons.Default.Refresh, "Reload") } })
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            STATUS_FILTERS.forEach { s -> FilterChip(selected = status == s, onClick = { vm.setStatus(s) }, label = { Text(s.replace('_', ' ')) }) }
        }
        when (val s = state) {
            LoadState.Loading -> LoadingBox()
            is LoadState.Error -> ErrorBox(s.message, onRetry = { vm.load() })
            is LoadState.Ready -> if (s.data.isEmpty()) EmptyBox("Nothing here. New downloads and “Suggest fixes” put suggestions in this inbox.") else
                LazyColumn(Modifier.fillMaxSize()) {
                    items(s.data, key = { it.id }) { sug ->
                        ListItem(
                            onClick = { onOpen(sug.id) },
                            supportingContent = {
                                Text(sug.fields.map { it.field }.distinct().joinToString(", ") + " · " + sug.origin + " · " + formatTime(sug.createdAt))
                            },
                            trailingContent = { AiTag(sug.aiStatus) },
                        ) { Text(sug.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
        }
    }
}

@Composable
private fun AiTag(aiStatus: String?) {
    val c = MaterialTheme.colorScheme
    when (aiStatus) {
        null -> Unit
        "queued", "running" -> Tag("AI $aiStatus", c.primaryContainer, c.onPrimaryContainer)
        "failed" -> Tag("AI failed", c.errorContainer, c.onErrorContainer)
        else -> Tag("AI $aiStatus")
    }
}

data class SuggestionDetailUi(
    val loading: Boolean = true,
    val error: String? = null,
    val suggestion: SuggestionOut? = null,
        val checked: Set<Int> = emptySet(),
    val busy: Boolean = false,
        val applied: ApplyOut? = null,
    val undone: Boolean = false,
)

class SuggestionDetailViewModel(private val container: QuarryCore, private val id: String) : ViewModel() {
    private val _ui = MutableStateFlow(SuggestionDetailUi())
    val ui: StateFlow<SuggestionDetailUi> = _ui.asStateFlow()
    val messages = MessageQueue()

    init {
        load()
        viewModelScope.launch {
            container.events.items.collect { item ->
                val e = (item as? StreamItem.Event)?.event
                if (item is StreamItem.Connected || (e is ServerEvent.Suggestion && e.data.id == id)) load()
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(5_000)
                if (_ui.value.suggestion?.aiStatus in setOf("queued", "running")) load()
            }
        }
    }

    fun load() = viewModelScope.launch {
        apiCall { container.musicApi.suggestion(id) }
            .onSuccess { s ->
                _ui.update { ui ->
                    val old = ui.suggestion
                    val checked = if (old == null) SuggestionSelection.initial(s.fields) else SuggestionSelection.merge(ui.checked, old.fields.size, s.fields)
                    ui.copy(loading = false, error = null, suggestion = s, checked = checked)
                }
            }
            .onFailure { e -> _ui.update { it.copy(loading = false, error = e.message) } }
    }

    fun toggle(index: Int) = _ui.update { ui ->
        val entries = ui.suggestion?.fields ?: return@update ui
        ui.copy(checked = SuggestionSelection.toggle(entries, ui.checked, index))
    }

    fun acceptSelected() = apply(ApplyRequest(choices = _ui.value.checked.sorted()))

    fun acceptPreTicked() = apply(ApplyRequest(choices = null))

    private fun apply(request: ApplyRequest) {
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            apiCall { container.musicApi.applySuggestion(id, request) }
                .onSuccess { out ->
                    _ui.update { it.copy(busy = false, applied = out) }
                    messages.show(if (out.applied.isEmpty()) "Nothing changed" else "Applied ${out.applied.size} tag(s)")
                    load()
                }
                .onFailure { e -> _ui.update { it.copy(busy = false) }; messages.show(e.message ?: "Failed") }
        }
    }

    fun dismiss() {
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            apiCall { container.musicApi.dismissSuggestion(id) }
                .onSuccess { messages.show("Ignored"); _ui.update { it.copy(busy = false) }; load() }
                .onFailure { e -> _ui.update { it.copy(busy = false) }; messages.show(e.message ?: "Failed") }
        }
    }

    fun undo() {
        val changeId = _ui.value.applied?.changeId ?: return
        viewModelScope.launch {
            apiCall { container.musicApi.undoChange(changeId) }
                .onSuccess { _ui.update { it.copy(undone = true) }; messages.show("Old tags restored") }
                .onFailure { messages.show(it.message ?: "Undo failed") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuggestionDetailScreen(id: String, onBack: () -> Unit) {
    val container = quarry()
    val vm: SuggestionDetailViewModel = viewModel(key = "suggestion-$id") { SuggestionDetailViewModel(container, id) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    ShowMessages(vm.messages)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Suggested fixes") }, navigationIcon = { BackButton(onBack) })
        val s = ui.suggestion
        when {
            ui.loading -> LoadingBox()
            s == null -> ErrorBox(ui.error ?: "Not found", onRetry = { vm.load() })
            else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                item { Header(s) }
                val pending = s.status == "pending"
                itemsIndexed(s.fields) { index, entry ->
                    EntryRow(entry, checked = index in ui.checked, enabled = pending && !ui.busy, onToggle = { vm.toggle(index) })
                    HorizontalDivider()
                }
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (pending) {
                            Button(onClick = { vm.acceptSelected() }, enabled = !ui.busy && ui.checked.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                                Text("Accept selected (${ui.checked.size})")
                            }
                            OutlinedButton(onClick = { vm.acceptPreTicked() }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text("Accept all pre-ticked") }
                            TextButton(onClick = { vm.dismiss() }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text("Ignore") }
                        } else if (s.status == "obsolete") {
                            Text("Obsolete: the file was deleted or moved after this was suggested.")
                        } else {
                            Text("Status: ${s.status.replace('_', ' ')}" + (s.decidedBy?.let { " by $it" } ?: "") + (s.decidedAt?.let { ", ${formatTime(it)}" } ?: ""))
                        }
                        val applied = ui.applied
                        if (applied?.changeId != null) {
                            if (ui.undone) Text("Undone: the old tags are back.")
                            else OutlinedButton(onClick = { vm.undo() }, modifier = Modifier.fillMaxWidth()) { Text("Undo these changes") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(s: SuggestionOut) {
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(s.fileName, style = MaterialTheme.typography.titleMedium)
        s.rawTitle?.let { Text("Original title: $it", style = MaterialTheme.typography.bodySmall) }
        s.uploader?.let { Text("Uploader: $it", style = MaterialTheme.typography.bodySmall) }
        s.sourceUrl?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        when (s.aiStatus) {
            "queued", "running" -> {
                Text("The AI is still looking (${s.aiStatus}); its ideas will appear here.", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            "failed" -> Text("AI failed: ${s.aiError ?: "unknown error"}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Text("Tick at most one suggestion per field.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun EntryRow(entry: SuggestionEntryOut, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val style = if (entry.verified) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic)
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onToggle).padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() }, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.field, style = MaterialTheme.typography.labelLarge, color = c.primary)
            Text("${entry.current.display()}  →  ${entry.suggested.display()}", style = style, color = if (entry.verified) c.onSurface else c.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Tag(entry.source, if (entry.source == "ai") c.primaryContainer else c.secondaryContainer, if (entry.source == "ai") c.onPrimaryContainer else c.onSecondaryContainer)
                Tag("${(entry.confidence * 100).toInt()}%", c.surfaceVariant, c.onSurfaceVariant)
                if (!entry.verified) Tag("not verified", c.errorContainer, c.onErrorContainer)
            }
            entry.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (entry.also.isNotEmpty()) Text("Also sets " + entry.also.entries.joinToString("; ") { "${it.key} = ${it.value.display()}" }, style = MaterialTheme.typography.bodySmall)
        }
    }
}
