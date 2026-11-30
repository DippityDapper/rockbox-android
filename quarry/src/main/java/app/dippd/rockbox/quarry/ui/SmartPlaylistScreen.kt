package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.api.SmartPlaylistIn
import app.dippd.rockbox.quarry.api.SmartRule
import app.dippd.rockbox.quarry.ui.LocalShowMessage
import app.dippd.rockbox.quarry.ui.UiMessage
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.ui.BackButton
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

private data class RuleDraft(val field: String = "genre", val operator: String = "is", val value: String = "", val value2: String = "")

private val FIELD_LABELS = listOf(
    "genre" to "Genre", "artist" to "Artist", "album" to "Album", "title" to "Title", "year" to "Year",
    "rating" to "Rating", "loved" to "Liked", "playcount" to "Play count", "lastplayed" to "Last played",
    "dateadded" to "Date added", "duration" to "Length (s)", "bpm" to "BPM", "filetype" to "File type",
)
private val NUMERIC = setOf("year", "rating", "playcount", "duration", "bpm")
private val DATES = setOf("lastplayed", "dateadded")

private fun operatorsFor(field: String): List<Pair<String, String>> = when {
    field == "loved" -> listOf("is" to "is")
    field in NUMERIC -> listOf("is" to "is", "gt" to "more than", "lt" to "less than", "inTheRange" to "between")
    field in DATES -> listOf("inTheLast" to "in the last", "notInTheLast" to "not in the last")
    else -> listOf("is" to "is", "contains" to "contains", "isNot" to "is not", "startsWith" to "starts with")
}

private fun RuleDraft.toRule(): SmartRule {
    fun num(s: String): JsonElement = s.trim().toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(s.trim())
    val v: JsonElement = when {
        field == "loved" -> JsonPrimitive(value.trim().lowercase() != "false")
        operator == "inTheRange" -> JsonArray(listOf(num(value), num(value2)))
        field in NUMERIC || field in DATES -> num(value)
        else -> JsonPrimitive(value.trim())
    }
    return SmartRule(field, operator, v)
}

private val PRESETS = listOf(
    "Liked songs" to listOf(RuleDraft("loved", "is", "true")),
    "Added in the last 30 days" to listOf(RuleDraft("dateadded", "inTheLast", "30")),
    "Highly rated" to listOf(RuleDraft("rating", "gt", "3")),
    "Never played" to listOf(RuleDraft("playcount", "is", "0")),
    "From the 90s" to listOf(RuleDraft("year", "inTheRange", "1990", "1999")),
    "Not heard in a while" to listOf(RuleDraft("lastplayed", "notInTheLast", "90"), RuleDraft("playcount", "gt", "2")),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartPlaylistScreen(onBack: () -> Unit) {
    val container = quarry()
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val me by container.me.collectAsStateWithLifecycle()
    val failed by container.meFailed.collectAsStateWithLifecycle()
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) { if (container.me.value == null) container.refreshMe() }
    val libraries = me?.libraries.orEmpty().filter { it.writable }
    var name by remember { mutableStateOf("") }
    var chosenLibrary by remember { mutableStateOf<Int?>(null) }
    val libraryId = chosenLibrary?.takeIf { id -> libraries.any { it.id == id } } ?: libraries.firstOrNull()?.id
    var matchAll by remember { mutableStateOf(true) }
    var sort by remember { mutableStateOf("random") }
    var limit by remember { mutableStateOf("100") }
    val rules = remember { mutableStateListOf(RuleDraft()) }
    var saving by remember { mutableStateOf(false) }

    Scaffold(topBar = { TopAppBar(title = { Text("New smart playlist") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Start from", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PRESETS) { (label, preset) ->
                    AssistChip(onClick = { if (name.isBlank()) name = label; rules.clear(); rules.addAll(preset) }, label = { Text(label) })
                }
            }
            OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            if (libraries.size > 1) {
                Text("Save in library", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    libraries.forEach { lib ->
                        FilterChip(selected = libraryId == lib.id, onClick = { chosenLibrary = lib.id }, label = { Text(lib.name, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Songs matching", Modifier.align(Alignment.CenterVertically))
                FilterChip(selected = matchAll, onClick = { matchAll = true }, label = { Text("all rules") })
                FilterChip(selected = !matchAll, onClick = { matchAll = false }, label = { Text("any rule") })
            }
            rules.forEachIndexed { i, rule ->
                RuleRow(rule, onChange = { rules[i] = it }, onRemove = { if (rules.size > 1) rules.removeAt(i) })
            }
            TextButton(onClick = { rules.add(RuleDraft()) }) {
                Icon(Icons.Default.Add, null)
                Text("Add a rule", Modifier.padding(start = 4.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Picker("Order", listOf("random" to "Random", "playcount" to "Most played", "dateadded" to "Newest added", "rating" to "Highest rated", "year" to "Year", "title" to "Title"), sort, Modifier.weight(1f)) { sort = it }
                OutlinedTextField(value = limit, onValueChange = { limit = it.filter { c -> c.isDigit() }.take(4) }, singleLine = true,
                    label = { Text("At most") }, modifier = Modifier.weight(1f))
            }
            Button(
                enabled = !saving && name.isNotBlank() && libraryId != null && rules.all { it.value.isNotBlank() || it.field == "loved" },
                onClick = {
                    saving = true
                    scope.launch {
                        val body = SmartPlaylistIn(
                            libraryId = libraryId!!, name = name.trim(), match = if (matchAll) "all" else "any",
                            rules = rules.map { it.toRule() }, sort = sort,
                            order = if (sort in setOf("title", "year")) "asc" else "desc", limit = limit.toIntOrNull(),
                        )
                        apiCall { container.musicApi.saveSmartPlaylist(body) }
                            .onSuccess { showMessage(UiMessage("Saved. It shows up in Playlists after the server's next scan.")); onBack() }
                            .onFailure { showMessage(UiMessage(it.userMessage)) }
                        saving = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }
            when {
                me == null && failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    ErrorText("Couldn't load your libraries.", Modifier.weight(1f))
                    TextButton(onClick = { attempt++ }) { Text("Try again") }
                }
                me == null -> Text("Loading your libraries…", style = MaterialTheme.typography.bodySmall)
                libraries.isEmpty() -> ErrorText("You have no library you can add playlists to.")
            }
        }
    }
}

@Composable
private fun RuleRow(rule: RuleDraft, onChange: (RuleDraft) -> Unit, onRemove: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Picker("Field", FIELD_LABELS, rule.field, Modifier.weight(1f)) { f -> onChange(RuleDraft(f, operatorsFor(f).first().first, if (f == "loved") "true" else "")) }
            Picker("", operatorsFor(rule.field), rule.operator, Modifier.weight(1f)) { onChange(rule.copy(operator = it)) }
            IconButton(onClick = onRemove) { Icon(Icons.Default.Close, "Remove rule") }
        }
        if (rule.field != "loved") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = rule.value, onValueChange = { onChange(rule.copy(value = it)) }, singleLine = true,
                    label = { Text(if (rule.field in DATES) "Days" else "Value") }, modifier = Modifier.weight(1f))
                if (rule.operator == "inTheRange") {
                    OutlinedTextField(value = rule.value2, onValueChange = { onChange(rule.copy(value2 = it)) }, singleLine = true,
                        label = { Text("and") }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Picker(label: String, options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        Text(
            options.firstOrNull { it.first == selected }?.second ?: selected,
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { open = true }.padding(vertical = 8.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { onSelect(value); open = false }) }
        }
    }
}
