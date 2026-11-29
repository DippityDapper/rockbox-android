package app.dippd.music.player

import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SleepTimer(private val engine: StateFlow<ExoPlayer?>, private val scope: CoroutineScope) {
    data class State(val endsAtMs: Long? = null, val endOfSong: Boolean = false) {
        val active: Boolean get() = endsAtMs != null || endOfSong
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    fun startMinutes(minutes: Int) {
        cancel()
        val endsAt = System.currentTimeMillis() + minutes * 60_000L
        _state.value = State(endsAtMs = endsAt)
        job = scope.launch {
            delay(endsAt - System.currentTimeMillis())
            engine.value?.pause()
            _state.value = State()
        }
    }

    fun endOfSong() {
        cancel()
        val player = engine.value ?: return
        player.pauseAtEndOfMediaItems = true
        _state.value = State(endOfSong = true)
        job = scope.launch {
            while (isActive && engine.value?.playWhenReady == true) delay(500)
            engine.value?.pauseAtEndOfMediaItems = false
            _state.value = State()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        engine.value?.pauseAtEndOfMediaItems = false
        _state.value = State()
    }
}
