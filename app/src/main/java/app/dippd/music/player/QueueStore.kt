package app.dippd.music.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.dippd.music.data.AppJson
import app.dippd.rockbox.sdk.Track
import kotlinx.serialization.Serializable
import java.io.File
import java.util.concurrent.atomic.AtomicLong

@Serializable
data class SavedQueue(
    val tracks: List<Track> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val order: List<Int>? = null,
    val stamp: Long = 0,
)

@Serializable
data class SavedPosition(val stamp: Long, val index: Int, val positionMs: Long)

class QueueStore(private val dir: File) {
    constructor(context: Context) : this(context.filesDir)

    class Snapshot(
        val tracks: List<String>,
        val kept: IntArray,
        val shuffle: Boolean,
        val repeatMode: Int,
        val order: List<Int>?,
        val stamp: Long,
    )

    data class Position(val index: Int, val positionMs: Long)

    private val file get() = File(dir, "queue.json")
    private val positionFile get() = File(dir, "queue-position.json")

    fun snapshot(player: Player, ranks: (List<Int>) -> List<Int>? = { null }): Snapshot {
        val count = player.mediaItemCount
        val tracks = ArrayList<String>(count)
        val kept = ArrayList<Int>(count)
        for (i in 0 until count) {
            val json = player.getMediaItemAt(i).mediaMetadata.extras?.getString(MediaItems.EXTRA_TRACK) ?: continue
            tracks += json
            kept += i
        }
        return Snapshot(tracks, kept.toIntArray(), player.shuffleModeEnabled, player.repeatMode, ranks(kept), nextStamp())
    }

    fun position(player: Player, snapshot: Snapshot): Position = position(snapshot, player.currentMediaItemIndex, player.currentPosition)

    fun position(snapshot: Snapshot, currentIndex: Int, currentPositionMs: Long): Position {
        val at = snapshot.kept.binarySearch(currentIndex)
        return if (at >= 0) Position(at, currentPositionMs.coerceAtLeast(0)) else Position(0, 0)
    }

    fun writeFull(snapshot: Snapshot, position: Position) {
        val text = StringBuilder(snapshot.tracks.sumOf { it.length + 1 } + 128).apply {
            append("{\"tracks\":[")
            snapshot.tracks.forEachIndexed { i, json ->
                if (i > 0) append(',')
                append(json)
            }
            append("],\"index\":").append(position.index)
            append(",\"positionMs\":").append(position.positionMs)
            append(",\"shuffle\":").append(snapshot.shuffle)
            append(",\"repeatMode\":").append(snapshot.repeatMode)
            snapshot.order?.let { order ->
                append(",\"order\":[")
                order.joinTo(this, ",")
                append(']')
            }
            append(",\"stamp\":").append(snapshot.stamp)
            append('}')
        }.toString()
        replace(file, text)
        positionFile.delete()
    }

    fun writePosition(snapshot: Snapshot, position: Position) {
        replace(positionFile, AppJson.encodeToString(SavedPosition.serializer(), SavedPosition(snapshot.stamp, position.index, position.positionMs)))
    }

    fun load(): SavedQueue? = runCatching {
        if (!file.exists()) return@runCatching null
        val queue = AppJson.decodeFromString(SavedQueue.serializer(), file.readText())
        val saved = runCatching {
            if (positionFile.exists()) AppJson.decodeFromString(SavedPosition.serializer(), positionFile.readText()) else null
        }.getOrNull()
        if (saved != null && saved.stamp == queue.stamp && saved.index in queue.tracks.indices) {
            queue.copy(index = saved.index, positionMs = saved.positionMs)
        } else {
            queue
        }
    }.getOrNull()

    fun clear() {
        file.delete()
        positionFile.delete()
    }

    fun mediaItems(queue: SavedQueue): List<MediaItem> = queue.tracks.map { MediaItems.track(it) }

    private fun replace(target: File, text: String) {
        val tmp = File(target.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    companion object {
        private val lastStamp = AtomicLong()

        private fun nextStamp(): Long = lastStamp.updateAndGet { maxOf(it + 1, System.currentTimeMillis()) }
    }
}
