package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.rockbox.quarry.QuarryCore
import app.dippd.rockbox.quarry.api.ApiException
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.TagsPatch
import app.dippd.rockbox.quarry.ui.MessageQueue
import app.dippd.rockbox.quarry.ui.ShowMessages
import app.dippd.rockbox.quarry.quarry
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

data class SongRef(val id: String, val title: String)

private val EDITOR_FIELDS = listOf("title", "artist", "album", "albumartist", "genre", "date", "tracknumber", "discnumber")
private val INT_FIELDS = setOf("tracknumber", "discnumber")

data class TagEditorState(
    val song: SongRef,
    val loading: Boolean = true,
    val original: Map<String, String> = emptyMap(),
    val values: Map<String, String> = emptyMap(),
    val writable: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null,
)

class SongActionsViewModel(private val container: QuarryCore) : ViewModel() {
    val messages = MessageQueue()

    private val _openSuggestion = Channel<String>(Channel.BUFFERED)
    val openSuggestion = _openSuggestion.receiveAsFlow()

    private val _deleted = MutableStateFlow<Set<String>>(emptySet())
    val deleted: StateFlow<Set<String>> = _deleted.asStateFlow()

    private val _editor = MutableStateFlow<TagEditorState?>(null)
    val editor: StateFlow<TagEditorState?> = _editor.asStateFlow()

    fun suggestFixes(song: SongRef) = viewModelScope.launch {
        messages.show("Looking for fixes…")
        apiCall { container.musicApi.suggestFixes(song.id) }
            .onSuccess { _openSuggestion.send(it.id) }
            .onFailure { e ->
                val text = if ((e as? ApiException)?.code == "nothing_to_fix") "No fixes found for “${song.title}”" else e.message ?: "Failed"
                messages.show(text)
            }
    }

    fun delete(song: SongRef) = viewModelScope.launch {
        apiCall { container.musicApi.deleteSong(song.id) }
            .onSuccess {
                _deleted.update { it + song.id }
                messages.show("Deleted “${song.title}”")
            }
            .onFailure { messages.show(it.message ?: "Delete failed") }
    }

    fun openEditor(song: SongRef) {
        _editor.value = TagEditorState(song)
        viewModelScope.launch {
            apiCall { container.musicApi.tags(song.id) }
                .onSuccess { tags ->
                    val values = EDITOR_FIELDS.associateWith { field -> tags.tags[field].asText() }
                    _editor.value = TagEditorState(song, loading = false, original = values, values = values, writable = tags.writable != false)
                }
                .onFailure { e -> _editor.update { it?.copy(loading = false, error = e.message) } }
        }
    }

    fun editField(field: String, value: String) = _editor.update { it?.copy(values = it.values + (field to value)) }

    fun closeEditor() {
        _editor.value = null
    }

    fun saveTags() {
        val state = _editor.value ?: return
        val changes: Map<String, JsonElement> = state.values
            .filter { (field, value) -> value != state.original[field] }
            .mapValues { (field, value) ->
                if (field in INT_FIELDS) value.trim().toIntOrNull()?.let(::JsonPrimitive) ?: JsonPrimitive(value.trim())
                else JsonPrimitive(value.trim())
            }
        if (changes.isEmpty()) {
            closeEditor()
            return
        }
        _editor.update { it?.copy(saving = true, error = null) }
        viewModelScope.launch {
            apiCall { container.musicApi.patchTags(state.song.id, TagsPatch(changes)) }
                .onSuccess { out ->
                    closeEditor()
                    val changeId = out.changeId
                    if (changeId != null) messages.show("Tags saved", "Undo") { undo(changeId) } else messages.show("Tags saved")
                }
                .onFailure { e -> _editor.update { it?.copy(saving = false, error = e.message) } }
        }
    }

    fun undo(changeId: String) = viewModelScope.launch {
        apiCall { container.musicApi.undoChange(changeId) }
            .onSuccess { messages.show("Old tags restored") }
            .onFailure { messages.show(it.message ?: "Undo failed") }
    }

    private fun JsonElement?.asText(): String = when (this) {
        null, JsonNull -> ""
        is JsonArray -> joinToString("; ") { it.jsonPrimitive.content }
        is JsonPrimitive -> content
        else -> toString()
    }
}

@Composable
fun TagEditorScreen(song: SongRef, onClose: () -> Unit) {
    val container = quarry()
    val vm: SongActionsViewModel = viewModel(key = "tags-${song.id}") { SongActionsViewModel(container).also { it.openEditor(song) } }
    val editor by vm.editor.collectAsStateWithLifecycle()
    ShowMessages(vm.messages)
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(editor) {
        if (editor != null) opened = true
        if (opened && editor == null) onClose()
    }
    editor?.let { state -> TagEditorDialog(state, vm) }
}

@Composable
private fun TagEditorDialog(state: TagEditorState, vm: SongActionsViewModel) {
    AlertDialog(
        onDismissRequest = { vm.closeEditor() },
        title = { Text("Edit tags") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                when {
                    state.loading -> Text("Reading tags from the file…")
                    else -> {
                        if (!state.writable) Text("This song's library is read-only for you.", color = MaterialTheme.colorScheme.error)
                        EDITOR_FIELDS.forEach { field ->
                            OutlinedTextField(
                                value = state.values[field].orEmpty(),
                                onValueChange = { vm.editField(field, it) },
                                label = { Text(field) },
                                singleLine = true,
                                enabled = state.writable && !state.saving,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            )
                        }
                        Text("Leave a field empty to remove that tag.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.saveTags() }, enabled = !state.loading && !state.saving && state.writable) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { vm.closeEditor() }) { Text("Cancel") } },
    )
}
