package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.api.FeaturesPatch
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.ChoiceRow
import app.dippd.rockbox.sdk.ui.LinkRow
import app.dippd.rockbox.sdk.ui.SettingsHeader
import app.dippd.rockbox.sdk.ui.SwitchRow
import app.dippd.rockbox.quarry.ui.LocalShowMessage
import app.dippd.rockbox.quarry.ui.UiMessage
import app.dippd.rockbox.quarry.quarry
import kotlinx.coroutines.launch

@Composable
fun ServerFeaturesScreen(onBack: () -> Unit, onProviders: () -> Unit) {
    val container = quarry()
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val features by container.features.collectAsStateWithLifecycle()
    val failed by container.meFailed.collectAsStateWithLifecycle()
    val admin = container.isAdmin
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) { container.refreshMe() }

    fun patch(p: FeaturesPatch) = scope.launch {
        apiCall { container.musicApi.putFeatures(p) }
            .onSuccess { container.features.value = it }
            .onFailure { showMessage(UiMessage(it.userMessage)) }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Server features") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        val f = features
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            if (f == null) {
                LoadNote(failed = failed) { attempt++ }
                return@Column
            }
            Text(
                (if (admin) "Applies to everyone on this server." else "Set by your server's admin.") +
                    " To change only this phone, use Settings › Quarry.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
            SettingsHeader("Getting music")
            ServerRow("Downloads", f.downloadsEnabled, { patch(FeaturesPatch(downloadsEnabled = it)) }, "Search and download into your library", admin)
            LinkRow(
                "Search providers",
                "${f.sourcesEnabled.size} of ${f.sourcesAvailable.size} on" +
                    (f.sourcesEnabled.joinToString { providerName(it) }.ifEmpty { null }?.let { ": $it" } ?: ""),
                Icons.Default.Search,
                onProviders,
            )
            ServerRow("Uploads", f.uploadsEnabled, { patch(FeaturesPatch(uploadsEnabled = it)) }, "Upload files from a phone", admin)

            SettingsHeader("Tags for new downloads")
            val cleanup = listOf("off" to "Off", "basic" to "Basic: tidy titles", "full" to "Full: also find album, year and track")
            if (admin) {
                ChoiceRow("Tag cleanup", cleanup, f.tagCleanup) { patch(FeaturesPatch(tagCleanup = it)) }
            } else {
                ListItem(headlineContent = { Text("Tag cleanup") }, supportingContent = { Text(cleanup.firstOrNull { it.first == f.tagCleanup }?.second ?: readable(f.tagCleanup)) })
            }
            ServerRow("YouTube Music lookups", f.catalogLookups, { patch(FeaturesPatch(catalogLookups = it)) },
                "Finds album details for Full cleanup and fixes. Sends titles to YouTube Music.", admin)
            ServerRow("Fixes", f.fixesEnabled, { patch(FeaturesPatch(fixesEnabled = it)) }, "Review tag fixes before they're applied", admin)
            ListItem(
                headlineContent = { Text("AI help") },
                supportingContent = { Text(if (f.aiMode == "off") "Off (set up in Admin › AI)" else "On: ${aiModeLabel(f.aiMode)}") },
            )

            SettingsHeader("Online extras")
            ServerRow("Lyrics from LRCLIB", f.lyricsFetch, { patch(FeaturesPatch(lyricsFetch = it)) }, "For songs without lyrics. Sends titles to lrclib.net.", admin)
            ServerRow("Discovery", f.discoveryEnabled, { patch(FeaturesPatch(discoveryEnabled = it)) }, "Radio, mixes and new releases using YouTube Music", admin)
            Text(
                "Quarry ${f.version}" + (if (f.serverName != "Quarry" && f.serverName.isNotBlank()) " · ${f.serverName}" else ""),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

fun sourceName(source: String) = when (source) {
    "youtube_music" -> "YouTube Music"
    "youtube" -> "YouTube"
    "soundcloud" -> "SoundCloud"
    else -> source
}

@Composable
private fun ServerRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, summary: String, admin: Boolean) {
    if (admin) {
        SwitchRow(title, checked, onChange, summary)
        return
    }
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Text(if (checked) "On" else "Off", color = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}
