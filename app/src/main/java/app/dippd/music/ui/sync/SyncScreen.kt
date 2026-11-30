package app.dippd.music.ui.sync

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.sync.SyncService
import app.dippd.music.sync.SyncStatus
import app.dippd.music.ui.common.appContainer
import app.dippd.rockbox.sdk.ui.BackButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(onBack: () -> Unit) {
    val container = appContainer()
    val status by container.sync.status.collectAsStateWithLifecycle()
    val version by container.plugins.version.collectAsStateWithLifecycle()
    val offline by container.isOffline.collectAsStateWithLifecycle()
    val tasks = remember(version) { container.sync.tasks() }
    val rules by container.db.keepRules().all().collectAsStateWithLifecycle(emptyList())

    Scaffold(topBar = { TopAppBar(title = { Text("Sync") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "These also sync on their own every few hours.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
            Button(onClick = { container.sync.runAll() }, enabled = !offline, modifier = Modifier.padding(horizontal = 16.dp)) {
                Icon(Icons.Default.Sync, null)
                Text("Sync all", Modifier.padding(start = 8.dp))
            }
            SyncRow(
                title = "Keep downloaded",
                summary = if (rules.isEmpty()) "Nothing kept yet" else "${rules.size} kept",
                icon = { Icon(Icons.Default.OfflinePin, null) },
                status = status[SyncService.KEEP],
                enabled = !offline && rules.isNotEmpty(),
                onSync = { container.sync.runKeepRules() },
            )
            SyncRow(
                title = "Song details",
                summary = "Names and covers for downloads, history and playlists",
                icon = { Icon(Icons.Default.Refresh, null) },
                status = status[SyncService.DETAILS],
                enabled = !offline,
                onSync = { container.sync.runSongDetails() },
            )
            tasks.forEach { t ->
                SyncRow(
                    title = t.value.label,
                    summary = listOfNotNull(container.plugins.pluginName(t.pluginId), t.value.summary.ifBlank { null }).joinToString(" · "),
                    icon = { Icon(Icons.Default.Sync, null) },
                    status = status[container.sync.key(t.pluginId, t.value.id)],
                    enabled = !offline,
                    onSync = { container.sync.runTask(t.pluginId, t.value.id) },
                )
            }
        }
    }
}

@Composable
private fun SyncRow(title: String, summary: String, icon: @Composable () -> Unit, status: SyncStatus?, enabled: Boolean, onSync: () -> Unit) {
    val last = status?.lastRun?.let { "Last synced ${syncedAgo(it)}" } ?: "Not synced yet"
    val result = when {
        status == null -> null
        status.running -> status.message ?: "Syncing…"
        !status.ok -> status.message?.takeIf { it.isNotBlank() && it != "Didn't finish" }?.let { "Failed: $it" } ?: "Didn't finish"
        else -> status.message
    }
    ListItem(
        leadingContent = icon,
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(listOfNotNull(summary.ifBlank { null }, last, result).joinToString("\n"), maxLines = 4, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            if (status?.running == true) CircularProgressIndicator(Modifier.padding(8.dp)) else TextButton(onClick = onSync, enabled = enabled) { Text("Sync now") }
        },
    )
}

fun syncedAgo(at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at < DateUtils.MINUTE_IN_MILLIS) "just now"
    else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}
