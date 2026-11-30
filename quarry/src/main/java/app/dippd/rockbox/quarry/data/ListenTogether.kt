package app.dippd.rockbox.quarry.data

import app.dippd.rockbox.quarry.QuarryCore
import app.dippd.rockbox.quarry.data.ServerEvent
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.RoomOut
import app.dippd.rockbox.quarry.api.RoomStateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

class ListenTogether(private val container: QuarryCore, private val scope: CoroutineScope) {
    private val _room = MutableStateFlow<RoomOut?>(null)
    val room: StateFlow<RoomOut?> = _room.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val isHost: Boolean get() = _room.value?.host?.id == container.tokens()?.user?.id
    private var hostJob: Job? = null
    private var memberJob: Job? = null

    suspend fun create(): Result<RoomOut> = apiCall { container.musicApi.createRoom() }.onSuccess {
        _room.value = it
        startHosting()
        listen()
    }

    suspend fun join(code: String): Result<RoomOut> = apiCall { container.musicApi.joinRoom(code.trim().uppercase()) }.onSuccess {
        _room.value = it
        listen()
        follow(it)
    }

    suspend fun leave() {
        val code = _room.value?.code ?: return
        apiCall { container.musicApi.leaveRoom(code) }
        stop("You left the room")
    }

    fun abandon() {
        val code = _room.value?.code
        stop(null)
        if (code == null) return
        val api = runCatching { container.musicApi }.getOrNull() ?: return
        CoroutineScope(Dispatchers.IO).launch { withTimeoutOrNull(10_000) { apiCall { api.leaveRoom(code) } } }
    }

    private fun stop(reason: String?) {
        hostJob?.cancel()
        memberJob?.cancel()
        _room.value = null
        _message.value = reason
    }

    private fun startHosting() {
        hostJob?.cancel()
        hostJob = scope.launch {
            launch {
                kotlinx.coroutines.flow.combine(container.ctx.player.nowPlaying, container.ctx.player.isPlaying) { t, p -> t?.id to p }
                    .distinctUntilChanged()
                    .collect { publish() }
            }
            launch {
                while (true) {
                    delay(15_000)
                    publish()
                }
            }
        }
    }

    private suspend fun publish() {
        val code = _room.value?.code ?: return
        if (!isHost) return
        val player = container.ctx.player
        val song = player.nowPlaying.value
        val state = RoomStateIn(song?.id?.takeIf { it.source == "navidrome" }?.key, song?.title, song?.artistLine, song?.artwork?.key,
            player.positionMs(), player.isPlaying.value)
        apiCall { container.musicApi.roomState(code, state) }.onSuccess { _room.value = it }
    }

    private fun listen() {
        memberJob?.cancel()
        memberJob = scope.launch {
            container.events.events.collect { event ->
                when (event) {
                    is ServerEvent.Room -> if (event.room.code == _room.value?.code) {
                        _room.value = event.room
                        if (!isHost) follow(event.room)
                    }
                    is ServerEvent.RoomClosed -> if (event.room.code == _room.value?.code) stop("The host ended the room")
                    else -> {}
                }
            }
        }
    }

    private suspend fun follow(room: RoomOut) {
        val state = room.state
        val songId = state.songId ?: return
        val elapsed = if (state.playing) (System.currentTimeMillis() - (state.updatedAt * 1000).toLong()).coerceIn(0, 60_000) else 0
        val target = state.positionMs + elapsed
        val player = container.ctx.player
        val now = player.nowPlaying.value
        if (now?.id?.key != songId) {
            val id = container.trackId(songId) ?: return
            val track = runCatching { container.ctx.library.item(id) as? app.dippd.rockbox.sdk.Track }.getOrNull() ?: run {
                _message.value = "Can't play “${state.title}”. It's not in a library you can use."
                return
            }
            player.play(listOf(track))
            delay(800)
            player.seekTo(target)
        } else if (abs(player.positionMs() - target) > 3_000) {
            player.seekTo(target)
        }
        if (state.playing != player.isPlaying.value) { if (state.playing) player.resume() else player.pause() }
    }
}
