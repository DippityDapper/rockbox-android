package app.dippd.music

import android.content.Context
import android.util.Log
import app.dippd.music.connections.ConnectionStore
import app.dippd.music.connections.PluginConnections
import app.dippd.music.connections.PluginSecrets
import app.dippd.music.data.AppJson
import app.dippd.music.data.migration.LegacyData
import app.dippd.rockbox.sdk.Connection
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.UUID

object DebugHooks {
    @Serializable
    private data class ImportFile(
        val name: String? = null,
        val navidromeUrl: String,
        val serviceUrl: String? = null,
        val tokens: JsonObject,
    )

    suspend fun importProfile(context: Context, store: ConnectionStore) {
        val file = File(context.getExternalFilesDir(null) ?: return, "import-profile.json")
        if (!file.exists()) return
        try {
            val data = AppJson.decodeFromString(ImportFile.serializer(), file.readText())
            val subsonic = data.tokens["subsonic"]?.jsonObject ?: error("the session has no Subsonic credentials")
            val user = data.tokens["user"]?.jsonObject
            val username = user?.get("username")?.jsonPrimitive?.content ?: subsonic["username"]!!.jsonPrimitive.content
            val isAdmin = (user?.get("is_admin") ?: user?.get("isAdmin"))?.jsonPrimitive?.booleanOrNull ?: false
            val id = UUID.randomUUID().toString()
            val host = data.navidromeUrl.substringAfter("://").trimEnd('/')
            val navidrome = Connection(
                id = id,
                type = "navidrome",
                pluginId = LegacyData.NAVIDROME_PLUGIN,
                name = data.name ?: host,
                config = JsonObject(mapOf("url" to JsonPrimitive(data.navidromeUrl), "username" to JsonPrimitive(username), "summary" to JsonPrimitive("$username · $host"))),
            )
            PluginConnections(store, LegacyData.NAVIDROME_PLUGIN, PluginSecrets(context, LegacyData.NAVIDROME_PLUGIN)).setSecrets(
                id,
                mapOf(
                    "username" to subsonic["username"]!!.jsonPrimitive.content,
                    "salt" to subsonic["salt"]!!.jsonPrimitive.content,
                    "token" to subsonic["token"]!!.jsonPrimitive.content,
                ),
            )
            store.upsert(navidrome, activate = true)
            data.serviceUrl?.let { url ->
                val quarryId = "$id-quarry"
                store.upsert(
                    Connection(
                        id = quarryId,
                        type = "quarry",
                        pluginId = LegacyData.QUARRY_PLUGIN,
                        name = "Quarry",
                        config = JsonObject(
                            mapOf(
                                "url" to JsonPrimitive(url),
                                "username" to JsonPrimitive(username),
                                "isAdmin" to JsonPrimitive(isAdmin),
                                "summary" to JsonPrimitive("$username · ${url.substringAfter("://").trimEnd('/')}"),
                            ),
                        ),
                        linkedTo = id,
                    ),
                )
                PluginConnections(store, LegacyData.QUARRY_PLUGIN, PluginSecrets(context, LegacyData.QUARRY_PLUGIN))
                    .setSecrets(quarryId, mapOf("tokens" to AppJson.encodeToString(JsonObject.serializer(), data.tokens)))
            }
            Log.i("DebugHooks", "imported a connection for ${data.navidromeUrl}")
        } catch (e: Exception) {
            Log.w("DebugHooks", "import-profile.json not imported: ${e.message}")
        } finally {
            file.delete()
        }
    }
}
