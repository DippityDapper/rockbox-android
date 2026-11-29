package app.dippd.music.ui.plugins

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.plugins.PluginEntry
import app.dippd.music.plugins.PluginStatus
import app.dippd.music.ui.common.appContainer
import app.dippd.rockbox.sdk.RockboxSdk
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.SectionTitle

val PluginEntry.routeId: String get() = key + "|" + pluginId.orEmpty()

val PluginEntry.statusText: String?
    get() = when (status) {
        PluginStatus.ON -> null
        PluginStatus.OFF -> "Off"
        PluginStatus.UNTRUSTED -> "Not trusted yet"
        PluginStatus.NEEDS_UPDATE -> "Can't load"
        PluginStatus.CRASHED -> "Turned off after crashing"
        PluginStatus.FAILED -> "Problem"
        PluginStatus.SAFE_MODE -> "Off in safe mode"
        PluginStatus.MISSING_REQUIREMENT -> "Needs another plugin"
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val host = appContainer().plugins
    val entries by host.entries.collectAsStateWithLifecycle()
    val safeMode by host.safeMode.collectAsStateWithLifecycle()
    val updates by appContainer().updates.state.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text("Plugins") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (safeMode) {
                item {
                    Card(
                        Modifier.fillMaxWidth().padding(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Safe mode", style = MaterialTheme.typography.titleMedium)
                            Text("Plugins from other apps are off. Built-in plugins still work.")
                            TextButton(onClick = { host.setSafeMode(false) }) { Text("Leave safe mode") }
                        }
                    }
                }
            }
            val installed = entries.filter { !it.builtIn }
            val builtIn = entries.filter { it.builtIn }
            item { SectionTitle("Installed") }
            if (installed.isEmpty()) {
                item {
                    Text(
                        "No plugin apps installed. Plugins are separate apps: install one and it shows up here.",
                        Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            items(installed, key = { it.routeId }) { entry ->
                val update = updates.item(entry.packageName)?.latest?.takeIf { updates.item(entry.packageName)?.canUpdate == true }
                PluginRow(entry, update?.let { "Update available: ${it.version}" }) { onOpen(entry.routeId) }
            }
            if (builtIn.isNotEmpty()) {
                item { SectionTitle("Built in") }
                items(builtIn, key = { it.routeId }) { entry -> PluginRow(entry) { onOpen(entry.routeId) } }
            }
            item {
                Column(Modifier.padding(16.dp)) {
                    Text("Plugin SDK ${RockboxSdk.version}", style = MaterialTheme.typography.bodySmall)
                    if (!safeMode) TextButton(onClick = { host.setSafeMode(true) }) { Text("Start safe mode") }
                }
            }
        }
    }
}

@Composable
private fun PluginRow(entry: PluginEntry, update: String? = null, onClick: () -> Unit) {
    val version = entry.version.takeIf { it.isNotBlank() }?.let { "Version $it" }
    val line = listOfNotNull(version, entry.statusText, update).joinToString(" · ")
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(if (entry.builtIn) Icons.Default.Inventory2 else Icons.Default.Extension, null) },
        headlineContent = { Text(entry.name) },
        supportingContent = if (line.isNotEmpty()) ({ Text(line) }) else null,
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
    )
}
