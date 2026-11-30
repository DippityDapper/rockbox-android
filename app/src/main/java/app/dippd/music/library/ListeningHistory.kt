package app.dippd.music.library

import app.dippd.music.connections.ConnectionStore
import app.dippd.music.data.db.AppDatabase
import app.dippd.music.data.db.trackFromJson
import app.dippd.music.data.prefs.Prefs
import app.dippd.music.ui.common.withoutName
import app.dippd.rockbox.sdk.Capability
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ListeningHistory(
    private val connections: ConnectionStore,
    private val library: LibraryService,
    private val db: AppDatabase,
    private val prefs: () -> Prefs,
) {
    data class Source(val key: String, val name: String, val summary: String, val sharesStats: Boolean)

    data class PhonePlays(val track: Track, val plays: Long, val lastPlayed: Long)

    private val lock = Mutex()
    private var cached: Pair<Any, List<Track>>? = null
    private var cachedAt = 0L

    fun sources(): List<Source> = buildList {
        add(Source(PHONE, "Plays on this phone", "Songs played in Rockbox, including music stored on the phone", true))
        for (c in connections.all.value) {
            val source = library.sourceFor(c.type) ?: continue
            val stats = runCatching { Capability.STATS in source.capabilities(c.id) }.getOrDefault(false)
            add(Source(c.id, c.name, listOf(source.name, withoutName(c.summary, c.name)).filter { it.isNotBlank() }.joinToString(" · "), stats))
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
