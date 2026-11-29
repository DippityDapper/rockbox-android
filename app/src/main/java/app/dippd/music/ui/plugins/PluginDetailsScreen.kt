package app.dippd.music.ui.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExtensionOff
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.plugins.PluginEntry
import app.dippd.music.plugins.PluginStatus
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.settings.UpdateBlock
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.LinkRow
import app.dippd.rockbox.sdk.ui.SettingsHeader
import app.dippd.rockbox.sdk.ui.SwitchRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginDetailsScreen(id: String, onBack: () -> Unit, onOpenSettings: (pluginId: String, pageId: String) -> Unit) {
    val host = appContainer().plugins
    val entries by host.entries.collectAsStateWithLifecycle()
    val entry = entries.firstOrNull { it.routeId == id }
    val settingsPages = rememberContributions().slots<Slot.SettingsPage>().filter { entry?.pluginId != null && it.first.pluginId == entry.pluginId }
    var trusting by remember { mutableStateOf(false) }
    val updates by appContainer().updates.state.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text(entry?.name ?: "Plugin") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        if (entry == null) {
            Column(
                Modifier.padding(padding).fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Default.ExtensionOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("This plugin isn't installed any more.", Modifier.padding(top = 12.dp))
            }
            return@Scaffold
        }
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                val version = entry.version.takeIf { it.isNotBlank() }?.let { "Version $it" }
                Text(listOfNotNull(version, if (entry.builtIn) "Built in" else null).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (entry.summary.isNotBlank()) Text(entry.summary, Modifier.padding(top = 8.dp))
            }

            StatusCard(entry, onTrust = { trusting = true })

            val toggleable = entry.pluginId != null &&
                entry.status in setOf(PluginStatus.ON, PluginStatus.OFF, PluginStatus.CRASHED, PluginStatus.MISSING_REQUIREMENT)
            if (toggleable) {
                SwitchRow(
                    title = "On",
                    checked = entry.status == PluginStatus.ON,
                    onChange = { host.setEnabled(entry, it) },
                    summary = if (entry.status == PluginStatus.ON) "Its features are in Rockbox now" else "Its features are hidden",
                )
            }

            updates.item(entry.packageName)?.takeIf { !entry.builtIn }?.let { item ->
                SettingsHeader("Updates")
                UpdateBlock(item, updates)
            }

            if (settingsPages.isNotEmpty()) {
                SettingsHeader("Settings")
                settingsPages.forEach { (c, page) ->
                    LinkRow(page.title, page.summary.ifBlank { null }, Icons.Default.Settings) { onOpenSettings(c.pluginId, page.id) }
                }
            }

            SettingsHeader("About")
            Fact("Network", if (entry.usesNetwork) "Uses the internet" else "Works without the internet")
            Fact("Outside services", entry.outsideServices.joinToString().ifBlank { "None" })
            if (entry.requires.isNotEmpty()) {
                Fact("Needs", entry.requires.joinToString { req -> entries.firstOrNull { it.pluginId == req }?.name ?: req })
            }
            entry.pluginId?.let { Fact("Plugin id", it) }
            entry.packageName?.let { Fact("App", it) }
            entry.fingerprint?.let { Fact("Developer key", it, monospace = true) }
        }
    }

    if (trusting && entry != null) {
        AlertDialog(
            onDismissRequest = { trusting = false },
            icon = { Icon(Icons.Default.GppMaybe, null) },
            title = { Text("Trust ${entry.name}?") },
            text = {
                Column {
                    Text("A trusted plugin runs inside Rockbox and can see everything Rockbox can, including your server sign-ins. Only trust plugins from people you trust, the same as installing an app.")
                    Text("App: ${entry.packageName}", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                    Text("Developer key:", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                    Text(entry.fingerprint.orEmpty(), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    host.trust(entry)
                    trusting = false
                }) { Text("Trust") }
            },
            dismissButton = { TextButton(onClick = { trusting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StatusCard(entry: PluginEntry, onTrust: () -> Unit) {
    val text = entry.statusText ?: return
    if (entry.status == PluginStatus.OFF) return
    val problem = entry.status in setOf(PluginStatus.CRASHED, PluginStatus.FAILED, PluginStatus.NEEDS_UPDATE)
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (problem) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(text, style = MaterialTheme.typography.titleSmall)
            entry.detail?.let { Text(it, Modifier.padding(top = 4.dp)) }
            if (entry.status == PluginStatus.UNTRUSTED) {
                Text(
                    "Plugins signed by someone other than Rockbox's developer stay off until you trust them.",
                    Modifier.padding(top = 4.dp),
                )
                FilledTonalButton(onClick = onTrust, modifier = Modifier.padding(top = 8.dp)) { Text("Trust…") }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String, monospace: Boolean = false) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = { Text(value, fontFamily = if (monospace) FontFamily.Monospace else null) },
    )
}
