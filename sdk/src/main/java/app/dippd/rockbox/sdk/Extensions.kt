package app.dippd.rockbox.sdk

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class LyricLine(
    val start: Long? = null,
    val value: String = "",
)

@Serializable
data class Lyrics(
    val lang: String? = null,
    val synced: Boolean = false,
    @SerialName("line") val lines: List<LyricLine> = emptyList(),
    val offset: Long = 0,
)

interface LyricsProvider {
    val id: String
    val label: String
    val priority: Int get() = 100
    fun accepts(track: Track): Boolean = true
    suspend fun lyrics(track: Track): Lyrics?
}

data class PlayInfo(val track: Track, val startedAt: Long, val listenedMs: Long)

interface PlayListener {
    val id: String
    val label: String
    suspend fun onStarted(play: PlayInfo) {}
    suspend fun onCounted(play: PlayInfo): Boolean = true
}

@Serializable
data class Mix(
    val id: String,
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
    val artwork: Artwork? = null,
    val topic: String = "",
)

data class MixRequest(val connection: Connection?, val topic: String? = null, val limit: Int = 50)

interface MixProvider {
    val id: String
    val label: String
    suspend fun mixes(request: MixRequest): List<Mix>
}

interface RadioProvider {
    val id: String
    fun accepts(seed: ItemId): Boolean
    suspend fun radio(seed: ItemId, limit: Int = 50): List<Track>
}

@Serializable
data class SearchHit(
    val id: String,
    val provider: String,
    val title: String,
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val durationMs: Long? = null,
    val url: String? = null,
    val badge: String? = null,
    val extras: JsonObject = JsonObject(emptyMap()),
)

interface SearchProvider {
    val id: String
    val label: String
    suspend fun search(query: String, page: Page = Page()): PageOf<SearchHit>
}

sealed interface AcquireTarget {
    data class Hit(val hit: SearchHit) : AcquireTarget
    data class Link(val url: String, val text: String = url) : AcquireTarget
}

interface Acquirer {
    val id: String
    val label: String
    fun accepts(target: AcquireTarget): Boolean
    suspend fun acquire(target: AcquireTarget, ui: HostUi)
}

data class TaskResult(val ok: Boolean, val message: String? = null)

interface TaskContext {
    val ui: HostUi
    fun progress(text: String)
}

data class Schedule(val everyMinutes: Long, val needsUnmetered: Boolean = false)

interface SyncTask {
    val id: String
    val label: String
    val summary: String get() = ""
    val schedule: Schedule? get() = null
    suspend fun run(ctx: TaskContext): TaskResult
}

interface ShareHandler {
    val id: String
    val label: String
    fun accepts(text: String): Boolean
    suspend fun handle(text: String, ui: HostUi)
}

interface Services {
    suspend fun call(name: String, request: JsonObject = JsonObject(emptyMap())): JsonObject?
    fun has(name: String): Boolean
}

interface PluginSettings {
    fun string(key: String): String?
    fun putString(key: String, value: String?)
    fun boolean(key: String, default: Boolean = false): Boolean = string(key)?.toBooleanStrictOrNull() ?: default
    fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())
    val changes: Flow<String>
}

interface SecretStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

interface NetworkState {
    val online: StateFlow<Boolean>
    val offlineMode: StateFlow<Boolean>
    fun reachable(connection: String): StateFlow<Boolean>
}

interface OfflineAccess {
    val downloaded: StateFlow<Set<String>>
    fun isDownloaded(id: ItemId): Boolean = id.toString() in downloaded.value
    suspend fun download(tracks: List<Track>)
    suspend fun remove(ids: List<ItemId>)
}

data class PlayRecord(val track: Track, val playedAt: Long, val counted: Boolean)

interface History {
    suspend fun recent(limit: Int = 100): List<PlayRecord>
    suspend fun topTracks(sinceMs: Long = 0, limit: Int = 50): List<Pair<Track, Int>>
    suspend fun listening(): List<Track>? = null
}

object Lrc {
    private val LINE = Regex("""^\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?](.*)$""")

    fun parse(text: String): Lyrics {
        val lines = text.lines()
        val synced = lines.mapNotNull { line ->
            LINE.find(line.trim())?.let { m ->
                val (min, sec, frac, words) = m.destructured
                val ms = when (frac.length) {
                    0 -> 0
                    1 -> frac.toInt() * 100
                    2 -> frac.toInt() * 10
                    else -> frac.take(3).toInt()
                }
                LyricLine(min.toLong() * 60_000 + sec.toLong() * 1000 + ms, words.trim())
            }
        }
        return if (synced.isNotEmpty()) Lyrics(synced = true, lines = synced.sortedBy { it.start })
        else Lyrics(synced = false, lines = lines.map { LyricLine(null, it) })
    }
}
