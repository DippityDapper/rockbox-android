package app.dippd.music.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.offline.DownloadSummary
import app.dippd.music.offline.KeepRules
import app.dippd.music.player.StreamResolver
import app.dippd.music.ui.common.LocalBrowseNav
import app.dippd.music.ui.common.PlayShuffleButtons
import app.dippd.music.ui.common.TrackItem
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.play
import app.dippd.music.ui.common.plural
import app.dippd.music.ui.sync.syncedAgo
import app.dippd.rockbox.sdk.Capability
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.ui.EmptyBox
import app.dippd.rockbox.sdk.ui.SectionTitle
import app.dippd.rockbox.sdk.ui.formatBytes
import app.dippd.rockbox.sdk.ui.songCount
import kotlinx.coroutines.launch

@Composable
fun DownloadedTab() {
    val container = appContainer()
    val nav = LocalBrowseNav.current
    val summary by container.offline.summary.collectAsStateWithLifecycle(DownloadSummary())
    val working by container.offline.working.collectAsStateWithLifecycle(false)
    val bytes by container.offline.totalBytes.collectAsStateWithLifecycle(0L)
    val rules by container.db.keepRules().all().collectAsStateWithLifecycle(emptyList())
    val offline by container.isOffline.collectAsStateWithLifecycle()
    val active by container.connections.active.collectAsStateWithLifecycle()
    val prefs by container.prefs.prefs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val metered = remember(context) { StreamResolver.meteredCheck(context) }
    var pickRules by remember { mutableStateOf(false) }

    val tracks = summary.tracks
    val pending = summary.pending
    val canKeep = !offline && Capability.DOWNLOAD in container.library.capabilities()

    LazyColumn {
        item {
            Column(Modifier.padding(16.dp)) {
                if (summary.done > 0) Text("${songCount(summary.done)} · ${formatBytes(bytes)} on this phone", style = MaterialTheme.typography.titleMedium)
                if (pending > 0) {
                    when {
                        offline -> Text("$pending waiting for your server", style = MaterialTheme.typography.bodySmall)
                        working -> {
                            Text("Downloading: $pending left", style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                        prefs.downloadOnWifiOnly && metered() -> Text("$pending waiting for Wi-Fi", style = MaterialTheme.typography.bodySmall)
                        else -> Text("$pending waiting to download", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (tracks.isNotEmpty()) PlayShuffleButtons(tracks, Modifier.padding(top = 8.dp))
            }
        }
        if (summary.failed > 0) {
            item {
                val error = summary.firstError
                ListItem(
                    leadingContent = { Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error) },
                    headlineContent = { Text("${plural(summary.failed, "download")} failed") },
                    supportingContent = error?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
                    trailingContent = { TextButton(onClick = { container.appScope.launch { container.offline.retryFailed() } }) { Text("Retry") } },
                )
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Keep downloaded", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (!offline && rules.isNotEmpty()) IconButton(onClick = { container.sync.runKeepRules() }) { Icon(Icons.Default.Sync, "Sync now") }
                if (canKeep) TextButton(onClick = { pickRules = true }) { Text("Choose") }
            }
        }
        if (rules.isEmpty()) {
            item {
                Text(
                    "Keep liked songs and playlists on this phone and up to date.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        rules.forEach { r ->
            item(key = "rule-${r.id}") {
                ListItem(
                    leadingContent = { Icon(Icons.Default.OfflinePin, null) },
                    headlineContent = { Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(if (r.lastSyncAt > 0) "Synced ${syncedAgo(r.lastSyncAt)}" else "Not synced yet") },
                    modifier = Modifier.clickable { ItemId.parse(r.collectionId)?.let { nav.openItem(it, r.name) } },
                )
            }
        }
        item { SectionTitle("Songs") }
        if (tracks.isEmpty()) item { EmptyBox("Nothing downloaded yet. Use the download button on any song, album or playlist.") }
        items(tracks.size, key = { "dl-${tracks[it].id}" }) { i -> TrackItem(tracks[i], onClick = { container.play(tracks, i) }) }
    }

    if (pickRules) {
        val c = active
        val source = container.library.activeSource()?.first
        var choices by remember { mutableStateOf<List<Collection>>(emptyList()) }
        LaunchedEffect(c?.id) {
            if (c != null && source != null) {
                choices = listOf(
                    Collection(ItemId(Kind.FOLDER, source.id, c.id, Folders.LIKED), "Liked songs"),
                    Collection(ItemId(Kind.FOLDER, source.id, c.id, Folders.NEWEST), "Recently added (100 songs)"),
                    Collection(ItemId(Kind.FOLDER, source.id, c.id, Folders.FREQUENT), "Most played (100 songs)"),
                    Collection(ItemId(Kind.FOLDER, source.id, c.id, Folders.RANDOM_SONGS), "Random mix (50 songs)"),
                )
            }
        }
        AlertDialog(
            onDismissRequest = { pickRules = false },
            title = { Text("Keep downloaded") },
            text = {
                Column {
                    choices.forEach { choice ->
                        val on = rules.any { it.collectionId == choice.id.toString() }
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                container.appScope.launch {
                                    val existing = rules.firstOrNull { it.collectionId == choice.id.toString() }
                                    if (existing != null) {
                                        KeepRules.stop(container, existing)
                                    } else {
                                        val limit = when (choice.id.key) {
                                            Folders.LIKED -> 2000
                                            Folders.RANDOM_SONGS -> 50
                                            else -> 100
                                        }
                                        container.db.keepRules().upsert(
                                            app.dippd.music.data.db.KeepRuleEntity(KeepRules.ruleId(choice.id), choice.id.connection, choice.id.toString(), choice.title, limit),
                                        )
                                        KeepRules.runNow(container.app)
                                    }
                                }
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = on, onCheckedChange = null)
                            Text(choice.title, Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text("For albums and playlists, use their download button.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { pickRules = false }) { Text("Done") } },
        )
    }
}
