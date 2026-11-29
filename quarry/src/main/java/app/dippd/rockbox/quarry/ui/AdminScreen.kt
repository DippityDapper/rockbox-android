package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.rockbox.quarry.api.EvalOut
import app.dippd.rockbox.quarry.api.EvalSummary
import app.dippd.rockbox.sdk.ui.LoadState
import app.dippd.rockbox.quarry.ui.ShowMessages
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.ui.formatBytes
import app.dippd.rockbox.sdk.ui.formatTime

private val PROVIDERS = listOf("ollama", "openai_compatible", "anthropic")
private val MODES = listOf("off", "when_unsure", "every_song")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(onSettings: () -> Unit) {
    val container = quarry()
    val vm: AdminViewModel = viewModel { AdminViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    ShowMessages(vm.messages)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Admin") }, actions = { TextButton(onClick = onSettings) { Text("Settings") } })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            YtdlpCard(ui, vm)
            CookiesCard(ui)
            AiSettingsCard(ui, vm)
            ModelsCard(ui, vm)
            EvalCard(ui, vm)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun <T> LoadStateContent(state: LoadState<T>, content: @Composable (T) -> Unit) {
    when (state) {
        LoadState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
        is LoadState.Error -> Text(state.message, color = MaterialTheme.colorScheme.error)
        is LoadState.Ready -> content(state.data)
    }
}

@Composable
private fun YtdlpCard(ui: AdminUi, vm: AdminViewModel) = Section("yt-dlp and Deno") {
    LoadStateContent(ui.ytdlp) { s ->
        Text("yt-dlp ${s.ytdlp.version ?: "?"} · Deno ${s.deno.version ?: "?"}")
        Text(
            "Auto-update ${if (s.config.enabled) "on" else "off"}, ${s.config.channel} channel, every ${s.config.intervalHours ?: "?"} h (Deno every ${s.config.denoIntervalHours ?: "?"} h)",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.updateNow("yt-dlp") }, enabled = !ui.updateRunning) { Text(if (ui.updating == "yt-dlp") "Updating…" else "Update yt-dlp now") }
            OutlinedButton(onClick = { vm.updateNow("deno") }, enabled = !ui.updateRunning) { Text(if (ui.updating == "deno") "Updating…" else "Deno") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = ui.force, onCheckedChange = { vm.setForce(it) })
            Text("Force (reinstall even if current)", style = MaterialTheme.typography.bodySmall)
        }
        if (ui.updateRunning) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Update check running on the server…", style = MaterialTheme.typography.bodySmall)
        }
        ui.lastUpdate?.let { Text("Last result: ${it.component} ${it.result}: ${it.message}", style = MaterialTheme.typography.bodySmall) }

        var showAll by remember { mutableStateOf(false) }
        Text("History", style = MaterialTheme.typography.titleSmall)
        (if (showAll) s.history else s.history.take(5)).forEach { h ->
            Text(
                "${formatTime(h.checkedAt)}  ${h.component}  ${h.fromVersion ?: "?"} → ${h.toVersion ?: "?"}  ${h.result}" + (h.message?.let { "\n  $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (s.history.size > 5) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show less" else "Show all ${s.history.size}") }
    }
}

@Composable
private fun CookiesCard(ui: AdminUi) = Section("Logins (cookies)") {
    LoadStateContent(ui.cookies) { c ->
        Text(
            if (c.youtube.present) "YouTube cookies: present (updated ${formatTime(c.youtube.updatedAt)}" + (c.youtube.uploadedAt?.let { ", uploaded ${formatTime(it)}" } ?: "") + ")"
            else "YouTube cookies: none. Age-restricted and some music videos will fail with error_kind=auth.",
        )
        Text(if (c.soundcloudToken) "SoundCloud token: set (full Go+ tracks)" else "SoundCloud token: not set (Go+ tracks are 30-s clips)")
        Text("Upload: PUT /v1/admin/cookies/youtube (multipart) and PUT /v1/admin/soundcloud-token; not in this app.", style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiSettingsCard(ui: AdminUi, vm: AdminViewModel) = Section("AI settings") {
    val form = ui.aiForm
    val saved = ui.ai
    if (form == null || saved == null) {
        val error = ui.aiError
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error) else LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        AiSettingsForm(ui, form, saved, vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiSettingsForm(ui: AdminUi, form: AiForm, saved: app.dippd.rockbox.quarry.api.AiSettingsOut, vm: AdminViewModel) {
    Text("Provider", style = MaterialTheme.typography.labelLarge)
    Choice(PROVIDERS, form.provider) { v -> vm.editAi { copy(provider = v) } }
    Text("Mode", style = MaterialTheme.typography.labelLarge)
    Choice(MODES, form.mode) { v -> vm.editAi { copy(mode = v) } }
    Field("Model", form.model, Modifier.fillMaxWidth()) { v -> vm.editAi { copy(model = v) } }
    Field("Base URL (empty = provider default)", form.baseUrl, Modifier.fillMaxWidth()) { v -> vm.editAi { copy(baseUrl = v) } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("Timeout s", form.timeoutS, Modifier.weight(1f), number = true) { v -> vm.editAi { copy(timeoutS = v) } }
        Field("Daily cloud cap", form.dailyCloudCap, Modifier.weight(1f), number = true) { v -> vm.editAi { copy(dailyCloudCap = v) } }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("keep_alive", form.keepAlive, Modifier.weight(1f)) { v -> vm.editAi { copy(keepAlive = v) } }
        Field("num_ctx", form.numCtx, Modifier.weight(1f), number = true) { v -> vm.editAi { copy(numCtx = v) } }
    }
    if (form.provider != "ollama") {
        val stored = saved.apiKeys[form.provider] == true
        OutlinedSecureTextField(
            state = vm.apiKey,
            label = { Text("API key for ${form.provider}") },
            placeholder = { Text(if (stored) "stored (leave empty to keep)" else "not set") },
            modifier = Modifier.fillMaxWidth(),
        )
        if (stored && form.provider == saved.provider) TextButton(onClick = { vm.removeApiKey() }) { Text("Remove stored key") }
    }
    ui.aiError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = { vm.saveAi() }, enabled = !ui.aiSaving) { Text(if (ui.aiSaving) "Saving…" else "Save") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choice(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, o ->
            SegmentedButton(selected = o == selected, onClick = { onSelect(o) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) {
                Text(o.replace('_', ' '), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier, number: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
    )
}

@Composable
private fun ModelsCard(ui: AdminUi, vm: AdminViewModel) = Section("Local models (Ollama)") {
    LoadStateContent(ui.models) { m ->
        if (!m.reachable) Text("Ollama isn't reachable: ${m.error ?: "unknown"}", color = MaterialTheme.colorScheme.error)
        m.models.forEach { model ->
            val loaded = m.loaded.any { it.name == model.name }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(model.name.orEmpty() + if (loaded) "  (loaded on GPU)" else "")
                    Text(listOfNotNull(model.parameters, model.quantization, formatBytes(model.size).ifEmpty { null }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                }
                model.name?.let { name -> IconButton(onClick = { vm.deleteModel(name) }) { Icon(Icons.Default.Delete, "Delete $name") } }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = ui.pullName, onValueChange = { vm.setPullName(it) }, label = { Text("Model to pull, e.g. qwen3:4b") }, singleLine = true, modifier = Modifier.weight(1f))
        Button(onClick = { vm.pull() }, enabled = ui.pullName.isNotBlank()) { Text("Pull") }
    }
    ui.pulls.values.forEach { p ->
        Text("${p.model}: ${p.status ?: ""}" + (p.error?.let { " ($it)" } ?: ""), style = MaterialTheme.typography.bodySmall)
        val progress = p.progress
        if (p.status != "success" && p.status != "error") {
            if (progress != null) LinearProgressIndicator(progress = { progress.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            if (p.total != null && p.completed != null) {
                Text("${formatBytes(p.completed)} of ${formatBytes(p.total)}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun EvalCard(ui: AdminUi, vm: AdminViewModel) = Section("AI eval") {
    Text("Scores the current provider/model against the service's hand-checked test songs.", style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = ui.evalLimit, onValueChange = { vm.setEvalLimit(it) }, label = { Text("Songs (empty = all)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(180.dp))
        Button(onClick = { vm.runEval() }, enabled = ui.evalRun?.status != "running") { Text("Run eval") }
    }
    ui.evalError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    ui.evalRun?.let { run -> EvalRunView(run) }
    val older = ui.evals.filter { it.id != ui.evalRun?.id }.take(5)
    if (older.isNotEmpty()) {
        Text("Recent runs", style = MaterialTheme.typography.titleSmall)
        older.forEach { run ->
            val s = run.report?.summary
            Text(
                "${formatTime(run.createdAt)}  ${run.provider}/${run.model}  ${run.status}" +
                    (s?.allFieldsRight?.let { "  all fields right ${(it * 100).toInt()}%" } ?: "") +
                    (s?.secondsPerSong?.let { "  ${it}s/song" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun EvalRunView(run: EvalOut) {
    Text("${run.provider}/${run.model}: ${run.status}", style = MaterialTheme.typography.labelLarge)
    if (run.status == "running") {
        LinearProgressIndicator(progress = { (run.progress ?: 0.0).toFloat() }, modifier = Modifier.fillMaxWidth())
    }
    run.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    run.report?.summary?.let { SummaryView(it) }
}

@Composable
private fun SummaryView(s: EvalSummary) {
    Text("${s.cases} songs, ${s.errors} errors" + (s.allFieldsRight?.let { ", all fields right ${(it * 100).toInt()}%" } ?: ""))
    s.accuracy.forEach { (field, value) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(field, Modifier.width(110.dp), style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { value.toFloat() }, modifier = Modifier.weight(1f))
            Text(" ${(value * 100).toInt()}%", Modifier.width(48.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
    Text("Rejected by checks: ${s.rejectedByChecks} · invented album ids: ${s.inventedAlbumIds} · ${s.secondsPerSong ?: "?"} s per song",
        style = MaterialTheme.typography.bodySmall)
}
