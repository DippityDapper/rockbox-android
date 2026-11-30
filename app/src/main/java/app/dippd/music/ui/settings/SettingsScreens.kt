package app.dippd.music.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.BuildConfig
import app.dippd.music.data.Notifications
import app.dippd.music.data.prefs.Prefs
import app.dippd.music.data.prefs.ReplayGainMode
import app.dippd.music.data.prefs.ThemeMode
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.plural
import app.dippd.music.ui.plugins.rememberContributions
import app.dippd.music.ui.plugins.slots
import app.dippd.music.ui.theme.Motion
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.ui.BITRATES
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.ChoiceRow
import app.dippd.rockbox.sdk.ui.LinkRow
import app.dippd.rockbox.sdk.ui.SettingsHeader
import app.dippd.rockbox.sdk.ui.SliderRow
import app.dippd.rockbox.sdk.ui.SwitchRow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onConnections: () -> Unit,
    onPlugins: () -> Unit,
    onSync: () -> Unit,
    onListening: () -> Unit,
    onEqualizer: () -> Unit,
    onAbout: () -> Unit,
    onUpdates: () -> Unit,
    onPluginSettings: (String, String) -> Unit,
) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val prefs by container.prefs.prefs.collectAsStateWithLifecycle()
    val active by container.connections.active.collectAsStateWithLifecycle()
    val connections by container.connections.all.collectAsStateWithLifecycle()
    val pages = rememberContributions().slots<Slot.SettingsPage>()
    val updates by container.updates.state.collectAsStateWithLifecycle()
    fun set(transform: Prefs.() -> Prefs) = scope.launch { container.prefs.update { it.transform() } }

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingsHeader("Your music")
            LinkRow(
                title = "Servers",
                summary = active?.let { it.summary.ifBlank { it.name } } ?: if (connections.isEmpty()) "Not connected" else "None active",
                icon = Icons.Default.Dns,
                onClick = onConnections,
            )
            LinkRow("Plugins", "Turn features on or off", Icons.Default.Extension, onPlugins)
            LinkRow("Sync", "Keep things up to date", Icons.Default.Sync, onSync)
            LinkRow("Listening history", "What shapes your recommendations", Icons.Default.History, onListening)
            pages.forEach { (c, page) ->
                LinkRow(page.title, page.summary.ifBlank { c.pluginName }, null) { onPluginSettings(c.pluginId, page.id) }
            }

            SettingsHeader("Appearance")
            ChoiceRow(
                "Theme",
                listOf(ThemeMode.SYSTEM to "Follow the system", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"),
                prefs.theme,
            ) { v -> set { copy(theme = v) } }
            SwitchRow("Colors from your wallpaper", prefs.dynamicColor, { v -> set { copy(dynamicColor = v) } }, "Android 12 and newer")
            SwitchRow("Pure black dark theme", prefs.pureBlack, { v -> set { copy(pureBlack = v) } }, "Saves battery on OLED screens")
            val context = LocalContext.current
            val systemAnimations = remember { Motion.systemAllows(context) }
            SwitchRow(
                "Animations",
                prefs.animations && systemAnimations,
                { v -> set { copy(animations = v) } },
                if (systemAnimations) null else "Off in Android settings",
                enabled = systemAnimations,
            )

            SettingsHeader("Playback")
            LinkRow("Equalizer", if (prefs.equalizerEnabled) "On" else "Off", Icons.Default.GraphicEq, onEqualizer)
            SliderRow("Fade between songs", prefs.crossfadeSeconds, 0..12, { if (it == 0) "Off" else plural(it, "second") }) { v -> set { copy(crossfadeSeconds = v) } }
            ChoiceRow(
                "Even out volume",
                listOf(ReplayGainMode.OFF to "Off", ReplayGainMode.TRACK to "Per song", ReplayGainMode.ALBUM to "Per album"),
                prefs.replayGain,
            ) { v -> set { copy(replayGain = v) } }
            SwitchRow("Skip silence", prefs.skipSilence, { v -> set { copy(skipSilence = v) } }, "Cut quiet gaps inside songs")
            ChoiceRow("Streaming quality on Wi-Fi", BITRATES, prefs.wifiBitrate) { v -> set { copy(wifiBitrate = v) } }
            ChoiceRow("Streaming quality on mobile data", BITRATES, prefs.mobileBitrate) { v -> set { copy(mobileBitrate = v) } }
            ChoiceRow(
                "Streaming format",
                listOf("opus" to "Opus (smallest)", "mp3" to "MP3 (works everywhere)", "aac" to "AAC"),
                prefs.transcodeFormat,
            ) { v -> set { copy(transcodeFormat = v) } }
            ChoiceRow(
                "Streaming cache",
                listOf(0 to "Off", 256 to "256 MB", 512 to "512 MB", 1024 to "1 GB", 2048 to "2 GB", 5120 to "5 GB"),
                prefs.streamCacheMb,
            ) { v -> set { copy(streamCacheMb = v) } }
            SwitchRow("Restore queue on start", prefs.resumeQueue, { v -> set { copy(resumeQueue = v) } })
            SwitchRow("Send plays to your server", prefs.scrobble, { v -> set { copy(scrobble = v) } })

            SettingsHeader("Downloads")
            ChoiceRow("Download quality", BITRATES, prefs.downloadBitrate) { v -> set { copy(downloadBitrate = v) } }
            SwitchRow("Download on Wi-Fi only", prefs.downloadOnWifiOnly, { v -> scope.launch { container.setDownloadOnWifiOnly(v) } })
            SwitchRow("Offline mode", prefs.offlineMode, { v -> set { copy(offlineMode = v) } }, "Only show and play what's on this phone")
            var notify by remember { mutableStateOf(Notifications.canNotify(context)) }
            LifecycleResumeEffect(Unit) {
                notify = Notifications.canNotify(context)
                onPauseOrDispose { }
            }
            if (!notify) {
                LinkRow("Notifications are off", "Turn them on to hear when downloads and updates finish", Icons.Default.NotificationsOff) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }
                }
            }

            SettingsHeader("About")
            LinkRow("Updates", updatesSummary(updates, rememberNow()), Icons.Default.SystemUpdate, onUpdates)
            LinkRow("${BuildConfig.APP_NAME} ${BuildConfig.VERSION_NAME}", "Free and open source (GNU GPL v3)", Icons.Default.Info, onAbout)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text("About") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("${BuildConfig.APP_NAME} ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.headlineSmall)
            Text(
                "A free, open-source music player for this phone and your own servers. No ads, no tracking, no account. Licensed under GNU GPL v3.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            Text("Open-source libraries", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            LIBRARIES.forEach { (name, license) ->
                ListItem(headlineContent = { Text(name) }, supportingContent = { Text(license) }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private val LIBRARIES = listOf(
    "AndroidX (Core, Activity, Lifecycle, Navigation, DataStore, Room, WorkManager)" to "Apache License 2.0",
    "Jetpack Compose and Material 3" to "Apache License 2.0",
    "AndroidX Media3 (ExoPlayer, MediaSession)" to "Apache License 2.0",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache License 2.0",
    "Retrofit, OkHttp" to "Apache License 2.0",
    "Coil" to "Apache License 2.0",
)
