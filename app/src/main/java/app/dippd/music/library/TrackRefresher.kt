package app.dippd.music.library

import app.dippd.music.data.db.AppDatabase
import app.dippd.music.data.db.toJson
import app.dippd.music.data.db.trackFromJson
import app.dippd.rockbox.sdk.NotFoundException
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger

class TrackRefresher(private val library: LibraryService, private val db: AppDatabase) {
    data class Result(val checked: Int, val updated: Int, val unreachable: Int, val gone: Int)

    suspend fun refresh(onProgress: (String) -> Unit = {}, onUpdated: (Track) -> Unit = {}): Result = withContext(Dispatchers.IO) {
        val stored = LinkedHashMap<String, Track>()
        db.downloads().allNow().forEach { d -> d.track()?.let { stored.putIfAbsent(d.trackId, it) } }
        db.plays().latestPerTrack().forEach { p -> p.track()?.let { stored.putIfAbsent(p.trackId, it) } }
        db.localPlaylists().allTracksNow().forEach { t -> trackFromJson(t.trackJson)?.let { stored.putIfAbsent(t.trackId, it) } }
        db.likes().allNow().forEach { l -> trackFromJson(l.trackJson)?.let { stored.putIfAbsent(l.trackId, it) } }
        val candidates = stored.values.filter { library.sourceFor(it.id.source) != null }
        val checked = AtomicInteger()
        val updated = AtomicInteger()
        val unreachable = AtomicInteger()
        val gone = AtomicInteger()
        val gate = Semaphore(PARALLEL)
        coroutineScope {
            candidates.map { old ->
                async {
                    gate.withPermit {
                        val fresh = try {
                            withTimeout(ITEM_TIMEOUT_MS) { library.item(old.id) } as? Track
                        } catch (e: TimeoutCancellationException) {
                            unreachable.incrementAndGet()
                            null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: NotFoundException) {
                            gone.incrementAndGet()
                            null
                        } catch (e: Exception) {
                            unreachable.incrementAndGet()
                            null
                        }
                        val n = checked.incrementAndGet()
                        if (n % 25 == 0) onProgress("Checked $n of ${candidates.size} songs")
                        if (fresh != null && details(fresh) != details(old)) {
                            save(fresh)
                            updated.incrementAndGet()
                            onUpdated(fresh)
                        }
                    }
                }
            }.awaitAll()
        }
        Result(checked.get(), updated.get(), unreachable.get(), gone.get())
    }

    private suspend fun save(track: Track) {
        val id = track.id.toString()
        val json = track.toJson()
        val artist = track.artistLine.ifBlank { null }
        val artistId = track.artists.firstOrNull()?.id?.toString()
        db.downloads().updateDetails(id, json, track.title, artist, track.album?.name, track.album?.id?.toString(), artistId, track.artwork?.toString())
        db.plays().updateDetails(
            id, json, track.title, artist, artistId, track.album?.name, track.album?.id?.toString(), track.artwork?.toString(),
            track.genres.firstOrNull(), track.durationMs?.let { (it / 1000).toInt() },
        )
        db.localPlaylists().updateTrackJson(id, json)
        db.likes().updateTrackJson(id, json)
    }

    private fun details(t: Track): List<Any?> = listOf(
        t.title, t.artists.map { it.name to it.id }, t.album?.name, t.album?.id, t.albumArtist, t.artwork,
        t.genres, t.durationMs, t.trackNo, t.discNo, t.year,
    )

    companion object {
        private const val PARALLEL = 4
        private const val ITEM_TIMEOUT_MS = 30_000L
    }
}
