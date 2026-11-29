package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.NavJson as AppJson
import app.dippd.rockbox.navidrome.api.Song
import app.dippd.rockbox.navidrome.api.SubsonicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

class LibrarySnapshot(
    private val dir: java.io.File,
    private val subsonic: SubsonicRepository,
    private val connectionId: String,
) {
    private fun profileId(): String = connectionId

    @Serializable
    data class Data(val profileId: String, val takenAt: Long, val songs: List<Song>)

    private val lock = Mutex()
    private var cached: Data? = null

    private fun file(profileId: String) = File(dir, "library-$profileId.json")

    suspend fun get(force: Boolean = false, maxAgeMs: Long = 6 * 3600_000L): Data? = lock.withLock {
        val pid = profileId()
        val now = System.currentTimeMillis()
        cached?.takeIf { it.profileId == pid && !force && now - it.takenAt < maxAgeMs }?.let { return it }
        val onDisk = if (cached?.profileId == pid) cached else withContext(Dispatchers.IO) { load(pid) }
        if (!force && onDisk != null && now - onDisk.takenAt < maxAgeMs) {
            cached = onDisk
            return onDisk
        }
        val fresh = runCatching { fetchAll() }.getOrNull()
        val result = if (fresh != null) Data(pid, now, fresh).also { d -> withContext(Dispatchers.IO) { save(d) } } else onDisk
        cached = result
        result
    }

    private suspend fun fetchAll(): List<Song> {
        val out = mutableListOf<Song>()
        while (out.size < MAX_SONGS) {
            val page = subsonic.search("", songCount = PAGE, songOffset = out.size, artistCount = 0, albumCount = 0).song
            out += page
            if (page.size < PAGE) break
        }
        return out.distinctBy { it.id }
    }

    private fun load(pid: String): Data? = runCatching {
        val f = file(pid)
        if (f.exists()) AppJson.decodeFromString(Data.serializer(), f.readText()) else null
    }.getOrNull()

    private fun save(d: Data) {
        runCatching {
            val tmp = File(dir, "library-${d.profileId}.json.tmp")
            tmp.writeText(AppJson.encodeToString(Data.serializer(), d))
            tmp.renameTo(file(d.profileId))
        }
    }

    private companion object {
        const val PAGE = 500
        const val MAX_SONGS = 30_000
    }
}
