package app.dippd.music.library

import app.dippd.music.connections.ConnectionStore
import app.dippd.music.data.db.AppDatabase
import app.dippd.music.data.db.trackFromJson
import app.dippd.music.data.prefs.Prefs
import app.dippd.music.ui.common.withoutName
import app.dippd.rockbox.sdk.Capability
import app.dippd.rockbox.sdk.PlayHistory
import app.dippd.rockbox.sdk.PlayRecord
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ListeningHistory(
    private val connections: ConnectionStore,
    private val library: LibraryService,
    private val db: AppDatabase,
    private val prefs: () -> Prefs,
) {
    data class Source(val key: String, val name: String, val summary: String, val sharesStats: Boolean, val type: String? = null)

    data class Timeline(val plays: List<PlayRecord>, val needsSignIn: List<Source>, val totalsOnly: List<Source>, val fromServers: Boolean)

    data class PhonePlays(val track: Track, val plays: Long, val lastPlayed: Long)

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun invalidate() {
        cached = null
        timelineCache = null
        _version.update { it + 1 }
    }

    private val lock = Mutex()
    @Volatile private var cached: Pair<Any, List<Track>>? = null
    private var cachedAt = 0L

    fun sources(): List<Source> = buildList {
        add(Source(PHONE, "Plays on this phone", "Songs played in Rockbox, including music stored on the phone", true))
        for (c in connections.all.value) {
            val source = library.sourceFor(c.type) ?: continue
            val stats = runCatching { Capability.STATS in source.capabilities(c.id) }.getOrDefault(false)
            add(Source(c.id, c.name, listOf(source.name, withoutName(c.summary, c.name)).filter { it.isNotBlank() }.joinToString(" · "), stats, c.type))
        }
    }

    suspend fun tracks(): List<Track> = lock.withLock {
        val p = prefs()
        val included = sources().filter { it.sharesStats && it.key !in p.listeningExcluded }.map { it.key }
        val key = included to p.scrobble
        val now = System.currentTimeMillis()
        cached?.let { (k, v) -> if (k == key && now - cachedAt < CACHE_MS) return@withLock v }
        val result = withContext(Dispatchers.IO) { load(included.toSet(), p.scrobble) }
        cached = key to result
        cachedAt = now
        result
    }

    private val timelineLock = Mutex()
    @Volatile private var timelineCache: Triple<Any, Long, Timeline>? = null

    suspend fun plays(fromMs: Long, toMs: Long): Timeline = timelineLock.withLock {
        val p = prefs()
        val included = sources().filter { it.sharesStats && it.key !in p.listeningExcluded }
        val key = listOf(included.map { it.key }, p.scrobble, fromMs, toMs / CACHE_MS)
        val now = System.currentTimeMillis()
        timelineCache?.let { (k, at, v) -> if (k == key && now - at < CACHE_MS) return@withLock v }
        val result = withContext(Dispatchers.IO) { loadPlays(included, fromMs, toMs, p.scrobble) }
        timelineCache = Triple(key, now, result)
        result
    }

    private suspend fun loadPlays(included: List<Source>, fromMs: Long, toMs: Long, scrobbling: Boolean): Timeline = coroutineScope {
        val servers = included.mapNotNull { s -> connections.all.value.firstOrNull { it.id == s.key }?.let { s to it } }
        val results = servers.map { (s, c) ->
            async {
                val history = try {
                    library.sourceFor(c.type)?.playHistory(c.id, fromMs, toMs) ?: PlayHistory.Unsupported
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PlayHistory.Unsupported
                }
                s to history
            }
        }.awaitAll()
        val withHistory = results.filter { it.second is PlayHistory.Plays }.map { it.first.key }.toSet()
        val serverPlays = results.flatMap { (_, r) -> (r as? PlayHistory.Plays)?.plays.orEmpty() }
        val phone = if (included.any { it.key == PHONE }) {
            db.plays().countedBetween(fromMs, toMs).mapNotNull { e -> trackFromJson(e.trackJson)?.let { PlayRecord(it, e.playedAt, true) } }
        } else {
            emptyList()
        }
        Timeline(
            plays = (serverPlays + onlyNew(phone, withHistory, scrobbling)).sortedBy { it.playedAt },
            needsSignIn = results.filter { it.second is PlayHistory.NeedsSignIn }.map { it.first },
            totalsOnly = results.filter { it.second is PlayHistory.Unsupported }.map { it.first },
            fromServers = withHistory.isNotEmpty(),
        )
    }

    private suspend fun load(included: Set<String>, scrobbling: Boolean): List<Track> = coroutineScope {
        val servers = connections.all.value.filter { it.id in included }.map { c ->
            async {
                try {
                    library.sourceFor(c.type)?.statsSnapshot(c.id).orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }
            }
        }.awaitAll()
        val phone = PHONE in included
        val plays = if (phone) db.plays().perTrack().mapNotNull { r -> trackFromJson(r.trackJson)?.let { PhonePlays(it, r.plays.toLong(), r.lastPlayed) } } else emptyList()
        val likes = if (phone) db.likes().allNow().map { it.trackId }.toSet() else emptySet()
        val local = if (phone) runCatching { library.local.tracks() }.getOrDefault(emptyList()) else emptyList()
        merge(servers, local, plays, likes, scrobbling)
    }

    companion object {
        const val PHONE = "phone"
        private const val CACHE_MS = 2 * 60_000L

        fun onlyNew(phone: List<PlayRecord>, serversWithHistory: Set<String>, scrobbling: Boolean): List<PlayRecord> =
            phone.filterNot { scrobbling && it.track.id.source != LocalSource.SOURCE && it.track.id.connection in serversWithHistory }

        fun merge(
            servers: List<List<Track>>,
            phoneLibrary: List<Track>,
            phonePlays: List<PhonePlays>,
            phoneLikes: Set<String>,
            scrobbling: Boolean,
        ): List<Track> {
            val byId = LinkedHashMap<String, Track>()
            servers.flatten().forEach { byId.putIfAbsent(it.id.toString(), it) }
            phoneLibrary.forEach { byId.putIfAbsent(it.id.toString(), it.copy(stats = it.stats.copy(plays = 0, lastPlayed = null))) }
            for (p in phonePlays) {
                val id = p.track.id.toString()
                val existing = byId[id]
                if (existing == null) {
                    byId[id] = p.track.copy(stats = p.track.stats.copy(plays = p.plays, lastPlayed = p.lastPlayed, liked = id in phoneLikes, rating = null))
                    continue
                }
                val server = existing.stats.plays ?: 0
                val counted = existing.id.source != LocalSource.SOURCE && scrobbling
                val playsNow = if (counted) maxOf(server, p.plays) else server + p.plays
                val last = listOfNotNull(existing.stats.lastPlayed, p.lastPlayed).maxOrNull()
                byId[id] = existing.copy(stats = existing.stats.copy(plays = playsNow, lastPlayed = last))
            }
            for (id in phoneLikes) {
                val t = byId[id] ?: continue
                if (t.stats.liked != true) byId[id] = t.copy(stats = t.stats.copy(liked = true))
            }
            return byId.values.toList()
        }
    }
}
