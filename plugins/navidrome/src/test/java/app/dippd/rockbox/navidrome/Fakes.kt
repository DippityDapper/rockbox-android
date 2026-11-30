package app.dippd.rockbox.navidrome

import android.content.Context
import app.dippd.rockbox.sdk.Acquirer
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.ConnectionDraft
import app.dippd.rockbox.sdk.ConnectionType
import app.dippd.rockbox.sdk.Connections
import app.dippd.rockbox.sdk.History
import app.dippd.rockbox.sdk.HostLibrary
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.LibrarySource
import app.dippd.rockbox.sdk.LyricsProvider
import app.dippd.rockbox.sdk.MixProvider
import app.dippd.rockbox.sdk.NetworkState
import app.dippd.rockbox.sdk.OfflineAccess
import app.dippd.rockbox.sdk.PlayListener
import app.dippd.rockbox.sdk.PlayerControl
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.PluginSettings
import app.dippd.rockbox.sdk.RadioProvider
import app.dippd.rockbox.sdk.Registry
import app.dippd.rockbox.sdk.SearchProvider
import app.dippd.rockbox.sdk.SecretStore
import app.dippd.rockbox.sdk.Services
import app.dippd.rockbox.sdk.ShareHandler
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.SyncTask
import app.dippd.rockbox.sdk.okhttp.OkHttpAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import java.io.File

class FakeConnections(connections: List<Connection>, private val secrets: MutableMap<String, Map<String, String>>) : Connections {
    override val all = MutableStateFlow(connections)
    override val active = MutableStateFlow(connections.firstOrNull())
    override fun get(id: String): Connection? = all.value.firstOrNull { it.id == id }
    override suspend fun save(type: String, draft: ConnectionDraft): Connection = throw UnsupportedOperationException()
    override suspend fun update(connection: Connection) {}
    override suspend fun remove(id: String) {
        all.value = all.value.filter { it.id != id }
    }
    override suspend fun activate(id: String) {}
    override fun secrets(connectionId: String): Map<String, String> = secrets[connectionId].orEmpty()
    override suspend fun setSecrets(connectionId: String, secrets: Map<String, String>) {
        this.secrets[connectionId] = secrets
    }
}

class FakeContext(
    override val connections: Connections,
    override val filesDir: File,
    override val scope: CoroutineScope,
) : PluginContext, OkHttpAccess {
    override val okHttpClient: OkHttpClient = OkHttpClient()
    override val pluginId = "navidrome"
    override val cacheDir: File get() = filesDir
    override val android: Context get() = throw UnsupportedOperationException()
    override val ui: HostUi get() = throw UnsupportedOperationException()
    override val player: PlayerControl get() = throw UnsupportedOperationException()
    override val settings: PluginSettings = object : PluginSettings {
        private val values = HashMap<String, String>()
        override val changes: kotlinx.coroutines.flow.Flow<String> = kotlinx.coroutines.flow.emptyFlow()
        override fun string(key: String): String? = values[key]
        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }
    override val secrets: SecretStore get() = throw UnsupportedOperationException()
    override val library: HostLibrary get() = throw UnsupportedOperationException()
    override val history: History get() = throw UnsupportedOperationException()
    override val offline: OfflineAccess get() = throw UnsupportedOperationException()
    override val network: NetworkState get() = throw UnsupportedOperationException()
    override val services: Services get() = throw UnsupportedOperationException()
}

class FakeRegistry : Registry {
    val listeners = mutableListOf<PlayListener>()
    val lyrics = mutableListOf<LyricsProvider>()
    override fun slot(slot: Slot) {}
    override fun source(source: LibrarySource) {}
    override fun connectionType(type: ConnectionType) {}
    override fun search(provider: SearchProvider) {}
    override fun acquirer(acquirer: Acquirer) {}
    override fun lyrics(provider: LyricsProvider) {
        lyrics += provider
    }
    override fun playListener(listener: PlayListener) {
        listeners += listener
    }
    override fun mixes(provider: MixProvider) {}
    override fun radio(provider: RadioProvider) {}
    override fun sync(task: SyncTask) {}
    override fun share(handler: ShareHandler) {}
    override fun service(name: String, handler: suspend (JsonObject) -> JsonObject?) {}
}

fun navidromeConnection(id: String, url: String, username: String = "alice") = Connection(
    id = id,
    type = SOURCE,
    pluginId = "navidrome",
    name = url.substringAfter("://").trimEnd('/'),
    config = JsonObject(mapOf("url" to JsonPrimitive(url), "username" to JsonPrimitive(username))),
)

fun signedIn(username: String = "alice") = mapOf("username" to username, "salt" to "c19b2d", "token" to "26719a1196d2a940705a59634eb18eab")

fun ok(body: String = "") = """{"subsonic-response":{"status":"ok","version":"1.16.1"${if (body.isEmpty()) "" else ",$body"}}}"""

fun failed(code: Int, message: String = "error $code") =
    """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":$code,"message":"$message"}}}"""
