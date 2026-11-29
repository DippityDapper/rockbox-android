package app.dippd.music.player

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.util.Log
import app.dippd.music.data.prefs.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EqualizerInfo(
    val available: Boolean = false,

    val bandHz: List<Int> = emptyList(),

    val minLevel: Int = -1500,
    val maxLevel: Int = 1500,
    val presets: List<String> = emptyList(),
    val bassBoostSupported: Boolean = false,
)

class EqualizerController(private val context: Context) {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var sessionId = 0

    private val _info = MutableStateFlow(EqualizerInfo())
    val info: StateFlow<EqualizerInfo> = _info.asStateFlow()

    fun attach(audioSessionId: Int, prefs: Prefs) {
        if (audioSessionId == sessionId && equalizer != null) {
            apply(prefs)
            return
        }
        release()
        sessionId = audioSessionId
        try {
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq
            val range = eq.bandLevelRange
            _info.value = EqualizerInfo(
                available = true,
                bandHz = (0 until eq.numberOfBands).map { eq.getCenterFreq(it.toShort()) / 1000 },
                minLevel = range[0].toInt(),
                maxLevel = range[1].toInt(),
                presets = (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) },
                bassBoostSupported = runCatching { BassBoost(0, audioSessionId).also { bassBoost = it }.strengthSupported }.getOrDefault(false),
            )
        } catch (e: Exception) {
            Log.w("Equalizer", "not available: ${e.message}")
            _info.value = EqualizerInfo(available = false)
        }
        context.sendBroadcast(
            Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC),
        )
        apply(prefs)
    }

    fun apply(prefs: Prefs) {
        val eq = equalizer ?: return
        runCatching {
            eq.enabled = prefs.equalizerEnabled
            if (prefs.equalizerEnabled) {
                if (prefs.equalizerPreset >= 0 && prefs.equalizerPreset < eq.numberOfPresets) {
                    eq.usePreset(prefs.equalizerPreset.toShort())
                } else {
                    prefs.equalizerBands.forEachIndexed { band, level ->
                        if (band < eq.numberOfBands) eq.setBandLevel(band.toShort(), level.toShort())
                    }
                }
            }
            bassBoost?.let { bb ->
                bb.enabled = prefs.equalizerEnabled && prefs.bassBoost > 0
                if (bb.strengthSupported) bb.setStrength(prefs.bassBoost.coerceIn(0, 1000).toShort())
            }
        }.onFailure { Log.w("Equalizer", "couldn't apply: ${it.message}") }
    }

    fun presetLevels(preset: Int): List<Int> {
        val eq = equalizer ?: return emptyList()
        return runCatching {
            eq.usePreset(preset.toShort())
            (0 until eq.numberOfBands).map { eq.getBandLevel(it.toShort()).toInt() }
        }.getOrDefault(emptyList())
    }

    fun release() {
        if (sessionId != 0) {
            context.sendBroadcast(
                Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
                    .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                    .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName),
            )
        }
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
        sessionId = 0
    }
}
