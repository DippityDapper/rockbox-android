package app.dippd.rockbox.sdk

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class Connection(
    val id: String,
    val type: String,
    val pluginId: String,
    val name: String,
    val config: JsonObject = JsonObject(emptyMap()),
    val linkedTo: String? = null,
) {
    val summary: String get() = (config["summary"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
}

class SignInRequiredException(val connectionId: String, message: String = "Sign in again") : IllegalStateException(message)

data class ConnectionDraft(
    val name: String,
    val config: JsonObject,
    val secrets: Map<String, String> = emptyMap(),
    val linkedTo: String? = null,
    val id: String? = null,
)

interface SetupScope {
    val ui: HostUi
    val existing: Connection?
    suspend fun save(draft: ConnectionDraft): Connection
    fun done()
    fun cancel()
}

interface ConnectionType {
    val id: String
    val label: String
    val summary: String
    val icon: ImageVector

    @Composable
    fun Setup(scope: SetupScope)

    suspend fun onRemoved(connection: Connection) {}
}

interface Connections {
    val all: StateFlow<List<Connection>>
    val active: StateFlow<Connection?>
    fun get(id: String): Connection?
    suspend fun save(type: String, draft: ConnectionDraft): Connection
    suspend fun update(connection: Connection)
    suspend fun remove(id: String)
    suspend fun activate(id: String)
    fun secrets(connectionId: String): Map<String, String>
    suspend fun setSecrets(connectionId: String, secrets: Map<String, String>)
}
