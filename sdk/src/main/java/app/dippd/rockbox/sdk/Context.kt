package app.dippd.rockbox.sdk

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import java.io.File

interface PluginContext {
    val pluginId: String
    val scope: CoroutineScope
    val android: Context
    val filesDir: File
    val cacheDir: File
    val ui: HostUi
    val player: PlayerControl
    val settings: PluginSettings
    val secrets: SecretStore
    val connections: Connections
    val library: HostLibrary
    val history: History
    val offline: OfflineAccess
    val network: NetworkState
    val services: Services
}

interface HostUi {
    val appVisible: Boolean get() = true
    fun showMessage(text: String)
    fun open(screen: String, args: JsonObject = JsonObject(emptyMap()))
    fun openItem(id: ItemId) {}
    fun openPlugin(pluginId: String, screen: String, args: JsonObject = JsonObject(emptyMap())) {}
    fun notify(key: String, title: String, text: String, progress: Int? = null) {}
    fun cancelNotification(key: String) {}
}

interface PlayerControl {
    val nowPlaying: StateFlow<Track?>
    val isPlaying: StateFlow<Boolean>
    fun positionMs(): Long
    fun play(tracks: List<Track>, startIndex: Int = 0)
    fun playNext(tracks: List<Track>)
    fun addToQueue(tracks: List<Track>)
    fun pause() {}
    fun resume() {}
    fun seekTo(positionMs: Long) {}
    fun playStream(request: StreamRequest.Http, title: String, subtitle: String, artworkUrl: String? = null) {}
    fun playPreview(request: StreamRequest.Http, preview: PreviewInfo) = playStream(request, preview.title, preview.subtitle, preview.artworkUrl)
    fun previewDownloaded(key: String, track: ItemId) {}
}

data class PreviewInfo(
    val key: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String? = null,
    val download: ScreenLink? = null,
)

data class ScreenLink(val pluginId: String, val screen: String, val args: JsonObject = JsonObject(emptyMap()))
