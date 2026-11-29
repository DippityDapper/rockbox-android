package app.dippd.music.plugins

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Resources
import app.dippd.music.connections.ConnectionStore
import app.dippd.music.connections.PluginConnections
import app.dippd.music.connections.PluginSecrets
import app.dippd.music.connections.PluginSettingsStore
import app.dippd.music.library.LibraryService
import app.dippd.rockbox.sdk.Connections
import app.dippd.rockbox.sdk.History
import app.dippd.rockbox.sdk.HostLibrary
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.NetworkState
import app.dippd.rockbox.sdk.OfflineAccess
import app.dippd.rockbox.sdk.PlayerControl
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.PluginSettings
import app.dippd.rockbox.sdk.SecretStore
import app.dippd.rockbox.sdk.Services
import app.dippd.rockbox.sdk.okhttp.OkHttpAccess
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import java.io.File

class HostServices(
    val connections: ConnectionStore,
    val library: LibraryService,
    val history: History,
    val offline: OfflineAccess,
    val network: NetworkState,
    val player: PlayerControl,
    val okHttp: OkHttpClient,
    val notify: (pluginId: String, key: String, title: String, text: String, progress: Int?) -> Unit,
    val cancelNotification: (pluginId: String, key: String) -> Unit,
    val appVisible: () -> Boolean = { true },
    val calls: Map<String, suspend (JsonObject) -> JsonObject?> = emptyMap(),
)

class PluginAndroidContext(base: Context, private val res: Resources, private val loader: ClassLoader) : ContextWrapper(base) {
    override fun getResources(): Resources = res
    override fun getAssets(): AssetManager = res.assets
    override fun getClassLoader(): ClassLoader = loader
    override fun getApplicationContext(): Context = this
}

class HostPluginContext(
    override val pluginId: String,
    val pluginName: String,
    app: Application,
    res: Resources,
    loader: ClassLoader,
    services: HostServices,
    private val host: PluginHost,
) : PluginContext, OkHttpAccess {
    override val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> host.reportError(pluginId, e) },
    )
    override val android: Context = if (res === app.resources) app else PluginAndroidContext(app, res, loader)
    override val filesDir: File = File(app.filesDir, "plugins/$pluginId").apply { mkdirs() }
    override val cacheDir: File = File(app.cacheDir, "plugins/$pluginId").apply { mkdirs() }
    override val player: PlayerControl = services.player
    override val settings: PluginSettings = PluginSettingsStore(app, pluginId)
    override val secrets: SecretStore = PluginSecrets(app, pluginId)
    override val connections: Connections = PluginConnections(services.connections, pluginId, secrets)
    override val library: HostLibrary = services.library
    override val history: History = services.history
    override val offline: OfflineAccess = services.offline
    override val network: NetworkState = services.network
    override val services: Services = host.services(pluginId)
    override val okHttpClient: OkHttpClient = services.okHttp
    override val ui: HostUi = object : HostUi {
        override val appVisible: Boolean get() = services.appVisible()
        override fun showMessage(text: String) = host.emit(HostEvent.Message(text))
        override fun open(screen: String, args: JsonObject) = host.emit(HostEvent.Open(pluginId, screen, args))
        override fun openItem(id: ItemId) = host.emit(HostEvent.OpenItem(id))
        override fun openPlugin(pluginId: String, screen: String, args: JsonObject) = host.emit(HostEvent.Open(pluginId, screen, args))
        override fun notify(key: String, title: String, text: String, progress: Int?) = services.notify(pluginId, key, title, text, progress)
        override fun cancelNotification(key: String) = services.cancelNotification(pluginId, key)
    }
}
