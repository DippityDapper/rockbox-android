package app.dippd.music.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.dippd.music.data.AppJson
import app.dippd.rockbox.sdk.Track
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class SavedQueue(
    val tracks: List<Track> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val order: List<Int>? = null,
)

class QueueStore(private val context: Context) {
    private val file get() = File(context.filesDir, "queue.json")

    fun save(player: Player, ranks: (List<Int>) -> List<Int>? = { null }) {
        val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        val keep = items.withIndex().mapNotNull { (i, item) -> MediaItems.trackOf(item)?.let { i to it } }
        val current = player.currentMediaItemIndex
        val newIndex = keep.indexOfFirst { it.first == current }.coerceAtLeast(0)
        val queue = SavedQueue(
            tracks = keep.map { it.second },
            index = newIndex,
            positionMs = if (keep.any { it.first == current }) player.currentPosition.coerceAtLeast(0) else 0,
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            order = ranks(keep.map { it.first }),
        )
        val tmp = File(file.path + ".tmp")
        tmp.writeText(AppJson.encodeToString(SavedQueue.serializer(), queue))
        tmp.renameTo(file)
    }

    fun load(): SavedQueue? = runCatching {
        if (!file.exists()) null else AppJson.decodeFromString(SavedQueue.serializer(), file.readText())
    }.getOrNull()

    fun clear() {
        file.delete()
    }

    fun mediaItems(queue: SavedQueue): List<MediaItem> = queue.tracks.map { MediaItems.track(it) }
}
