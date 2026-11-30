package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.NavJson as AppJson
import app.dippd.rockbox.navidrome.api.Song
import app.dippd.rockbox.navidrome.api.SubsonicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File

class LibrarySnapshot(
    private val dir: File,
    private val subsonic: SubsonicRepository,
    private val connectionId: String,
    profile: String,
    private val metered: () -> Boolean = { false },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    @Serializable
    data class Data(val profileId: String, val takenAt: Long, val songs: List<Song>)

    private val pid = "$connectionId-$profile"
    private val lock = Mutex()
    private var cached: Data? = null
    private var partial: MutableList<Song>? = null
    private var partialStartedAt = 0L

    suspend fun get(force: Boolean = false, maxAgeMs: Long = 6 * 3600_000L, notBefore: Long = 0L): Data? = lock.withLock {
        val now = clock()
        val since = notBefore.takeIf { it <= now } ?: 0L
        val known = cached ?: withContext(Dispatchers.IO) { load() }?.also { cached = it }
        if (!force && known != null && known.takenAt >= since) {
            val age = now - known.takenAt
            if (age < maxAgeMs || (age < METERED_MAX_AGE && metered())) return known
        }
        val fresh = try {
            fetchAll(now, since)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return known
        withContext(Dispatchers.IO) { save(fresh) }
        cached = fresh
        fresh
    }

    private suspend fun fetchAll(now: Long, since: Long): Data {
        val progress = partial?.takeIf { now - partialStartedAt < PARTIAL_MAX_AGE && partialStartedAt >= since }
            ?: mutableListOf<Song>().also {
                partial = it
                partialStartedAt = now
            }
        while (progress.size < MAX_SONGS) {
            val page = subsonic.search("", songCount = PAGE, songOffset = progress.size, artistCount = 0, albumCount = 0).song
            progress += page
            if (page.size < PAGE) break
        }
        partial = null
        return Data(pid, partialStartedAt, progress.distinctBy { it.id })
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun read(f: File): Data? = try {
        if (f.exists()) f.inputStream().buffered().use { AppJson.decodeFromStream(Data.serializer(), it) } else null
    } catch (e: Exception) {
        null
    }

    private fun load(): Data? {
        read(fileFor(dir, pid))?.takeIf { it.profileId == pid }?.let { return it }
        if (fileFor(dir, pid).exists()) return null
        val legacy = File(dir, "library-$connectionId.json")
        val old = read(legacy)?.takeIf { it.profileId == connectionId } ?: return null
        val moved = old.copy(profileId = pid)
        save(moved)
        legacy.delete()
        return moved
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun save(d: Data) {
        try {
            val tmp = File(dir, "library-${d.profileId}.json.tmp")
            tmp.outputStream().buffered().use { AppJson.encodeToStream(Data.serializer(), d, it) }
            if (!tmp.renameTo(fileFor(dir, d.profileId))) tmp.delete()
        } catch (e: Exception) {
            File(dir, "library-${d.profileId}.json.tmp").delete()
        }
    }

    companion object {
        private const val PAGE = 500
        private const val MAX_SONGS = 30_000
        private const val PARTIAL_MAX_AGE = 3_600_000L
        private const val METERED_MAX_AGE = 7 * 24 * 3_600_000L

        fun profile(url: String, username: String): String =
            Integer.toHexString("${url.trim().trimEnd('/').lowercase()}|${username.trim().lowercase()}".hashCode())

        private fun fileFor(dir: File, pid: String) = File(dir, "library-$pid.json")

        private fun belongsTo(name: String, connectionId: String): Boolean =
            name == "library-$connectionId.json" ||
                name == "library-$connectionId.json.tmp" ||
                (name.startsWith("library-$connectionId-") && (name.endsWith(".json") || name.endsWith(".json.tmp")))

        fun deleteFiles(dir: File, connectionId: String, keepProfile: String? = null) {
            val keep = keepProfile?.let { "library-$connectionId-$it.json" }
            dir.listFiles()?.forEach { f ->
                if (f.name != keep && belongsTo(f.name, connectionId)) f.delete()
            }
        }

        fun deleteOrphans(dir: File, connectionIds: Collection<String>) {
            dir.listFiles()?.forEach { f ->
                val name = f.name
                val isSnapshot = name.startsWith("library-") && (name.endsWith(".json") || name.endsWith(".json.tmp"))
                if (isSnapshot && connectionIds.none { belongsTo(name, it) }) f.delete()
            }
        }
    }
}
