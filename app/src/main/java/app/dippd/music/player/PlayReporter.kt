package app.dippd.music.player

import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.dippd.music.data.db.PlayDao
import app.dippd.music.data.db.PlayDeliveryDao
import app.dippd.music.data.db.PlayDeliveryEntity
import app.dippd.music.data.db.PlayEventEntity
import app.dippd.music.data.db.toJson
import app.dippd.rockbox.sdk.PlayInfo
import app.dippd.rockbox.sdk.PlayListener
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min

class PlayReporter(
    private val player: Player,
    private val plays: PlayDao,
    private val deliveries: PlayDeliveryDao,
    private val listeners: () -> List<PlayListener>,
    private val enabled: () -> Boolean,
    private val io: CoroutineScope,
    private val normalize: (Track) -> Track = { it },
) {
    private val handler = Handler(Looper.getMainLooper())
    private val lock = Mutex()
    private var current: Current? = null

    private class Current(val track: Track) {
        var startedAt: Long = 0
        var recorded = false
        var rowId: Long = 0
        var listenedMs = 0L
        var playingSince: Long? = null
        var counted = false
        val thresholdMs: Long get() = min((track.durationMs ?: 0) / 2, 240_000L).coerceAtLeast(30_000L)
    }

    private val tick = object : Runnable {
        override fun run() {
            checkpoint()
            handler.postDelayed(this, 5_000)
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = begin(mediaItem)

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val c = current ?: return
            val now = System.currentTimeMillis()
            if (isPlaying) {
                if (!c.recorded) record(c, now)
                c.playingSince = now
            } else {
                c.playingSince?.let { c.listenedMs += now - it }
                c.playingSince = null
                checkpoint()
            }
        }
    }

    fun start() {
        player.addListener(listener)
        handler.postDelayed(tick, 5_000)
    }

    fun stop() {
        checkpoint()
        player.removeListener(listener)
        handler.removeCallbacks(tick)
    }

    private fun begin(item: MediaItem?) {
        checkpoint()
        val track = MediaItems.trackOf(item)?.let { normalize(it) }
        if (track == null) {
            current = null
            return
        }
        val c = Current(track)
        current = c
        if (player.isPlaying) {
            val now = System.currentTimeMillis()
            record(c, now)
            c.playingSince = now
        }
    }

    private fun record(c: Current, at: Long) {
        c.recorded = true
        c.startedAt = at
        val track = c.track
        io.launch {
            lock.withLock {
                c.rowId = plays.insert(
                    PlayEventEntity(
                        connectionId = track.id.connection,
                        trackId = track.id.toString(),
                        title = track.title,
                        artist = track.artistLine.ifBlank { null },
                        artistId = track.artists.firstOrNull()?.id?.toString(),
                        album = track.album?.name,
                        albumId = track.album?.id?.toString(),
                        artwork = track.artwork?.toString(),
                        genre = track.genres.firstOrNull(),
                        durationSec = track.durationMs?.let { (it / 1000).toInt() },
                        playedAt = c.startedAt,
                        trackJson = track.toJson(),
                    ),
                )
            }
            if (enabled()) {
                val info = PlayInfo(track, c.startedAt, 0)
                var anyOk = false
                for (l in listeners()) {
                    if (runCatching { withTimeoutOrNull(15_000) { l.onStarted(info) } }.isSuccess) anyOk = true
                }
                if (anyOk) flushPending()
            }
        }
    }

    private fun checkpoint() {
        val c = current?.takeIf { it.recorded } ?: return
        val now = System.currentTimeMillis()
        val listened = c.listenedMs + (c.playingSince?.let { now - it } ?: 0)
        val justCounted = !c.counted && listened >= c.thresholdMs
        if (justCounted) c.counted = true
        val counted = c.counted
        io.launch {
            lock.withLock {
                if (c.rowId == 0L) return@withLock
                plays.updateProgress(c.rowId, listened, counted)
            }
            if (justCounted && enabled()) {
                val info = PlayInfo(c.track, c.startedAt, listened)
                for (l in listeners()) {
                    val ok = runCatching { withTimeoutOrNull(15_000) { l.onCounted(info) } == true }.getOrDefault(false)
                    if (!ok) deliveries.upsert(PlayDeliveryEntity(c.rowId, l.id))
                }
            }
        }
    }

    suspend fun flushPending() {
        val byId = listeners().associateBy { it.id }
        if (byId.isEmpty()) return
        val failures = mutableMapOf<String, Int>()
        for (d in deliveries.pendingFor(byId.keys.toList())) {
            if ((failures[d.listenerId] ?: 0) >= MAX_FAILURES_PER_FLUSH) continue
            val listener = byId[d.listenerId] ?: continue
            val play = plays.get(d.playId)
            val track = play?.track()
            if (play == null || track == null) {
                deliveries.delete(d.playId, d.listenerId)
                continue
            }
            val ok = runCatching { withTimeoutOrNull(15_000) { listener.onCounted(PlayInfo(track, play.playedAt, play.listenedMs)) } == true }.getOrDefault(false)
            if (ok) {
                deliveries.delete(d.playId, d.listenerId)
                failures[d.listenerId] = 0
                continue
            }
            if (d.attempts + 1 >= MAX_ATTEMPTS) deliveries.delete(d.playId, d.listenerId) else deliveries.upsert(d.copy(attempts = d.attempts + 1))
            failures[d.listenerId] = (failures[d.listenerId] ?: 0) + 1
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 10
        const val MAX_FAILURES_PER_FLUSH = 3
    }
}
