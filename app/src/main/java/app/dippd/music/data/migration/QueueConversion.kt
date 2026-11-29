package app.dippd.music.data.migration

import app.dippd.music.data.AppJson
import app.dippd.music.player.SavedQueue
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Track
import kotlinx.serialization.Serializable

@Serializable
data class LegacyQueueItem(
    val mediaId: String,
    val uri: String = "",
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val artwork: String? = null,
    val songJson: String? = null,
)

@Serializable
data class LegacyQueue(
    val items: List<LegacyQueueItem> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = 0,
)

object QueueConversion {
    fun convert(json: String, connection: String): String? {
        val old = runCatching { AppJson.decodeFromString(LegacyQueue.serializer(), json) }.getOrNull() ?: return null
        val converted = old.items.withIndex().mapNotNull { (i, item) -> toTrack(item, connection)?.let { i to it } }
        if (converted.isEmpty()) return null
        val index = converted.indexOfFirst { it.first == old.index }.coerceAtLeast(0)
        val queue = SavedQueue(
            tracks = converted.map { it.second },
            index = index,
            positionMs = if (converted.any { it.first == old.index }) old.positionMs else 0,
            shuffle = old.shuffle,
            repeatMode = old.repeatMode,
        )
        return AppJson.encodeToString(SavedQueue.serializer(), queue)
    }

    private fun toTrack(item: LegacyQueueItem, connection: String): Track? = when {
        item.mediaId.startsWith("song:") -> item.songJson?.let { Legacy.parse(it) }?.let { Legacy.toTrack(it, connection) }
        item.mediaId.startsWith("local:") -> Track(
            id = ItemId(Kind.TRACK, "local", "device", item.mediaId.removePrefix("local:")),
            title = item.title ?: "Unknown",
            artists = listOfNotNull(item.artist?.let { app.dippd.rockbox.sdk.Ref(null, it) }),
            album = item.album?.let { app.dippd.rockbox.sdk.Ref(null, it) },
        )
        else -> null
    }
}
