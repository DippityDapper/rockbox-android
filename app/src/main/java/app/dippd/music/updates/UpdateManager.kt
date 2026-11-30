package app.dippd.music.updates

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.dippd.music.BuildConfig
import app.dippd.music.MusicApp
import app.dippd.music.data.Notifications
import app.dippd.music.plugins.PluginHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import app.dippd.music.ui.common.shortMessage

enum class UpdateKind { APP, PLUGIN }

sealed interface UpdatePhase {
    data object Idle : UpdatePhase
    data class Downloading(val percent: Int?) : UpdatePhase
    data object Installing : UpdatePhase
    data object Confirming : UpdatePhase
    data object WaitingForYou : UpdatePhase
    data class Failed(val message: String) : UpdatePhase
}

@Serializable
data class Latest(val version: String, val url: String, val size: Long = 0, val notes: String = "", val page: String? = null)

data class UpdateItem(
    val packageName: String,
    val name: String,
    val kind: UpdateKind,
    val installedVersion: String,
    val source: UpdateSource?,
    val blocked: String?,
    val latest: Latest?,
    val auto: Boolean,
    val phase: UpdatePhase,
    val needsTap: Boolean = false,
) {
    val canUpdate: Boolean get() = latest != null && blocked == null && source != null
    val busy: Boolean get() = phase is UpdatePhase.Downloading || phase == UpdatePhase.Installing || phase == UpdatePhase.Confirming || phase == UpdatePhase.WaitingForYou
    val checkable: Boolean get() = source != null && blocked == null
}

data class UpdatesState(
    val items: List<UpdateItem> = emptyList(),
    val checking: Boolean = false,
    val lastChecked: Long = 0,
    val error: String? = null,
    val canInstall: Boolean = true,
) {
    fun item(packageName: String?): UpdateItem? = items.firstOrNull { it.packageName == packageName }

    val available: List<UpdateItem> get() = items.filter { it.canUpdate }

    val needsYou: List<UpdateItem> get() = available.filter { !it.auto || !canInstall || it.needsTap || it.phase is UpdatePhase.Failed || it.phase == UpdatePhase.WaitingForYou }
}

class UpdateManager(
    private val app: Application,
    private val client: OkHttpClient,
    private val host: PluginHost,
    private val scope: CoroutineScope,
    private val isPlaying: () -> Boolean,
    private val inForeground: () -> Boolean,
    private val pausePlayback: () -> Unit,
    private val resumePlayback: () -> Unit,
) {
    private val store = UpdateStore(app)
    private val github = GitHubReleases(client, BuildConfig.UPDATE_API)
    private val phases = MutableStateFlow<Map<String, UpdatePhase>>(emptyMap())
    private val _state = MutableStateFlow(UpdatesState())
    val state: StateFlow<UpdatesState> = _state.asStateFlow()
    private val checkLock = Mutex()
    private val installLock = Mutex()
    private val results = ConcurrentHashMap<String, CompletableDeferred<Int>>()
    private val dontWait = ConcurrentHashMap.newKeySet<String>()
    private val confirmations = ConcurrentHashMap<String, Intent>()
    private val sessions = ConcurrentHashMap<String, Int>()
    private val reshown = ConcurrentHashMap.newKeySet<String>()
    private val prompts = Channel<Intent>(Channel.BUFFERED)
    val confirmPrompts: Flow<Intent> = prompts.receiveAsFlow()

    init {
        scope.launch { host.entries.collect { refresh() } }
    }

    fun refresh() {
        val canInstall = ApkInstaller.canInstall(app)
        val couldInstall = _state.value.canInstall
        val items = targets().map { t ->
            val latest = store.latest(t.packageName)?.takeIf { Versions.isNewer(it.version, t.version) }
            if (latest == null && store.needsTap(t.packageName)) store.setNeedsTap(t.packageName, false)
            UpdateItem(
                t.packageName, t.name, t.kind, t.version, t.source, t.blocked, latest,
                store.auto(t.packageName), phases.value[t.packageName] ?: UpdatePhase.Idle, latest != null && store.needsTap(t.packageName),
            )
        }
        _state.update { it.copy(items = items, lastChecked = store.lastChecked, error = store.lastError, canInstall = canInstall) }
        if (canInstall && !couldInstall) installDue()
    }

    fun setAuto(packageName: String, on: Boolean) {
        store.setAuto(packageName, on)
        refresh()
    }

    suspend fun checkWhenTold(): JsonObject {
        val now = System.currentTimeMillis()
        if (now - toldAt >= TOLD_GAP_MS) {
            toldAt = now
            check()
        }
        return buildJsonObject {
            put("available", JsonArray(state.value.available.map { JsonPrimitive("${it.name} ${it.latest?.version.orEmpty()}") }))
        }
    }

    @Volatile
    private var toldAt = 0L

    fun checkIfStale() {
        if (System.currentTimeMillis() - store.lastChecked > STALE_MS) scope.launch { check() }
    }

    fun installDue() {
        val s = state.value
        if (s.canInstall && s.available.any { it.auto && !it.busy && !it.needsTap }) UpdateWorker.runSoon(app)
    }

    suspend fun check(installAfter: Boolean = true): Boolean = checkOnce().also { if (installAfter) installDue() }

    private suspend fun checkOnce(): Boolean = checkLock.withLock {
        if (targets().none { it.source != null && it.blocked == null }) {
            refresh()
            return true
        }
        _state.update { it.copy(checking = true) }
        var problem: String? = null
        try {
            val releases = mutableMapOf<String, Result<Release>>()
            for (t in targets().filter { it.source != null && it.blocked == null }) {
                val source = t.source ?: continue
                val result = releases.getOrPut(source.repo) {
                    try {
                        Result.success(github.latest(source.repo))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
                result.onSuccess { release ->
                    val asset = release.asset(source.asset, github.allowHttp)
                    val newer = asset != null && !release.draft && !release.prerelease && Versions.isNewer(release.version, t.version)
                    store.setLatest(t.packageName, if (newer && asset != null) Latest(release.version, asset.url, asset.size, release.body.orEmpty(), release.page) else null)
                }.onFailure { problem = it.shortMessage("Couldn't check for updates") }
            }
            store.lastChecked = System.currentTimeMillis()
            store.lastError = problem
        } finally {
            _state.update { it.copy(checking = false) }
            refresh()
        }
        problem == null
    }

    fun update(packageName: String) = updateAll(listOf(packageName))

    fun updateAll(packageNames: Collection<String>) {
        scope.launch {
            val items = state.value.items.filter { it.packageName in packageNames && it.canUpdate && !it.busy }
            items.filter { it.kind == UpdateKind.PLUGIN }.forEach { install(it.packageName, waitForYou = true) }
            items.firstOrNull { it.kind == UpdateKind.APP }?.let { install(it.packageName, waitForYou = true) }
        }
    }

    suspend fun runAutomatic() {
        if (System.currentTimeMillis() - store.lastChecked > RECHECK_MS) check(installAfter = false)
        if (!ApkInstaller.canInstall(app)) return
        fun due() = state.value.available.filter { it.auto && !it.busy && !it.needsTap }
        val self = due().firstOrNull { it.kind == UpdateKind.APP }
        if (self != null && install(self.packageName, waitForYou = inForeground())) return
        due().filter { it.kind == UpdateKind.PLUGIN }.forEach { install(it.packageName, waitForYou = inForeground()) }
    }

    fun confirm(packageName: String): Boolean {
        val intent = confirmations[packageName] ?: return false
        if (!sessionPending(packageName)) {
            setPhase(packageName, UpdatePhase.Installing)
            return false
        }
        val shown = inForeground() && prompts.trySend(inScreen(intent)).isSuccess
        if (shown) setPhase(packageName, UpdatePhase.Confirming)
        return shown
    }

    fun onReopened() {
        state.value.items.filter { it.phase == UpdatePhase.Confirming }.forEach { item ->
            val prompt = confirmations[item.packageName] ?: return@forEach
            if (sessionPending(item.packageName) && prompts.trySend(inScreen(prompt)).isSuccess) reshown += item.packageName
        }
    }

    fun onAppResumed() {
        val answered = state.value.items.filter { it.phase == UpdatePhase.Confirming && !reshown.remove(it.packageName) }
        answered.forEach { item ->
            setPhase(item.packageName, UpdatePhase.Installing)
            scope.launch {
                delay(UNANSWERED_MS)
                if (state.value.item(item.packageName)?.phase == UpdatePhase.Installing && sessionPending(item.packageName)) {
                    setPhase(item.packageName, UpdatePhase.WaitingForYou)
                }
            }
        }
        if (answered.isEmpty()) refresh()
    }

    private fun sessionPending(packageName: String): Boolean {
        val id = sessions[packageName] ?: return false
        return runCatching { app.packageManager.packageInstaller.getSessionInfo(id) }.getOrNull() != null
    }

    fun onInstallResult(packageName: String, sessionId: Int, status: Int, message: String?, confirm: Intent?) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> if (dontWait.remove(packageName)) {
                runCatching { app.packageManager.packageInstaller.abandonSession(sessionId) }
                store.setNeedsTap(packageName, true)
                setPhase(packageName, UpdatePhase.Idle)
                results.remove(packageName)?.complete(status)
            } else {
                sessions[packageName] = sessionId
                if (confirm != null) askToConfirm(packageName, confirm) else setPhase(packageName, UpdatePhase.WaitingForYou)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                sessions.remove(packageName)
                confirmations.remove(packageName)
                Notifications.cancel(app, Notifications.updateId(packageName))
                store.setLatest(packageName, null)
                store.setNeedsTap(packageName, false)
                setPhase(packageName, UpdatePhase.Idle)
                results.remove(packageName)?.complete(status)
            }
            else -> {
                sessions.remove(packageName)
                confirmations.remove(packageName)
                Notifications.cancel(app, Notifications.updateId(packageName))
                if (packageName == app.packageName) store.takeSelfUpdate()?.let { if (it.resume) resumePlayback() }
                setPhase(packageName, UpdatePhase.Failed(installError(status, message)))
                results.remove(packageName)?.complete(status)
            }
        }
        refresh()
        showReady()
    }

    private fun showReady() {
        val ready = state.value.items.filter { it.needsTap && it.canUpdate }
        if (ready.isEmpty()) {
            Notifications.cancel(app, Notifications.ID_UPDATES_READY)
            return
        }
        Notifications.showUpdate(
            app,
            Notifications.ID_UPDATES_READY,
            if (ready.size == 1) "Update ready to install" else "Updates ready to install",
            ready.joinToString { "${it.name} ${it.latest?.version.orEmpty()}" } + ". Tap to finish.",
            Notifications.openUpdates(app),
        )
    }

    private suspend fun install(packageName: String, waitForYou: Boolean): Boolean = installLock.withLock {
        val item = state.value.item(packageName) ?: return false
        val latest = item.latest ?: return false
        if (!item.canUpdate) return false
        if (!ApkInstaller.canInstall(app)) {
            setPhase(packageName, UpdatePhase.Failed("${BuildConfig.APP_NAME} isn't allowed to install apps yet."))
            return false
        }
        val file = File(File(app.cacheDir, "updates"), "$packageName-${latest.version}.apk")
        try {
            setPhase(packageName, UpdatePhase.Downloading(null))
            download(latest.url, file) { setPhase(packageName, UpdatePhase.Downloading(it)) }
            ApkInstaller.problemWith(app, file, packageName)?.let { throw IOException(it) }
            if (item.kind == UpdateKind.PLUGIN && ApkInstaller.needsNewerSdk(app, file)) {
                throw IOException("Needs a newer ${BuildConfig.APP_NAME}. Update ${BuildConfig.APP_NAME} first.")
            }
            setPhase(packageName, UpdatePhase.Installing)
            val result = CompletableDeferred<Int>()
            results[packageName] = result
            if (waitForYou) dontWait.remove(packageName) else dontWait.add(packageName)
            if (item.kind == UpdateKind.APP) {
                val playing = isPlaying()
                if (playing) {
                    pausePlayback()
                    delay(SAVE_QUEUE_MS)
                }
                store.markSelfUpdate(latest.version, reopen = waitForYou, resume = playing)
            }
            withContext(Dispatchers.IO) { ApkInstaller.install(app, file, packageName) }
            val status = withTimeoutOrNull(INSTALL_WAIT_MS) { result.await() }
            status == PackageInstaller.STATUS_SUCCESS
        } catch (e: CancellationException) {
            setPhase(packageName, UpdatePhase.Idle)
            throw e
        } catch (e: Exception) {
            if (item.kind == UpdateKind.APP) store.takeSelfUpdate()?.let { if (it.resume) resumePlayback() }
            results.remove(packageName)
            setPhase(packageName, UpdatePhase.Failed(e.shortMessage("The update failed")))
            false
        } finally {
            file.delete()
            refresh()
        }
    }

    private suspend fun download(url: String, file: File, progress: (Int?) -> Unit) = withContext(Dispatchers.IO) {
        val dir = file.parentFile ?: throw IOException("No place to save the download")
        dir.mkdirs()
        dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
        val part = File(dir, file.name + ".part")
        val request = Request.Builder().url(url).header("User-Agent", "Rockbox").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The download failed (${response.code})")
            val body = response.body ?: throw IOException("The download was empty")
            val total = body.contentLength().takeIf { it > 0 }
            var done = 0L
            var shown = -1
            part.outputStream().use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (total != null) {
                            val percent = (done * 100 / total).toInt()
                            if (percent != shown) {
                                shown = percent
                                progress(percent)
                            }
                        }
                    }
                }
            }
            if (total != null && done != total) throw IOException("The download stopped early")
        }
        file.delete()
        if (!part.renameTo(file)) throw IOException("Couldn't save the download")
    }

    private fun askToConfirm(packageName: String, confirm: Intent) {
        confirmations[packageName] = confirm
        val item = state.value.item(packageName)
        val name = item?.name ?: packageName
        if (inForeground() && prompts.trySend(inScreen(confirm)).isSuccess) {
            setPhase(packageName, UpdatePhase.Confirming)
            return
        }
        setPhase(packageName, UpdatePhase.WaitingForYou)
        val open = PendingIntent.getActivity(
            app,
            packageName.hashCode(),
            Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val version = item?.latest?.version?.let { " $it" }.orEmpty()
        Notifications.showUpdate(app, Notifications.updateId(packageName), "Update $name$version", "Tap to finish installing.", open)
    }

    private fun inScreen(confirm: Intent): Intent = Intent(confirm).apply { flags = flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv() }

    private fun setPhase(packageName: String, phase: UpdatePhase) {
        phases.update { if (phase == UpdatePhase.Idle) it - packageName else it + (packageName to phase) }
        _state.update { s -> s.copy(items = s.items.map { if (it.packageName == packageName) it.copy(phase = phase) else it }) }
    }

    private data class Target(val packageName: String, val name: String, val kind: UpdateKind, val version: String, val source: UpdateSource?, val blocked: String?)

    @Suppress("DEPRECATION")
    private fun targets(): List<Target> {
        val pm = app.packageManager
        val self = Target(
            app.packageName,
            BuildConfig.APP_NAME,
            UpdateKind.APP,
            BuildConfig.VERSION_NAME,
            UpdateSource.of(BuildConfig.UPDATE_REPO, BuildConfig.UPDATE_ASSET),
            if (BuildConfig.UPDATES_FROM_GITHUB) null else "This is a development build, so it's updated from Android Studio, not from GitHub.",
        )
        val entries = host.entries.value.filter { !it.builtIn && it.packageName != null }
        val plugins = entries.mapNotNull { it.packageName }.distinct().mapNotNull { pkg ->
            val info = runCatching { pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA) }.getOrNull() ?: return@mapNotNull null
            val version = runCatching { pm.getPackageInfo(pkg, 0).versionName }.getOrNull().orEmpty()
            val source = UpdateSource.fromMeta(info.metaData)
            val devBuild = !BuildConfig.UPDATES_FROM_GITHUB && entries.firstOrNull { it.packageName == pkg }?.fingerprint == host.hostFingerprint
            val blocked = when {
                source == null -> "Updates outside ${BuildConfig.APP_NAME}"
                devBuild -> "This is a development build, like ${BuildConfig.APP_NAME} here, so it's updated from Android Studio, not from GitHub."
                else -> null
            }
            Target(pkg, pm.getApplicationLabel(info).toString(), UpdateKind.PLUGIN, version, source, blocked)
        }
        return listOf(self) + plugins.sortedBy { it.name.lowercase() }
    }

    private fun installError(status: Int, message: String?): String = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> "Not installed: the update was cancelled."
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android blocked the update."
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Android couldn't install it over the copy on this phone. It may be signed with a different key."
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "This version doesn't work on this phone."
        PackageInstaller.STATUS_FAILURE_INVALID -> "The download was damaged. Try again."
        PackageInstaller.STATUS_FAILURE_STORAGE -> "There isn't enough free space on this phone."
        else -> message?.takeIf { it.isNotBlank() } ?: "The update failed."
    }

    companion object {
        const val CHECK_SERVICE = "rockbox.updates.check/1"
        private const val TOLD_GAP_MS = 60_000L
        private const val STALE_MS = 12 * 60 * 60_000L
        private const val INSTALL_WAIT_MS = 10 * 60_000L
        private const val UNANSWERED_MS = 45_000L
        private const val RECHECK_MS = 2 * 60_000L
        private const val SAVE_QUEUE_MS = 1_500L
    }
}

data class SelfUpdate(val version: String, val reopen: Boolean, val resume: Boolean, val at: Long)

class UpdateStore(context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun auto(packageName: String): Boolean = prefs.getBoolean("auto.$packageName", true)

    fun setAuto(packageName: String, on: Boolean) = prefs.edit { putBoolean("auto.$packageName", on) }

    fun latest(packageName: String): Latest? =
        prefs.getString("latest.$packageName", null)?.let { runCatching { json.decodeFromString(Latest.serializer(), it) }.getOrNull() }

    fun setLatest(packageName: String, latest: Latest?) = prefs.edit {
        if (latest == null) remove("latest.$packageName") else putString("latest.$packageName", json.encodeToString(Latest.serializer(), latest))
    }

    var lastChecked: Long
        get() = prefs.getLong("checked", 0)
        set(value) = prefs.edit { putLong("checked", value) }

    var lastError: String?
        get() = prefs.getString("error", null)
        set(value) = prefs.edit { if (value == null) remove("error") else putString("error", value) }

    fun markSelfUpdate(version: String, reopen: Boolean, resume: Boolean) = prefs.edit(commit = true) {
        putString("self", version)
        putBoolean("self.reopen", reopen)
        putBoolean("self.resume", resume)
        putLong("self.at", System.currentTimeMillis())
    }

    fun takeSelfUpdate(): SelfUpdate? {
        val version = prefs.getString("self", null) ?: return null
        val update = SelfUpdate(version, prefs.getBoolean("self.reopen", false), prefs.getBoolean("self.resume", false), prefs.getLong("self.at", 0))
        prefs.edit(commit = true) {
            remove("self")
            remove("self.reopen")
            remove("self.resume")
            remove("self.at")
        }
        return update
    }

    fun needsTap(packageName: String): Boolean = packageName in prefs.getStringSet("tap", emptySet()).orEmpty()

    fun anyNeedsTap(): Boolean = prefs.getStringSet("tap", emptySet()).orEmpty().isNotEmpty()

    fun setNeedsTap(packageName: String, on: Boolean) {
        val now = prefs.getStringSet("tap", emptySet()).orEmpty().toMutableSet()
        if (if (on) now.add(packageName) else now.remove(packageName)) prefs.edit { putStringSet("tap", now) }
    }
}

class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as MusicApp).container
        container.plugins.awaitReady()
        container.updates.runAutomatic()
        return Result.success()
    }

    companion object {
        private const val DAILY = "updates"
        private const val NOW = "updates-now"

        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS).setConstraints(online).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun runSoon(context: Context) {
            val request = OneTimeWorkRequestBuilder<UpdateWorker>().setConstraints(online).build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
        }
    }
}
