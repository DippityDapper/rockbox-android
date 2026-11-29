package app.dippd.music.player

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player
import app.dippd.music.data.prefs.Prefs
import app.dippd.music.data.prefs.ReplayGainMode
import app.dippd.rockbox.sdk.ReplayGain
import kotlin.math.min
import kotlin.math.pow

class VolumeController(private val player: Player, private val prefs: () -> Prefs) {
    private val handler = Handler(Looper.getMainLooper())
    private var rgFactor = 1f

    private val tick = object : Runnable {
        override fun run() {
            apply()
            handler.postDelayed(this, 50)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED)) updateReplayGain()
            apply()
        }
    }

    fun start() {
        player.addListener(listener)
        updateReplayGain()
        handler.post(tick)
    }

    fun stop() {
        player.removeListener(listener)
        handler.removeCallbacks(tick)
    }

    fun refresh() {
        updateReplayGain()
        apply()
    }

    private fun updateReplayGain() {
        val track = MediaItems.trackOf(player.currentMediaItem)
        rgFactor = factorFor(track?.replayGain, prefs().replayGain, prefs().replayGainPreampDb)
    }

    private fun apply() {
        val fadeMs = prefs().crossfadeSeconds * 1000L
        var fade = 1f
        if (fadeMs > 0 && player.isPlaying) {
            val pos = player.currentPosition
            val dur = player.duration
            if (dur != C.TIME_UNSET && dur > fadeMs * 2) {
                val left = dur - pos
                fade = when {
                    pos < fadeMs -> pos.toFloat() / fadeMs
                    left < fadeMs && player.hasNextMediaItem() -> left.toFloat() / fadeMs
                    else -> 1f
                }.coerceIn(0.05f, 1f)
            }
        }
        val target = (rgFactor * fade).coerceIn(0f, 1f)
        if (kotlin.math.abs(player.volume - target) > 0.005f) player.volume = target
    }

    companion object {
        fun factorFor(rg: ReplayGain?, mode: ReplayGainMode, preampDb: Float): Float {
            if (mode == ReplayGainMode.OFF || rg == null) return 1f
            val gain = when (mode) {
                ReplayGainMode.ALBUM -> rg.albumGain ?: rg.trackGain
                else -> rg.trackGain ?: rg.albumGain
            } ?: return 1f
            val peak = when (mode) {
                ReplayGainMode.ALBUM -> rg.albumPeak ?: rg.trackPeak
                else -> rg.trackPeak ?: rg.albumPeak
            }
            var factor = 10f.pow((gain + preampDb) / 20f)
            if (peak != null && peak > 0f) factor = min(factor, 1f / peak)
            return factor.coerceIn(0f, 1f)
        }
    }
}
