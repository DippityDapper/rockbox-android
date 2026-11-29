package app.dippd.music.offline

import android.content.Context
import app.dippd.music.data.AppJson
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.LyricLine
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class SavedLyricsLines(
    val lang: String? = null,
    val synced: Boolean = false,
    val line: List<LyricLine> = emptyList(),
    val offset: Long = 0,
)

@Serializable
data class SavedLyricsFile(val found: Boolean, val source: String? = null, val lyrics: SavedLyricsLines? = null)

object SavedLyrics {
    fun file(context: Context, id: ItemId): File =
        File(OfflineManager.folder(context, id.connection), "lyrics/${id.key.replace(Regex("[^A-Za-z0-9_-]"), "_")}.json")

    fun read(context: Context, id: ItemId): SavedLyricsFile? {
        val f = file(context, id)
        if (!f.exists()) return null
        return runCatching { AppJson.decodeFromString(SavedLyricsFile.serializer(), f.readText()) }.getOrNull()
    }

    fun write(context: Context, id: ItemId, content: SavedLyricsFile) {
        runCatching {
            val f = file(context, id).apply { parentFile?.mkdirs() }
            f.writeText(AppJson.encodeToString(SavedLyricsFile.serializer(), content))
        }
    }
}
