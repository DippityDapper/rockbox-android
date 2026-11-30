package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.rockbox.quarry.QuarryCore
import app.dippd.rockbox.quarry.api.TagsPatch
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.quarry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val savedChange: String? = null,
)

class SongActionsViewModel(private val container: QuarryCore) : ViewModel() {
    val messages = MessageQueue()

    private val _editor = MutableStateFlow<TagEditorState?>(null)
    val editor: StateFlow<TagEditorState?> = _editor.asStateFlow()

    fun openEditor(song: SongRef) {
        _editor.value = TagEditorState(song)
        viewModelScope.launch {
            apiCall { container.musicApi.tags(song.id) }
                .onSuccess { tags ->
                    val values = EDITOR_FIELDS.associateWith { field -> tags.tags[field].asText() }
                    _editor.value = TagEditorState(song, loading = false, original = values, values = values, writable = tags.writable != false)
                }
                .onFailure { e -> _editor.update { it?.copy(loading = false, error = e.userMessage) } }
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
                if (field in INT_FIELDS) value.trim().toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(value.trim())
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
                    container.songsChanged(listOf(state.song.id))
                    val changeId = out.changeId
                    if (changeId != null) {
                        _editor.update { it?.copy(saving = false, savedChange = changeId) }
                    } else {
                        closeEditor()
                        messages.show("Tags saved")
                    }
                }
                .onFailure { e -> _editor.update { it?.copy(saving = false, error = e.userMessage) } }
        }
    }

    fun undo() {
        val state = _editor.value ?: return
        val changeId = state.savedChange ?: return
        _editor.update { it?.copy(saving = true, error = null) }
        viewModelScope.launch {
            apiCall { container.musicApi.undoChange(changeId) }
                .onSuccess {
                    container.songsChanged(listOf(state.song.id))
                    closeEditor()
                    messages.show("Old tags restored")
                }
                .onFailure { e -> _editor.update { it?.copy(saving = false, error = e.userMessage) } }
        }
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
    editor?.let { state -> if (state.savedChange != null) SavedDialog(state, vm) else TagEditorDialog(state, vm) }
}

@Composable
private fun SavedDialog(state: TagEditorState, vm: SongActionsViewModel) {
    AlertDialog(
        onDismissRequest = { vm.closeEditor() },
        title = { Text("Tags saved") },
        text = state.error?.let { { ErrorText(it) } },
        confirmButton = { TextButton(onClick = { vm.closeEditor() }, enabled = !state.saving) { Text("Done") } },
        dismissButton = { TextButton(onClick = { vm.undo() }, enabled = !state.saving) { Text(if (state.saving) "Undoing…" else "Undo") } },
    )
}

@Composable
private fun TagEditorDialog(state: TagEditorState, vm: SongActionsViewModel) {
    AlertDialog(
        onDismissRequest = { vm.closeEditor() },
        title = { Text("Edit tags") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                when {
                    state.loading -> Text("Loading tags…")
                    else -> {
                        if (!state.writable) Text("You can't edit this library.", color = MaterialTheme.colorScheme.error)
                        EDITOR_FIELDS.forEach { field ->
                            OutlinedTextField(
                                value = state.values[field].orEmpty(),
                                onValueChange = { vm.editField(field, it) },
                                label = { Text(fieldLabel(field), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                enabled = state.writable && !state.saving,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            )
                        }
                        Text("Leave a field empty to remove that tag.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                state.error?.let { ErrorText(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.saveTags() }, enabled = !state.loading && !state.saving && state.writable) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { vm.closeEditor() }) { Text("Cancel") } },
    )
}
