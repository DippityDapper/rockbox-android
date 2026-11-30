package app.dippd.music.library

import android.util.Log
import androidx.room.withTransaction
import app.dippd.music.data.AppJson
import app.dippd.music.data.db.AppDatabase
import app.dippd.music.data.db.DownloadEntity
import app.dippd.music.data.db.PlayEventEntity
import app.dippd.music.data.db.toJson
import app.dippd.music.data.db.trackFromJson
import app.dippd.music.data.prefs.UserPrefs
import app.dippd.music.player.SavedQueue
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class Rekey(private val connection: String, private val key: (Kind?, String) -> String) {
    fun id(id: ItemId): ItemId {
        if (id.connection != connection) return id
        val k = key(id.kind, id.key)
        return if (k == id.key) id else id.copy(key = k)
    }

    fun id(text: String): String {
        val parsed = ItemId.parse(text) ?: return text
        val next = id(parsed)
        return if (next == parsed) text else next.toString()
    }

    fun optionalId(text: String?): String? = text?.let { id(it) }

    fun art(art: Artwork): Artwork {
        if (art.connection != connection) return art
        val k = key(null, art.key)
        return if (k == art.key) art else art.copy(key = k)
    }

    fun art(text: String?): String? {
        val parsed = text?.let { Artwork.parse(it) } ?: return text
        val next = art(parsed)
        return if (next == parsed) text else next.toString()
    }

    fun track(t: Track): Track = t.copy(
        id = id(t.id),
        artists = t.artists.map { r -> r.copy(id = r.id?.let { id(it) }) },
        album = t.album?.let { a -> a.copy(id = a.id?.let { id(it) }) },
        artwork = t.artwork?.let { art(it) },
    )

    fun json(text: String): String {
        val t = trackFromJson(text) ?: return text
        val next = track(t)
        return if (next == t) text else next.toJson()
    }

    fun play(p: PlayEventEntity): PlayEventEntity = p.copy(
        trackId = id(p.trackId),
        artistId = optionalId(p.artistId),
        albumId = optionalId(p.albumId),
        artwork = art(p.artwork),
        trackJson = json(p.trackJson),
    )

    fun download(d: DownloadEntity): DownloadEntity = d.copy(
        trackId = id(d.trackId),
        artistId = optionalId(d.artistId),
        albumId = optionalId(d.albumId),
        artwork = art(d.artwork),
        trackJson = json(d.trackJson),
    )

    fun queue(q: SavedQueue): SavedQueue = q.copy(tracks = q.tracks.map { track(it) })

    fun <V> views(map: Map<String, V>): Map<String, V> = map.mapKeys { (k, _) -> id(k) }
}

class IdMigration(
    private val db: AppDatabase,
    private val prefs: UserPrefs,
    private val filesDir: File,
    private val offlineFolder: (String) -> File,
) {
    suspend fun run(connection: String, key: (Kind?, String) -> String): Int = withContext(Dispatchers.IO) {
        val r = Rekey(connection, key)
        var changed = 0
        db.withTransaction {
            val plays = db.plays().forConnection(connection).mapNotNull { p -> r.play(p).takeIf { it != p } }
            if (plays.isNotEmpty()) db.plays().updateAll(plays)
            changed += plays.size
            for (d in db.downloads().forConnection(connection)) {
                val next = r.download(d)
                if (next == d) continue
                if (next.trackId != d.trackId) {
                    db.downloads().delete(listOf(d.trackId))
                    if (db.downloads().get(next.trackId) != null) {
                        changed++
                        continue
                    }
                }
                db.downloads().upsert(next)
                changed++
            }
            for (rule in db.keepRules().everything()) {
                if (rule.connectionId != connection) continue
                val next = rule.copy(collectionId = r.id(rule.collectionId))
                if (next != rule) {
                    db.keepRules().upsert(next)
                    changed++
                }
            }
            val tracks = db.localPlaylists().allTracksNow().mapNotNull { t -> t.copy(trackId = r.id(t.trackId), trackJson = r.json(t.trackJson)).takeIf { it != t } }
            if (tracks.isNotEmpty()) db.localPlaylists().updateTracks(tracks)
            changed += tracks.size
            for (like in db.likes().allNow()) {
                val next = like.copy(trackId = r.id(like.trackId), trackJson = r.json(like.trackJson))
                if (next == like) continue
                if (next.trackId != like.trackId) db.likes().delete(like.trackId)
                db.likes().upsert(next)
                changed++
            }
        }
        prefs.update { p ->
            val views = r.views(p.playlistViews)
            if (views == p.playlistViews) p else p.copy(playlistViews = views)
        }
        rewriteQueue(r)
        renameLyrics(connection, r)
        val swept = sweep(connection)
        Log.i(TAG, "Moved $changed saved items to new ids for $connection, removed $swept leftover files")
        changed
    }

    private suspend fun sweep(connection: String): Int {
        val rows = db.downloads().allNow()
        val audio = rows.mapNotNull { it.path?.let { p -> File(p).absolutePath } }.toSet()
        val covers = rows.mapNotNull { it.coverPath?.let { p -> File(p).absolutePath } }.toSet()
        val cutoff = System.currentTimeMillis() - SWEEP_GRACE_MS
        val dir = offlineFolder(connection)
        fun leftover(f: File, keep: Set<String>) = f.isFile && !f.name.endsWith(".part") && f.lastModified() < cutoff && f.absolutePath !in keep
        var removed = 0
        dir.listFiles()?.filter { leftover(it, audio) }?.forEach { if (it.delete()) removed++ }
        File(dir, "covers").listFiles()?.filter { leftover(it, covers) }?.forEach { if (it.delete()) removed++ }
        return removed
    }

    private fun rewriteQueue(r: Rekey) {
        val file = File(filesDir, "queue.json")
        if (!file.exists()) return
        try {
            val queue = AppJson.decodeFromString(SavedQueue.serializer(), file.readText())
            val next = r.queue(queue)
            if (next == queue) return
            val tmp = File(file.path + ".tmp")
            tmp.writeText(AppJson.encodeToString(SavedQueue.serializer(), next))
            if (!tmp.renameTo(file)) tmp.delete()
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't update the saved queue", e)
        }
    }

    private fun renameLyrics(connection: String, r: Rekey) {
        val dir = File(offlineFolder(connection), "lyrics")
        dir.listFiles()?.forEach { f ->
            val key = f.name.removeSuffix(".json")
            val next = r.id(ItemId(Kind.TRACK, "", connection, key)).key
            if (next != key) {
                val target = File(dir, "$next.json")
                if (!target.exists()) f.renameTo(target) else f.delete()
            }
        }
    }

    companion object {
        private const val TAG = "IdMigration"
        private const val SWEEP_GRACE_MS = 10 * 60_000L
    }
}
