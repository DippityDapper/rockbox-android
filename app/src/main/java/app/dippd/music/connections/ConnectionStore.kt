package app.dippd.music.connections

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.dippd.music.data.AppJson
import app.dippd.music.data.settings.KeystoreCipher
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.ConnectionDraft
import app.dippd.rockbox.sdk.Connections
import app.dippd.rockbox.sdk.PluginSettings
import app.dippd.rockbox.sdk.SecretStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

@Serializable
data class SavedConnections(
    val connections: List<Connection> = emptyList(),
    val activeId: String? = null,
)

class ConnectionStore(private val context: Context) {
    private val file = File(context.filesDir, "connections.json")
    private val mutex = Mutex()
    private val state = MutableStateFlow(read())

    private val _all = MutableStateFlow(state.value.connections)
    val all: StateFlow<List<Connection>> = _all.asStateFlow()

    private val _active = MutableStateFlow(activeOf(state.value))
    val active: StateFlow<Connection?> = _active.asStateFlow()

    private val _signedIn = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val signedIn: SharedFlow<String> = _signedIn.asSharedFlow()

    fun markSignedIn(id: String) {
        _signedIn.tryEmit(id)
    }

    private val _saved = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val saved: SharedFlow<String> = _saved.asSharedFlow()

    fun markSaved(id: String) {
        _saved.tryEmit(id)
    }

    fun get(id: String): Connection? = state.value.connections.firstOrNull { it.id == id }

    fun linkedTo(id: String, type: String): Connection? = state.value.connections.firstOrNull { it.linkedTo == id && it.type == type }

    suspend fun upsert(connection: Connection, activate: Boolean = false) = change { s ->
        val list = s.connections.filter { it.id != connection.id } + connection
        s.copy(connections = list, activeId = if (activate || s.activeId == null) connection.id else s.activeId)
    }

    suspend fun remove(id: String) = change { s ->
        val list = s.connections.filter { it.id != id && it.linkedTo != id }
        s.copy(connections = list, activeId = if (s.activeId == id) list.firstOrNull { it.linkedTo == null }?.id else s.activeId)
    }

    suspend fun activate(id: String) = change { s -> if (s.connections.any { it.id == id }) s.copy(activeId = id) else s }

    suspend fun replaceAll(saved: SavedConnections) = change { saved }

    private suspend fun change(transform: (SavedConnections) -> SavedConnections) = mutex.withLock {
        val next = transform(state.value)
        write(next)
        state.value = next
        _all.value = next.connections
        _active.value = activeOf(next)
    }

    private fun activeOf(s: SavedConnections): Connection? =
        s.connections.firstOrNull { it.id == s.activeId } ?: s.connections.firstOrNull { it.linkedTo == null }

    private fun read(): SavedConnections = runCatching {
        if (!file.exists()) SavedConnections() else AppJson.decodeFromString(SavedConnections.serializer(), file.readText())
    }.getOrDefault(SavedConnections())

    private fun write(saved: SavedConnections) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(AppJson.encodeToString(SavedConnections.serializer(), saved))
        tmp.renameTo(file)
    }
}

class PluginSecrets(context: Context, pluginId: String) : SecretStore {
    private val prefs = context.getSharedPreferences("secrets.$pluginId", Context.MODE_PRIVATE)
    private val cipher = KeystoreCipher("plugin.$pluginId")

    override fun get(key: String): String? = prefs.getString(key, null)?.let(cipher::decrypt)

    override fun put(key: String, value: String?) = prefs.edit(commit = true) {
        if (value == null) remove(key) else putString(key, cipher.encrypt(value))
    }
}

class PluginSettingsStore(context: Context, pluginId: String) : PluginSettings {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings.$pluginId", Context.MODE_PRIVATE)

    override fun string(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String?) = prefs.edit {
        if (value == null) remove(key) else putString(key, value)
    }

    override val changes: Flow<String> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key != null) trySend(key) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

class PluginConnections(
    private val store: ConnectionStore,
    private val pluginId: String,
    private val secrets: SecretStore,
) : Connections {
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())

    override val all: StateFlow<List<Connection>> get() = store.all
    override val active: StateFlow<Connection?> get() = store.active

    override fun get(id: String): Connection? = store.get(id)

    override suspend fun save(type: String, draft: ConnectionDraft): Connection {
        val connection = Connection(
            id = draft.id ?: UUID.randomUUID().toString(),
            type = type,
            pluginId = pluginId,
            name = draft.name,
            config = draft.config,
            linkedTo = draft.linkedTo,
        )
        if (draft.secrets.isNotEmpty()) setSecrets(connection.id, draft.secrets)
        store.upsert(connection, activate = draft.linkedTo == null)
        store.markSignedIn(connection.id)
        store.markSaved(connection.id)
        return connection
    }

    override suspend fun update(connection: Connection) = store.upsert(connection.copy(pluginId = pluginId))

    override suspend fun remove(id: String) {
        setSecrets(id, emptyMap())
        store.remove(id)
    }

    override suspend fun activate(id: String) = store.activate(id)

    override fun secrets(connectionId: String): Map<String, String> =
        secrets.get("connection.$connectionId")?.let { runCatching { AppJson.decodeFromString(mapSerializer, it) }.getOrNull() }.orEmpty()

    override suspend fun setSecrets(connectionId: String, secrets: Map<String, String>) {
        this.secrets.put("connection.$connectionId", if (secrets.isEmpty()) null else AppJson.encodeToString(mapSerializer, secrets))
        if (secrets.isNotEmpty()) store.markSignedIn(connectionId)
    }
}
