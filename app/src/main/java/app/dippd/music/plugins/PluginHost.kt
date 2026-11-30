package app.dippd.music.plugins

import android.annotation.SuppressLint
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import app.dippd.music.data.Notifications
import app.dippd.music.ui.common.plural
import app.dippd.music.ui.common.shortMessage
import app.dippd.rockbox.sdk.Acquirer
import app.dippd.rockbox.sdk.ActionScope
import app.dippd.rockbox.sdk.ConnectionType
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.LibrarySource
import app.dippd.rockbox.sdk.LyricsProvider
import app.dippd.rockbox.sdk.Mix
import app.dippd.rockbox.sdk.MixProvider
import app.dippd.rockbox.sdk.MixRequest
import app.dippd.rockbox.sdk.Notice
import app.dippd.rockbox.sdk.PlayListener
import app.dippd.rockbox.sdk.PlayerControl
import app.dippd.rockbox.sdk.Plugin
import app.dippd.rockbox.sdk.PluginBundle
import app.dippd.rockbox.sdk.PluginInfo
import app.dippd.rockbox.sdk.RadioProvider
import app.dippd.rockbox.sdk.Registry
import app.dippd.rockbox.sdk.RockboxSdk
import app.dippd.rockbox.sdk.SearchProvider
import app.dippd.rockbox.sdk.Services
import app.dippd.rockbox.sdk.ShareHandler
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.SyncTask
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.security.MessageDigest

enum class PluginStatus { ON, OFF, UNTRUSTED, NEEDS_UPDATE, CRASHED, FAILED, SAFE_MODE, MISSING_REQUIREMENT }

data class PluginEntry(
    val key: String,
    val packageName: String?,
    val pluginId: String?,
    val name: String,
    val summary: String,
    val version: String,
    val builtIn: Boolean,
    val fingerprint: String?,
    val status: PluginStatus,
    val detail: String? = null,
    val usesNetwork: Boolean = false,
    val outsideServices: List<String> = emptyList(),
    val requires: Set<String> = emptySet(),
)

data class Contribution(
    val pluginId: String,
    val pluginName: String,
    val resources: Resources,
    val slot: Slot,
    val context: HostPluginContext,
)

data class Registered<T>(val pluginId: String, val value: T)

sealed interface HostEvent {
    data class Message(val text: String) : HostEvent
    data class Open(val pluginId: String, val screen: String, val args: JsonObject) : HostEvent
    data class OpenItem(val id: ItemId) : HostEvent
    data class Removed(val pluginId: String) : HostEvent
}

class Contributions {
    val slots = mutableListOf<Slot>()
    val sources = mutableListOf<LibrarySource>()
    val connectionTypes = mutableListOf<ConnectionType>()
    val search = mutableListOf<SearchProvider>()
    val acquirers = mutableListOf<Acquirer>()
    val lyrics = mutableListOf<LyricsProvider>()
    val listeners = mutableListOf<PlayListener>()
    val mixes = mutableListOf<MixProvider>()
    val radio = mutableListOf<RadioProvider>()
    val sync = mutableListOf<SyncTask>()
    val share = mutableListOf<ShareHandler>()
    val services = mutableMapOf<String, suspend (JsonObject) -> JsonObject?>()
    val notices = mutableListOf<Flow<List<Notice>>>()
}

class PluginHost(
    private val app: Application,
    private val scope: CoroutineScope,
    private val servicesProvider: () -> HostServices,
    private val builtIns: () -> List<Plugin>,
) {
    val store = PluginStore(app)

    private val _entries = MutableStateFlow<List<PluginEntry>>(emptyList())
    val entries: StateFlow<List<PluginEntry>> = _entries.asStateFlow()

    private val _contributions = MutableStateFlow<List<Contribution>>(emptyList())
    val contributions: StateFlow<List<Contribution>> = _contributions.asStateFlow()

    private val _events = Channel<HostEvent>(Channel.BUFFERED)
    val events: Flow<HostEvent> = _events.receiveAsFlow()

    private val _safeMode = MutableStateFlow(false)
    val safeMode: StateFlow<Boolean> = _safeMode.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private class LoadedPlugin(
        val plugin: Plugin,
        val info: PluginInfo,
        val context: HostPluginContext,
        val contributions: Contributions,
        val resources: Resources,
    )

    private class LoadedPackage(
        val key: String,
        val packageName: String?,
        val loader: PluginClassLoader?,
        val plugins: List<LoadedPlugin>,
        val entries: List<PluginEntry>,
    )

    private val mutex = Mutex()
    private val packages = LinkedHashMap<String, LoadedPackage>()

    @Volatile
    private var snapshot: List<LoadedPackage> = emptyList()

    val hostFingerprint: String? by lazy { fingerprint(app.packageName) }

    fun start(safeMode: Boolean) {
        _safeMode.value = safeMode
        store.leftoverLoading()?.let {
            store.recordCrash(it)
            store.clearLoading()
        }
        CrashGuard.attribute = ::attribute
        registerPackageWatcher()
        scope.launch(Dispatchers.Main) {
            mutex.withLock {
                builtIns().forEach { loadBuiltIn(it) }
                discover().forEach { loadPackage(it) }
                checkRequirements()
                publish()
            }
            runCatching { Notifications.cancelOngoingExcept(app, loaded().map { it.info.id }.toSet()) }
            _ready.value = true
            store.takeCrashDisabledNotice()?.let { id ->
                val name = _entries.value.firstOrNull { it.pluginId == id }?.name ?: id
                emit(HostEvent.Message("$name was turned off because it crashed. You can turn it back on in Settings › Plugins."))
            }
            if (safeMode) emit(HostEvent.Message("Safe mode: installed plugins are off until you leave it in Settings › Plugins."))
        }
    }

    suspend fun awaitReady() {
        withTimeoutOrNull(15_000) { ready.first { it } }
    }

    fun emit(event: HostEvent) {
        _events.trySend(event)
    }

    fun reportError(pluginId: String, error: Throwable) {
        Log.w(TAG, "Plugin $pluginId failed", error)
        val name = snapshot.flatMap { it.plugins }.firstOrNull { it.info.id == pluginId }?.info?.name ?: pluginId
        val text = when (error) {
            is TimeoutCancellationException -> "$name took too long to answer"
            else -> error.shortMessage("").let { if (it.isEmpty()) "$name had a problem" else "$name: $it" }
        }
        emit(HostEvent.Message(text))
    }

    private fun loaded(): List<LoadedPlugin> = snapshot.flatMap { it.plugins }

    private fun <T> collect(pick: (Contributions) -> List<T>): List<Registered<T>> =
        loaded().flatMap { lp -> pick(lp.contributions).map { Registered(lp.info.id, it) } }

    fun sources(): Map<String, LibrarySource> = collect { it.sources }.associate { it.value.id to it.value }

    fun connectionTypes(): List<Registered<ConnectionType>> = collect { it.connectionTypes }

    fun searchProviders(): List<Registered<SearchProvider>> = collect { it.search }

    fun acquirers(): List<Registered<Acquirer>> = collect { it.acquirers }

    fun lyricsProviders(): List<LyricsProvider> = collect { it.lyrics }.map { it.value }

    fun playListeners(): List<PlayListener> = collect { it.listeners }.map { it.value }

    fun mixProviders(): List<Registered<MixProvider>> = collect { it.mixes }

    fun hasMixes(): Boolean = collect { it.mixes }.isNotEmpty()

    suspend fun mixes(request: MixRequest): List<Pair<String, Mix>> = collect { it.mixes }.flatMap { r ->
        guarded(r.pluginId) { r.value.mixes(request) }.orEmpty().map { "${r.pluginId}:${it.id}" to it }
    }

    fun syncTasks(): List<Registered<SyncTask>> = collect { it.sync }

    fun shareHandlers(): List<Registered<ShareHandler>> = collect { it.share }

    fun noticeFlows(): List<Registered<Flow<List<Notice>>>> = collect { it.notices }

    fun nameOf(pluginId: String): String? = loaded().firstOrNull { it.info.id == pluginId }?.info?.name

    fun contextFor(pluginId: String): HostPluginContext? = loaded().firstOrNull { it.info.id == pluginId }?.context

    fun pluginName(pluginId: String): String = loaded().firstOrNull { it.info.id == pluginId }?.info?.name ?: pluginId

    suspend fun radio(seed: ItemId): List<Track>? {
        for (r in collect { it.radio }) {
            val provider = r.value
            if (!runCatching { provider.accepts(seed) }.getOrDefault(false)) continue
            val tracks = guarded(r.pluginId) { provider.radio(seed) }
            if (!tracks.isNullOrEmpty()) return tracks
        }
        return null
    }

    fun hasRadio(seed: ItemId): Boolean = collect { it.radio }.any { runCatching { it.value.accepts(seed) }.getOrDefault(false) }

    suspend fun <T> guarded(pluginId: String, timeoutMs: Long = 60_000, block: suspend () -> T): T? = try {
        withTimeout(timeoutMs) { block() }
    } catch (e: TimeoutCancellationException) {
        reportError(pluginId, e)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        reportError(pluginId, e)
        null
    }

    fun services(callerId: String): Services = object : Services {
        override suspend fun call(name: String, request: JsonObject): JsonObject? {
            servicesProvider().calls[name]?.let { host ->
                return try {
                    host(request)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Host service $name failed for $callerId", e)
                    null
                }
            }
            val owner = collect { c -> c.services.entries.toList() }.firstOrNull { it.value.key == name } ?: return null
            return guarded(owner.pluginId) { owner.value.value(request) }
        }

        override fun has(name: String): Boolean =
            name in servicesProvider().calls || collect { c -> c.services.keys.toList() }.any { it.value == name }
    }

    fun runAction(contribution: Contribution, items: List<Item>) {
        val action = contribution.slot as? Slot.Action ?: return
        val ctx = contribution.context
        val actionScope = object : ActionScope {
            override val ui: HostUi = ctx.ui
            override val player: PlayerControl = ctx.player
        }
        ctx.scope.launch {
            try {
                withTimeout(ACTION_TIMEOUT_MS) { action.run(actionScope, items) }
            } catch (e: TimeoutCancellationException) {
                reportError(ctx.pluginId, e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                reportError(ctx.pluginId, e)
            }
        }
    }

    fun trust(entry: PluginEntry) {
        val pkg = entry.packageName ?: return
        val fp = entry.fingerprint ?: return
        store.trust(pkg, fp)
        reload(pkg)
    }

    fun untrust(entry: PluginEntry) {
        val pkg = entry.packageName ?: return
        store.untrust(pkg)
        reload(pkg)
    }

    fun setEnabled(entry: PluginEntry, enabled: Boolean) {
        val id = entry.pluginId ?: return
        store.setDisabled(id, !enabled)
        if (enabled) store.clearCrashes(id)
        scope.launch(Dispatchers.Main) {
            mutex.withLock {
                val pkg = entry.packageName
                if (pkg == null) {
                    unload(entry.key)
                    builtIns().firstOrNull { safeInfo(it)?.id == id }?.let { loadBuiltIn(it) }
                } else {
                    unload("pkg:$pkg")
                    if (isInstalled(pkg)) loadPackage(pkg)
                }
                checkRequirements()
                publish()
            }
        }
    }

    fun setSafeMode(on: Boolean) {
        if (_safeMode.value == on) return
        _safeMode.value = on
        scope.launch(Dispatchers.Main) {
            mutex.withLock {
                packages.keys.filter { it.startsWith("pkg:") }.toList().forEach { unload(it) }
                discover().forEach { loadPackage(it) }
                checkRequirements()
                publish()
            }
        }
    }

    fun reload(packageName: String) {
        scope.launch(Dispatchers.Main) {
            mutex.withLock {
                unload("pkg:$packageName")
                if (isInstalled(packageName) && isPlugin(packageName)) loadPackage(packageName)
                checkRequirements()
                publish()
            }
        }
    }

    private fun checkRequirements() {
        repeat(MAX_REQUIREMENT_PASSES) {
            dropUnmetRequirements()
            val active = packages.values.flatMap { p -> p.plugins.map { it.info.id } }.toSet()
            val waiting = packages.values.flatMap { p ->
                p.entries.filter { it.status == PluginStatus.MISSING_REQUIREMENT && it.pluginId != null }.map { p.key to it }
            }
            val ready = PluginRules.readyToReturn(waiting.associate { (_, e) -> e.pluginId!! to e.requires }, active)
            val keys = waiting.filter { (_, e) -> e.pluginId in ready }.map { it.first }.distinct()
            if (keys.isEmpty()) return
            keys.forEach { reloadKey(it) }
        }
    }

    private fun dropUnmetRequirements() {
        val loaded = packages.values.flatMap { p -> p.plugins.map { it.info.id to it.info.requires } }.toMap()
        val unmet = PluginRules.unmetRequirements(loaded)
        if (unmet.isEmpty()) return
        val names = packages.values.flatMap { it.entries }.mapNotNull { e -> e.pluginId?.let { it to e.name } }.toMap()
        for ((key, pkg) in packages.toMap()) {
            val missing = pkg.plugins.filter { it.info.id in unmet }
            if (missing.isEmpty()) continue
            missing.forEach { lp -> stop(lp) }
            val missingIds = missing.map { it.info.id }.toSet()
            packages[key] = LoadedPackage(
                key,
                pkg.packageName,
                pkg.loader,
                pkg.plugins.filter { it.info.id !in missingIds },
                pkg.entries.map { e ->
                    val needs = unmet[e.pluginId]
                    if (e.pluginId in missingIds && needs != null) {
                        e.copy(status = PluginStatus.MISSING_REQUIREMENT, detail = PluginRules.needsText(needs.map { names[it] ?: it }))
                    } else {
                        e
                    }
                },
            )
        }
    }

    private fun reloadKey(key: String) {
        unload(key)
        when {
            key.startsWith("builtin:") -> {
                val id = key.removePrefix("builtin:")
                builtIns().firstOrNull { safeInfo(it)?.id == id }?.let { loadBuiltIn(it) }
            }
            key.startsWith("pkg:") -> {
                val pkg = key.removePrefix("pkg:")
                if (isInstalled(pkg)) loadPackage(pkg)
            }
        }
    }

    private fun stop(lp: LoadedPlugin) {
        runCatching { lp.plugin.onDestroy() }.onFailure { Log.w(TAG, "onDestroy failed for ${lp.info.id}", it) }
        lp.context.scope.cancel()
        runCatching { Notifications.cancelOngoingForPlugin(app, lp.info.id) }
        emit(HostEvent.Removed(lp.info.id))
    }

    private fun attribute(error: Throwable): String? {
        val loaded = snapshot
        for (frame in CrashGuard.frames(error)) {
            val name = frame.className
            if (PluginClassLoader.isShared(name) || PluginClassLoader.isHostInternal(name)) continue
            if (name.startsWith("java.") || name.startsWith("android.") || name.startsWith("dalvik.") || name.startsWith("com.android.")) continue
            for (pkg in loaded) {
                val owner = pkg.plugins.maxByOrNull { lp ->
                    val prefix = lp.plugin.javaClass.name.substringBeforeLast('.', "") + "."
                    if (name.startsWith(prefix)) prefix.length else -1
                } ?: continue
                val definedHere = pkg.loader?.defines(name)
                    ?: pkg.plugins.any { name.startsWith(it.plugin.javaClass.name.substringBeforeLast('.', "") + ".") }
                if (definedHere) return owner.info.id
            }
        }
        return null
    }

    private fun publish() {
        snapshot = packages.values.toList()
        _entries.value = snapshot.flatMap { it.entries }
        _contributions.value = snapshot.flatMap { pkg ->
            pkg.plugins.flatMap { lp -> lp.contributions.slots.map { Contribution(lp.info.id, lp.info.name, lp.resources, it, lp.context) } }
        }
        _version.value = _version.value + 1
    }

    private fun unload(key: String) {
        val pkg = packages.remove(key) ?: return
        pkg.plugins.forEach { lp -> stop(lp) }
    }

    private fun loadBuiltIn(plugin: Plugin) {
        val info = safeInfo(plugin) ?: return
        val key = "builtin:${info.id}"
        val base = PluginEntry(key, null, info.id, info.name, info.summary, info.version, true, null, PluginStatus.ON, null, info.usesNetwork, info.outsideServices, info.requires)
        val (loaded, entry) = activate(plugin, info, app.resources, app.classLoader, base)
        packages[key] = LoadedPackage(key, null, null, listOfNotNull(loaded), listOf(entry))
    }

    private fun loadPackage(packageName: String) {
        val pm = app.packageManager
        val key = "pkg:$packageName"
        val ai = runCatching { appInfo(packageName) }.getOrNull() ?: return
        val label = pm.getApplicationLabel(ai).toString()
        val version = runCatching { packageVersion(packageName) }.getOrNull().orEmpty()
        val fp = fingerprint(packageName)
        val meta = ai.metaData ?: Bundle.EMPTY
        fun entry(status: PluginStatus, detail: String? = null) = PluginEntry(key, packageName, null, label, packageName, version, false, fp, status, detail)
        fun record(vararg entries: PluginEntry) {
            packages[key] = LoadedPackage(key, packageName, null, emptyList(), entries.toList())
        }

        val entryClass = meta.getString(RockboxSdk.META_ENTRY)
        val major = meta.getInt(RockboxSdk.META_SDK_MAJOR, -1)
        val minor = meta.getInt(RockboxSdk.META_SDK_MINOR, -1)
        when (val check = PluginRules.checkVersion(major, minor, RockboxSdk.major, RockboxSdk.minor)) {
            is PluginRules.VersionCheck.Ok -> Unit
            is PluginRules.VersionCheck.Problem -> return record(entry(PluginStatus.NEEDS_UPDATE, check.message))
        }
        if (entryClass.isNullOrBlank()) return record(entry(PluginStatus.FAILED, "It doesn't say which class to load."))
        if (!PluginRules.isTrusted(fp, hostFingerprint, store.trustedFingerprint(packageName))) {
            return record(entry(PluginStatus.UNTRUSTED, "From a developer you haven't trusted yet."))
        }
        if (_safeMode.value) return record(entry(PluginStatus.SAFE_MODE))

        val dexPath = (listOf(ai.sourceDir) + ai.splitSourceDirs.orEmpty()).joinToString(File.pathSeparator)
        val loader = PluginClassLoader(dexPath, ai.nativeLibraryDir, app.classLoader)
        val res = runCatching { pm.getResourcesForApplication(ai) }.getOrElse { return record(entry(PluginStatus.FAILED, it.message)) }
        val plugins = runCatching { instantiate(loader.loadClass(entryClass)) }.getOrElse {
            Log.w(TAG, "Couldn't load $packageName", it)
            return record(entry(PluginStatus.FAILED, "Couldn't load it: ${it.message ?: it.javaClass.simpleName}"))
        }
        val loaded = mutableListOf<LoadedPlugin>()
        val entries = mutableListOf<PluginEntry>()
        for (plugin in plugins) {
            val info = safeInfo(plugin)
            if (info == null) {
                entries += entry(PluginStatus.FAILED, "One of its plugins has no details.")
                continue
            }
            val base = PluginEntry(key, packageName, info.id, info.name, info.summary, version.ifBlank { info.version }, false, fp, PluginStatus.ON, null, info.usesNetwork, info.outsideServices, info.requires)
            if (packages.values.any { p -> p.entries.any { it.pluginId == info.id } } || entries.any { it.pluginId == info.id }) {
                entries += base.copy(status = PluginStatus.FAILED, detail = "Another plugin already uses the id “${info.id}”.")
                continue
            }
            val (lp, e) = activate(plugin, info, res, loader, base)
            lp?.let { loaded += it }
            entries += e
        }
        packages[key] = LoadedPackage(key, packageName, loader, loaded, entries)
    }

    private fun activate(plugin: Plugin, info: PluginInfo, res: Resources, loader: ClassLoader, base: PluginEntry): Pair<LoadedPlugin?, PluginEntry> {
        if (store.isCrashDisabled(info.id)) return null to base.copy(status = PluginStatus.CRASHED, detail = "${plural(store.crashCount(info.id), "crash", "crashes")} in the last day.")
        if (store.isDisabled(info.id)) return null to base.copy(status = PluginStatus.OFF)
        val ctx = HostPluginContext(info.id, info.name, app, res, loader, servicesProvider(), this)
        val c = Contributions()
        val registry = object : Registry {
            override fun slot(slot: Slot) { c.slots += slot }
            override fun source(source: LibrarySource) { c.sources += source }
            override fun connectionType(type: ConnectionType) { c.connectionTypes += type }
            override fun search(provider: SearchProvider) { c.search += provider }
            override fun acquirer(acquirer: Acquirer) { c.acquirers += acquirer }
            override fun lyrics(provider: LyricsProvider) { c.lyrics += provider }
            override fun playListener(listener: PlayListener) { c.listeners += listener }
            override fun mixes(provider: MixProvider) { c.mixes += provider }
            override fun radio(provider: RadioProvider) { c.radio += provider }
            override fun sync(task: SyncTask) { c.sync += task }
            override fun share(handler: ShareHandler) { c.share += handler }
            override fun notices(notices: Flow<List<Notice>>) { c.notices += notices }
            override fun service(name: String, handler: suspend (JsonObject) -> JsonObject?) { c.services[name] = handler }
        }
        store.markLoading(info.id)
        return try {
            plugin.onCreate(ctx, registry)
            LoadedPlugin(plugin, info, ctx, c, res) to base
        } catch (e: Throwable) {
            Log.w(TAG, "Plugin ${info.id} failed to start", e)
            ctx.scope.cancel()
            null to base.copy(status = PluginStatus.FAILED, detail = "Failed to start: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            store.clearLoading()
        }
    }

    private fun safeInfo(plugin: Plugin): PluginInfo? = runCatching { plugin.info }.getOrNull()

    private fun instantiate(cls: Class<*>): List<Plugin> = when (val obj = cls.getDeclaredConstructor().newInstance()) {
        is Plugin -> listOf(obj)
        is PluginBundle -> obj.plugins()
        else -> error("${cls.name} isn't a Plugin or PluginBundle")
    }

    @Suppress("DEPRECATION")
    private fun discover(): List<String> {
        val pm = app.packageManager
        val found = pm.queryIntentActivities(Intent(RockboxSdk.PLUGIN_ACTION), PackageManager.GET_META_DATA)
        return found.map { it.activityInfo.packageName }.filter { it != app.packageName }.distinct().sorted()
    }

    private fun isPlugin(packageName: String): Boolean = packageName in discover()

    private fun isInstalled(packageName: String): Boolean = runCatching { appInfo(packageName) }.isSuccess

    @Suppress("DEPRECATION")
    private fun appInfo(packageName: String): ApplicationInfo = app.packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)

    @Suppress("DEPRECATION")
    private fun packageVersion(packageName: String): String? = app.packageManager.getPackageInfo(packageName, 0).versionName

    @SuppressLint("PackageManagerGetSignatures")
    @Suppress("DEPRECATION")
    private fun fingerprint(packageName: String): String? = runCatching {
        val pm = app.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        }
        signatures?.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString(":") { "%02X".format(it) }
        }?.sorted()?.joinToString(",")
    }.getOrNull()

    private fun registerPackageWatcher() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val pkg = intent.data?.schemeSpecificPart ?: return
                if (pkg == app.packageName) return
                val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED && replacing) return
                if (intent.action == Intent.ACTION_PACKAGE_ADDED && replacing) return
                if (packages.containsKey("pkg:$pkg") || isPlugin(pkg)) reload(pkg)
            }
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    companion object {
        private const val TAG = "PluginHost"
        private const val ACTION_TIMEOUT_MS = 60_000L
        private const val MAX_REQUIREMENT_PASSES = 8
    }
}
