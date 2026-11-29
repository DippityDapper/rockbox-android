package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dippd.rockbox.quarry.QuarryCore
import app.dippd.rockbox.quarry.data.AiEvalProgress
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.data.StreamItem
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.AiSettingsOut
import app.dippd.rockbox.quarry.api.AiSettingsPatch
import app.dippd.rockbox.quarry.api.CookiesOut
import app.dippd.rockbox.quarry.api.EvalOut
import app.dippd.rockbox.quarry.api.EvalRequest
import app.dippd.rockbox.quarry.api.ModelPullEvent
import app.dippd.rockbox.quarry.api.ModelPullRequest
import app.dippd.rockbox.quarry.api.ModelsOut
import app.dippd.rockbox.quarry.api.UpdateNowRequest
import app.dippd.rockbox.quarry.api.UpdateRecordOut
import app.dippd.rockbox.quarry.api.UpdaterStatusOut
import app.dippd.rockbox.sdk.ui.LoadState
import app.dippd.rockbox.quarry.ui.MessageQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AiForm(
    val provider: String,
    val model: String,
    val baseUrl: String,
    val mode: String,
    val timeoutS: String,
    val dailyCloudCap: String,
    val keepAlive: String,
    val numCtx: String,
) {
    companion object {
        fun of(s: AiSettingsOut) = AiForm(
            provider = s.provider, model = s.model, baseUrl = s.baseUrl.orEmpty(), mode = s.mode,
            timeoutS = s.timeoutS?.toString().orEmpty(), dailyCloudCap = s.dailyCloudCap?.toString().orEmpty(),
            keepAlive = s.keepAlive.orEmpty(), numCtx = s.numCtx?.toString().orEmpty(),
        )
    }
}

data class AdminUi(
    val ytdlp: LoadState<UpdaterStatusOut> = LoadState.Loading,
        val updating: String? = null,
    val force: Boolean = false,
    val lastUpdate: UpdateRecordOut? = null,
    val cookies: LoadState<CookiesOut> = LoadState.Loading,
    val ai: AiSettingsOut? = null,
    val aiForm: AiForm? = null,
    val aiSaving: Boolean = false,
    val aiError: String? = null,
    val models: LoadState<ModelsOut> = LoadState.Loading,
    val pullName: String = "",
        val pulls: Map<String, ModelPullEvent> = emptyMap(),
    val evalLimit: String = "",
    val evalRun: EvalOut? = null,
    val evals: List<EvalOut> = emptyList(),
    val evalError: String? = null,
) {
    val updateRunning: Boolean get() = updating != null || (ytdlp as? LoadState.Ready)?.data?.running == true
}

class AdminViewModel(private val container: QuarryCore) : ViewModel() {
    private val _ui = MutableStateFlow(AdminUi())
    val ui: StateFlow<AdminUi> = _ui.asStateFlow()
    val messages = MessageQueue()

    val apiKey = TextFieldState()

    private val api get() = container.musicApi

    init {
        loadCookies()
        loadAi()
        loadEvals()
        loadYtdlp()
        loadModels()
        viewModelScope.launch {
            container.events.items.collect { item ->
                when (item) {
                    StreamItem.Connected -> resync()
                    is StreamItem.Event -> onEvent(item.event)
                    is StreamItem.Disconnected -> Unit
                }
            }
        }
    }

    private fun onEvent(e: ServerEvent) {
        when (e) {
            is ServerEvent.Update -> {
                val record = e.record
                _ui.update { ui ->
                    ui.copy(lastUpdate = record, updating = ui.updating.takeIf { it != record.component })
                }
                messages.show("${record.component}: ${record.result}" + (record.message?.let { " ($it)" } ?: ""))
                loadYtdlp(spinner = false)
            }
            is ServerEvent.ModelPull -> {
                val p = e.progress
                _ui.update { it.copy(pulls = it.pulls + (p.model to p)) }
                if (p.status == "success") {
                    messages.show("Pulled ${p.model}")
                    loadModels(spinner = false)
                }
            }
            is ServerEvent.AiEval -> onEvalEvent(e.data)
            else -> Unit
        }
    }

    private fun resync() {
        loadYtdlp(spinner = false, clearIfIdle = true)
        loadModels(spinner = false)
        _ui.value.evalRun?.takeIf { it.status == "running" }?.let { viewModelScope.launch { refreshEval(it.id) } }
    }

    fun loadYtdlp(spinner: Boolean = true, clearIfIdle: Boolean = false) = viewModelScope.launch {
        if (spinner) _ui.update { it.copy(ytdlp = LoadState.Loading) }
        val r = apiCall { api.ytdlpStatus() }
        _ui.update { ui ->
            val state = r.fold({ v -> LoadState.Ready(v) }, { e -> LoadState.Error(e.message ?: "Failed") })
            val idle = r.getOrNull()?.running == false
            ui.copy(ytdlp = state, updating = if (clearIfIdle && idle) null else ui.updating)
        }
    }

    fun setForce(v: Boolean) = _ui.update { it.copy(force = v) }

    fun updateNow(component: String) {
        if (_ui.value.updateRunning) return
        _ui.update { it.copy(updating = component) }
        viewModelScope.launch {
            apiCall { api.ytdlpUpdate(UpdateNowRequest(component, _ui.value.force)) }
                .onSuccess { started ->
                    if (started.status == "already_running") messages.show("An update check is already running; its result will show up here.")
                }
                .onFailure { e ->
                    _ui.update { it.copy(updating = null) }
                    messages.show(e.message ?: "Failed")
                }
        }
    }

    fun loadCookies() = viewModelScope.launch {
        val r = apiCall { api.cookies() }
        _ui.update { it.copy(cookies = r.fold({ v -> LoadState.Ready(v) }, { e -> LoadState.Error(e.message ?: "Failed") })) }
    }

    fun loadAi() = viewModelScope.launch {
        apiCall { api.aiSettings() }
            .onSuccess { s -> _ui.update { it.copy(ai = s, aiForm = AiForm.of(s), aiError = null) } }
            .onFailure { e -> _ui.update { it.copy(aiError = e.message) } }
    }

    fun editAi(transform: AiForm.() -> AiForm) = _ui.update { ui -> ui.copy(aiForm = ui.aiForm?.transform(), aiError = null) }

    fun saveAi() {
        val saved = _ui.value.ai ?: return
        val form = _ui.value.aiForm ?: return
        fun changed(new: String, old: String?) = new.trim().takeIf { it != old.orEmpty() }
        fun changedInt(new: String, old: Int?): Int? = new.trim().toIntOrNull()?.takeIf { it != old }
        val patch = AiSettingsPatch(
            provider = form.provider.takeIf { it != saved.provider },
            model = changed(form.model, saved.model),
            baseUrl = changed(form.baseUrl, saved.baseUrl),
            mode = form.mode.takeIf { it != saved.mode },
            timeoutS = changedInt(form.timeoutS, saved.timeoutS),
            dailyCloudCap = changedInt(form.dailyCloudCap, saved.dailyCloudCap),
            keepAlive = changed(form.keepAlive, saved.keepAlive),
            numCtx = changedInt(form.numCtx, saved.numCtx),
            apiKey = apiKey.text.toString().takeIf { it.isNotBlank() },
        )
        putAi(patch, "AI settings saved")
    }

    fun removeApiKey() = putAi(AiSettingsPatch(apiKey = ""), "API key removed")

    private fun putAi(patch: AiSettingsPatch, done: String) {
        _ui.update { it.copy(aiSaving = true, aiError = null) }
        viewModelScope.launch {
            apiCall { api.putAiSettings(patch) }
                .onSuccess { s ->
                    _ui.update { it.copy(ai = s, aiForm = AiForm.of(s), aiSaving = false) }
                    apiKey.clearText()
                    messages.show(done)
                }
                .onFailure { e -> _ui.update { it.copy(aiSaving = false, aiError = e.message) } }
        }
    }

    fun loadModels(spinner: Boolean = true) = viewModelScope.launch {
        if (spinner) _ui.update { it.copy(models = LoadState.Loading) }
        val r = apiCall { api.aiModels() }
        _ui.update { it.copy(models = r.fold({ v -> LoadState.Ready(v) }, { e -> LoadState.Error(e.message ?: "Failed") })) }
    }

    fun setPullName(name: String) = _ui.update { it.copy(pullName = name) }

    fun pull() {
        val name = _ui.value.pullName.trim()
        if (name.isEmpty()) return
        viewModelScope.launch {
            apiCall { api.pullModel(ModelPullRequest(name)) }
                .onSuccess { started -> _ui.update { it.copy(pullName = "", pulls = it.pulls + (name to ModelPullEvent(started.model, status = started.status))) } }
                .onFailure { messages.show(it.message ?: "Failed") }
        }
    }

    fun deleteModel(name: String) = viewModelScope.launch {
        apiCall { api.deleteModel(name) }
            .onSuccess { r -> if (r.isSuccessful) messages.show("Deleted $name") else messages.show("Delete failed: HTTP ${r.code()}") }
            .onFailure { messages.show(it.message ?: "Failed") }
        loadModels(spinner = false)
    }

    fun setEvalLimit(v: String) = _ui.update { it.copy(evalLimit = v.filter({ it.isDigit() })) }

    fun loadEvals() = viewModelScope.launch {
        apiCall { api.evals() }.onSuccess { list -> _ui.update { it.copy(evals = list.items) } }
    }

    fun runEval() {
        val limit = _ui.value.evalLimit.toIntOrNull()
        viewModelScope.launch {
            apiCall { api.startEval(EvalRequest(limit = limit)) }
                .onSuccess { run -> _ui.update { it.copy(evalRun = run, evalError = null) } }
                .onFailure { e -> _ui.update { it.copy(evalError = e.message) } }
        }
    }

    private fun onEvalEvent(p: AiEvalProgress) {
        val current = _ui.value.evalRun
        if (current == null || current.id == p.id) {
            _ui.update { ui ->
                val run = ui.evalRun ?: EvalOut(id = p.id)
                ui.copy(evalRun = run.copy(status = p.status ?: run.status, progress = p.progress ?: run.progress))
            }
        }
        if (p.status != null && p.status != "running") {
            viewModelScope.launch { refreshEval(p.id) }
        }
    }

    private suspend fun refreshEval(id: String) {
        apiCall { api.eval(id) }.onSuccess { run ->
            _ui.update { if (it.evalRun == null || it.evalRun.id == id) it.copy(evalRun = run) else it }
            if (run.status != "running") loadEvals()
        }
    }
}
