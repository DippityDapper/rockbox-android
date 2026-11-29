package app.dippd.music.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.data.prefs.Prefs
import app.dippd.music.ui.common.appContainer
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.SettingsHeader
import app.dippd.rockbox.sdk.ui.SwitchRow
import kotlinx.coroutines.launch

@Composable
fun EqualizerScreen(onBack: () -> Unit) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val prefs by container.prefs.prefs.collectAsStateWithLifecycle()
    val info by container.equalizer.info.collectAsStateWithLifecycle()
    fun set(transform: Prefs.() -> Prefs) = scope.launch { container.prefs.update { it.transform() } }

    Scaffold(topBar = { TopAppBar(title = { Text("Equalizer") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            if (!info.available) {
                Text(
                    "This phone has no equalizer for apps, or nothing has played yet. Start a song and come back.",
                    Modifier.padding(16.dp),
                )
                return@Column
            }
            SwitchRow("Equalizer", prefs.equalizerEnabled, { v -> set { copy(equalizerEnabled = v) } })

            if (info.presets.isNotEmpty()) {
                SettingsHeader("Presets")
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = prefs.equalizerPreset < 0, onClick = { set { copy(equalizerPreset = -1) } }, label = { Text("Custom") }, enabled = prefs.equalizerEnabled)
                    info.presets.forEachIndexed { i, name ->
                        FilterChip(
                            selected = prefs.equalizerPreset == i,
                            onClick = {
                                val levels = container.equalizer.presetLevels(i)
                                set { copy(equalizerPreset = i, equalizerBands = levels.ifEmpty { equalizerBands }) }
                            },
                            label = { Text(name) },
                            enabled = prefs.equalizerEnabled,
                        )
                    }
                }
            }

            SettingsHeader("Bands")
            info.bandHz.forEachIndexed { band, hz ->
                val level = prefs.equalizerBands.getOrNull(band) ?: 0
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz", Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = level.toFloat(),
                        onValueChange = { v ->
                            val bands = List(info.bandHz.size) { prefs.equalizerBands.getOrNull(it) ?: 0 }.toMutableList()
                            bands[band] = v.toInt()
                            set { copy(equalizerBands = bands, equalizerPreset = -1) }
                        },
                        valueRange = info.minLevel.toFloat()..info.maxLevel.toFloat(),
                        enabled = prefs.equalizerEnabled,
                        modifier = Modifier.weight(1f),
                    )
                    Text("%+.1f dB".format(level / 100f), Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            TextButton(
                onClick = { set { copy(equalizerBands = List(info.bandHz.size) { 0 }, equalizerPreset = -1) } },
                enabled = prefs.equalizerEnabled,
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text("Reset to flat") }

            if (info.bassBoostSupported) {
                SettingsHeader("Bass boost")
                Slider(
                    value = prefs.bassBoost.toFloat(),
                    onValueChange = { v -> set { copy(bassBoost = v.toInt()) } },
                    valueRange = 0f..1000f,
                    enabled = prefs.equalizerEnabled,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }
}
