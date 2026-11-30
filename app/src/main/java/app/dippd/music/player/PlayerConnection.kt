package app.dippd.music.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class NowPlaying(
    val hasMedia: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val artworkUri: Uri? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val previewToken: String? = null,
    val error: String? = null,

    val track: Track? = null,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val index: Int = 0,
) {
    val isPreview: Boolean get() = previewToken != null
}

class QueueEntry(
    val index: Int,
    val mediaId: String,
    val title: String,
    val artist: String?,
    val artworkUri: Uri?,
    private val trackJson: String?,
) {
    val track: Track? by lazy(LazyThreadSafetyMode.PUBLICATION) { trackJson?.let { MediaItems.decodeTrack(it) } }
}

class PlayerConnection(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(NowPlaying())
    val state: StateFlow<NowPlaying> = _state.asStateFlow()

    private val _queue = MutableStateFlow<List<QueueEntry>>(emptyList())
    val queue: StateFlow<List<QueueEntry>> = _queue.asStateFlow()

    private var controller: MediaController? = null
    private val connectLock = Mutex()
    private var errorWatcher: Job? = null
    private val pendingTracks = LinkedHashMap<String, Track>()
    private var trackFlush: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publish(player)
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED)) publishQueue(player)
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.value = _state.value.copy(error = PlaybackErrors.message.value ?: PlaybackErrors.FALLBACK)
        }
    }

    private suspend fun controller(): MediaController = connectLock.withLock {
        controller?.let { existing ->
            if (existing.isConnected) return existing
            existing.removeListener(listener)
            existing.release()
            controller = null
        }
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        MediaController.Builder(context, token).buildAsync().await().also {
            it.addListener(listener)
            controller = it
            publish(it)
            publishQueue(it)
        }
    }

    fun connect() {
        scope.launch { controller() }
        if (errorWatcher?.isActive == true) return
        errorWatcher = scope.launch {
            PlaybackErrors.message.collect { msg -> if (msg != null && _state.value.error != null) _state.value = _state.value.copy(error = msg) }
        }
    }

    fun play(items: List<MediaItem>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (items.isEmpty()) return
        scope.launch {
            val c = controller()
            if (!shuffle) c.shuffleModeEnabled = false
            c.setMediaItems(items, if (shuffle) items.indices.random() else startIndex, 0L)
            if (shuffle) c.shuffleModeEnabled = true
            c.prepare()
            c.play()
        }
    }

    fun playFromSearch(query: String) = withController { c ->
        val item = MediaItem.Builder()
            .setMediaId("search")
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(query).build())
            .build()
        c.setMediaItems(listOf(item))
        c.prepare()
        c.play()
    }

    fun playNext(items: List<MediaItem>) = withController { c ->
        if (c.mediaItemCount == 0) {
            c.setMediaItems(items)
            c.prepare()
            c.play()
        } else {
            c.addMediaItems(c.currentMediaItemIndex + 1, items)
        }
    }

    fun addToQueue(items: List<MediaItem>) = withController { c ->
        if (c.mediaItemCount == 0) {
            c.setMediaItems(items)
            c.prepare()
        } else {
            c.addMediaItems(items)
        }
    }

    fun pause() = withController { it.pause() }

    fun resume() = withController {
        if (it.playbackState == androidx.media3.common.Player.STATE_IDLE) it.prepare()
        it.play()
    }

    fun togglePlayPause() = withController {
        if (it.playbackState == Player.STATE_IDLE) it.prepare()
        if (it.isPlaying) it.pause() else it.play()
    }
    fun next() = withController { it.seekToNextMediaItem() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(positionMs: Long) = withController { it.seekTo(positionMs) }
    fun skipTo(index: Int) = withController {
        it.seekTo(index, 0L)
        it.play()
    }
    fun move(from: Int, to: Int) = withController { if (from != to) it.moveMediaItem(from, to) }
    fun removeAt(index: Int) = withController { it.removeMediaItem(index) }

    fun clearUpcoming() = withController { c ->
        val from = c.currentMediaItemIndex + 1
        if (from < c.mediaItemCount) c.removeMediaItems(from, c.mediaItemCount)
        if (c.currentMediaItemIndex > 0) c.removeMediaItems(0, c.currentMediaItemIndex)
    }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun positionMs(): Long = controller?.currentPosition ?: 0L

    fun stop() = withController {
        it.stop()
        it.clearMediaItems()
    }

    fun updateTrack(track: Track) {
        scope.launch {
            pendingTracks[track.id.toString()] = track
            if (trackFlush?.isActive == true) return@launch
            trackFlush = scope.launch {
                delay(TRACK_BATCH_MS)
                val c = controller()
                val updates = pendingTracks.toMap()
                pendingTracks.clear()
                for (i in 0 until c.mediaItemCount) {
                    val fresh = updates[c.getMediaItemAt(i).mediaId] ?: continue
                    c.replaceMediaItem(i, MediaItems.track(fresh))
                }
            }
        }
    }

    fun replacePreview(tokens: Set<String>, item: MediaItem) = withController { c ->
        for (i in 0 until c.mediaItemCount) {
            val id = c.getMediaItemAt(i).mediaId
            if (!id.startsWith(MediaItems.PREVIEW_PREFIX) || id.removePrefix(MediaItems.PREVIEW_PREFIX) !in tokens) continue
            if (i != c.currentMediaItemIndex) {
                c.replaceMediaItem(i, item)
                continue
            }
            val ended = c.playbackState == Player.STATE_ENDED
            val position = if (ended) 0L else c.currentPosition
            c.replaceMediaItem(i, item)
            c.seekTo(i, position)
            if (ended) c.pause()
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        scope.launch { block(controller()) }
    }

    private fun publish(player: Player) {
        val meta = player.mediaMetadata
        val item = player.currentMediaItem
        _state.value = NowPlaying(
            hasMedia = player.mediaItemCount > 0,
            title = meta.title?.toString(),
            artist = meta.artist?.toString(),
            album = meta.albumTitle?.toString(),
            artworkUri = meta.artworkUri,
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            durationMs = player.duration.takeIf { it > 0 } ?: 0L,
            hasNext = player.hasNextMediaItem(),
            hasPrevious = player.mediaItemCount > 0,
            previewToken = item?.mediaId?.takeIf { it.startsWith(MediaItems.PREVIEW_PREFIX) }?.removePrefix(MediaItems.PREVIEW_PREFIX),
            error = player.playerError?.let { PlaybackErrors.message.value ?: PlaybackErrors.FALLBACK },
            track = MediaItems.trackOf(item),
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
            index = player.currentMediaItemIndex,
        )
    }

    private fun publishQueue(player: Player) {
        _queue.value = (0 until player.mediaItemCount).map { i ->
            val item = player.getMediaItemAt(i)
            QueueEntry(
                index = i,
                mediaId = item.mediaId,
                title = item.mediaMetadata.title?.toString() ?: "",
                artist = item.mediaMetadata.artist?.toString(),
                artworkUri = item.mediaMetadata.artworkUri,
                trackJson = item.mediaMetadata.extras?.getString(MediaItems.EXTRA_TRACK),
            )
        }
    }

    private companion object {
        const val TRACK_BATCH_MS = 500L
    }
}
