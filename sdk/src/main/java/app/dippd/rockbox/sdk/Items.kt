package app.dippd.rockbox.sdk

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
enum class Kind(val code: String) {
    @SerialName("t") TRACK("t"),
    @SerialName("al") ALBUM("al"),
    @SerialName("ar") ARTIST("ar"),
    @SerialName("pl") PLAYLIST("pl"),
    @SerialName("g") GENRE("g"),
    @SerialName("f") FOLDER("f");

    companion object {
        fun of(code: String): Kind? = entries.firstOrNull { it.code == code }
    }
}

@Serializable
data class ItemId(val kind: Kind, val source: String, val connection: String, val key: String) {
    override fun toString(): String = "${kind.code}:$source:$connection:$key"

    fun withKind(kind: Kind): ItemId = copy(kind = kind)

    companion object {
        fun parse(text: String): ItemId? {
            val parts = text.split(":", limit = 4)
            if (parts.size != 4) return null
            val kind = Kind.of(parts[0]) ?: return null
            if (parts[1].isEmpty() || parts[3].isEmpty()) return null
            return ItemId(kind, parts[1], parts[2], parts[3])
        }
    }
}

@Serializable
data class Artwork(val source: String, val connection: String, val key: String) {
    override fun toString(): String = "$source:$connection:$key"

    companion object {
        fun parse(text: String): Artwork? {
            val parts = text.split(":", limit = 3)
            return if (parts.size == 3 && parts[2].isNotEmpty()) Artwork(parts[0], parts[1], parts[2]) else null
        }
    }
}

@Serializable
data class Ref(val id: ItemId? = null, val name: String)

@Serializable
data class ReplayGain(
    val trackGain: Float? = null,
    val albumGain: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
    val baseGain: Float? = null,
)

@Serializable
data class TrackStats(
    val plays: Long? = null,
    val lastPlayed: Long? = null,
    val liked: Boolean? = null,
    val rating: Int? = null,
    val added: Long? = null,
)

@Serializable
data class AudioFormat(
    val suffix: String? = null,
    val mimeType: String? = null,
    val bitRate: Int? = null,
    val sizeBytes: Long? = null,
)

@Serializable
sealed interface Item {
    val id: ItemId
    val title: String
    val artwork: Artwork?
}

@Serializable
@SerialName("track")
data class Track(
    override val id: ItemId,
    override val title: String,
    val artists: List<Ref> = emptyList(),
    val album: Ref? = null,
    val albumArtist: String? = null,
    val durationMs: Long? = null,
    val trackNo: Int? = null,
    val discNo: Int? = null,
    val year: Int? = null,
    val genres: List<String> = emptyList(),
    override val artwork: Artwork? = null,
    val replayGain: ReplayGain? = null,
    val stats: TrackStats = TrackStats(),
    val format: AudioFormat? = null,
    val extras: JsonObject = JsonObject(emptyMap()),
) : Item {
    val artistLine: String get() = artists.joinToString(", ") { it.name }
}

@Serializable
@SerialName("collection")
data class Collection(
    override val id: ItemId,
    override val title: String,
    val subtitle: String? = null,
    override val artwork: Artwork? = null,
    val count: Int? = null,
    val year: Int? = null,
    val owner: Ref? = null,
    val durationMs: Long? = null,
    val readOnly: Boolean = false,
    val extras: JsonObject = JsonObject(emptyMap()),
) : Item
