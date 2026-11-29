package app.dippd.music.data.migration

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.content.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.WorkManager
import app.dippd.music.connections.ConnectionStore
import app.dippd.music.connections.PluginConnections
import app.dippd.music.connections.PluginSecrets
import app.dippd.music.connections.SavedConnections
import app.dippd.music.data.AppJson
import app.dippd.music.data.settings.KeystoreCipher
import app.dippd.rockbox.sdk.Connection
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

@Serializable
data class LegacySubsonicCredentials(val username: String, val salt: String, val token: String)

@Serializable
data class LegacyProfile(
    val id: String,
    val name: String,
    val navidromeUrl: String,
    val serviceUrl: String? = null,
    val username: String,
    val isAdmin: Boolean = false,
    val subsonic: LegacySubsonicCredentials? = null,
    val tokens: JsonObject? = null,
)

@Serializable
data class LegacyProfiles(val profiles: List<LegacyProfile> = emptyList(), val activeId: String? = null)

private val Context.legacySettings by preferencesDataStore(name = "settings")

object LegacyData {
    const val NAVIDROME_PLUGIN = "navidrome"
    const val QUARRY_PLUGIN = "quarry"
    private const val FLAG = "migrated_v2"

    fun backupBeforeOpen(context: Context) {
        val db = context.getDatabasePath("music.db")
        if (!db.exists()) return
        val version = runCatching {
            SQLiteDatabase.openDatabase(db.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
        }.getOrDefault(0)
        if (version != 1) return
        val backup = File(context.filesDir, "backup-v1").apply { mkdirs() }
        listOf(db, File(db.path + "-wal"), File(db.path + "-shm")).filter { it.exists() }.forEach {
            it.copyTo(File(backup, it.name), overwrite = true)
        }
        File(context.filesDir, "datastore").listFiles()?.forEach { it.copyTo(File(backup, it.name), overwrite = true) }
        context.filesDir.listFiles { f -> f.name.startsWith("queue-") }?.forEach { it.copyTo(File(backup, it.name), overwrite = true) }
        File(context.filesDir.parentFile, "shared_prefs").listFiles()?.forEach { it.copyTo(File(backup, "prefs-" + it.name), overwrite = true) }
    }

    suspend fun migrate(context: Context, store: ConnectionStore) {
        val flags = context.getSharedPreferences("migrations", Context.MODE_PRIVATE)
        if (flags.getBoolean(FLAG, false)) return
        val profiles = readProfiles(context)
        if (profiles != null && profiles.profiles.isNotEmpty() && store.all.value.isEmpty()) {
            val connections = mutableListOf<Connection>()
            val navidromeSecrets = PluginConnections(store, NAVIDROME_PLUGIN, PluginSecrets(context, NAVIDROME_PLUGIN))
            val quarrySecrets = PluginConnections(store, QUARRY_PLUGIN, PluginSecrets(context, QUARRY_PLUGIN))
            for (p in profiles.profiles) {
                val host = p.navidromeUrl.substringAfter("://").trimEnd('/')
                connections += Connection(
                    id = p.id,
                    type = "navidrome",
                    pluginId = NAVIDROME_PLUGIN,
                    name = p.name,
                    config = JsonObject(
                        mapOf(
                            "url" to JsonPrimitive(p.navidromeUrl),
                            "username" to JsonPrimitive(p.username),
                            "summary" to JsonPrimitive("${p.username} · $host"),
                        ),
                    ),
                )
                p.subsonic?.let { navidromeSecrets.setSecrets(p.id, mapOf("username" to it.username, "salt" to it.salt, "token" to it.token)) }
                val serviceUrl = p.serviceUrl
                if (serviceUrl != null) {
                    val quarryId = "${p.id}-quarry"
                    connections += Connection(
                        id = quarryId,
                        type = "quarry",
                        pluginId = QUARRY_PLUGIN,
                        name = "Quarry",
                        config = JsonObject(
                            mapOf(
                                "url" to JsonPrimitive(serviceUrl),
                                "username" to JsonPrimitive(p.username),
                                "isAdmin" to JsonPrimitive(p.isAdmin),
                                "summary" to JsonPrimitive("${p.username} · ${serviceUrl.substringAfter("://").trimEnd('/')}"),
                            ),
                        ),
                        linkedTo = p.id,
                    )
                    p.tokens?.let { quarrySecrets.setSecrets(quarryId, mapOf("tokens" to AppJson.encodeToString(JsonObject.serializer(), it))) }
                }
            }
            store.replaceAll(SavedConnections(connections, profiles.activeId ?: profiles.profiles.first().id))
            migrateQueue(context, profiles.activeId ?: profiles.profiles.first().id)
        }
        runCatching {
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork("offline-downloads")
            work.cancelUniqueWork("smart-downloads")
            work.cancelUniqueWork("smart-downloads-now")
        }
        flags.edit(commit = true) { putBoolean(FLAG, true) }
    }

    private suspend fun readProfiles(context: Context): LegacyProfiles? = runCatching {
        val prefs = context.legacySettings.data.first()
        val encrypted = prefs[stringPreferencesKey("profiles_enc")] ?: return null
        val json = KeystoreCipher("app_secrets").decrypt(encrypted) ?: return null
        AppJson.decodeFromString(LegacyProfiles.serializer(), json)
    }.getOrNull()

    private fun migrateQueue(context: Context, activeProfile: String) {
        val old = File(context.filesDir, "queue-$activeProfile.json")
        val target = File(context.filesDir, "queue.json")
        if (!old.exists() || target.exists()) return
        runCatching {
            val converted = QueueConversion.convert(old.readText(), activeProfile) ?: return
            target.writeText(converted)
        }
    }
}
