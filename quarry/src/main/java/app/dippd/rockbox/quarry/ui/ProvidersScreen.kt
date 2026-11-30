package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.api.AdminProvidersOut
import app.dippd.rockbox.quarry.api.ProviderOut
import app.dippd.rockbox.quarry.api.ProviderPatch
import app.dippd.rockbox.quarry.ui.LocalShowMessage
import app.dippd.rockbox.quarry.ui.UiMessage
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.quarry.ui.providerNames
import kotlinx.coroutines.launch

@Composable
fun ProvidersScreen(onBack: () -> Unit) {
    val container = quarry()
    val showMessage = LocalShowMessage.current
    val admin = container.isAdmin
    val loader = rememberApiLoader("providers-$admin") {
        if (admin) container.musicApi.adminProviders()
        else AdminProvidersOut(providers = container.musicApi.providers())
    }
    var editing by remember { mutableStateOf<ProviderOut?>(null) }

    fun configure(id: String, patch: ProviderPatch) = container.appScope.launch {
        apiCall { container.musicApi.configureProvider(id, patch) }
            .onSuccess {
                container.forgetDiscovery()
                loader.reload(quiet = true)
                container.refreshMe()
            }
            .onFailure { showMessage(UiMessage(it.userMessage)) }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Search providers") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                (if (admin) "Turning one off here turns it off for everyone." else "Only admins can turn these on or off.") +
                    " To choose for this phone, use Settings › Quarry.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
            ApiLoaded(loader) { data ->
                data.providers.forEach { providerNames[it.id] = it.name }
                data.errors.forEach { e ->
                    ListItem(
                        leadingContent = { Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error) },
                        headlineContent = { Text("Couldn't load provider: ${e.origin}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(e.error, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    )
                }
                data.providers.forEach { p -> ProviderCard(p, admin, onToggle = { configure(p.id, ProviderPatch(enabled = it)) }, onSettings = { editing = p }) }
            }
        }
    }

    editing?.let { p ->
        ProviderSettingsDialog(p, onDismiss = { editing = null }) { values ->
            editing = null
            configure(p.id, ProviderPatch(settings = values))
        }
    }
}

@Composable
private fun ProviderCard(p: ProviderOut, admin: Boolean, onToggle: (Boolean) -> Unit, onSettings: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(p.kinds.joinToString(", ") { "${it}s" }.ifEmpty { null }?.replaceFirstChar { it.uppercase() }, p.origin?.takeIf { it != "built in" }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (admin) Switch(checked = p.enabled, onCheckedChange = onToggle)
            }
            if (p.description.isNotBlank()) Text(p.description, style = MaterialTheme.typography.bodyMedium)
            if (p.contacts.isNotBlank()) Text("Sends to ${p.contacts}", style = MaterialTheme.typography.bodySmall)
            if (p.missingSettings.isNotEmpty()) {
                Text("Needs: " + p.settings.filter { it.key in p.missingSettings }.joinToString { it.label },
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (admin && p.settings.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                p.settings.forEach { s ->
                    Text("${s.label}: " + when {
                        !s.isSet -> "Not set"
                        s.secret -> "Saved"
                        else -> s.value.orEmpty()
                    }, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onSettings) { Text("Change settings") }
            }
        }
    }
}

@Composable
private fun ProviderSettingsDialog(p: ProviderOut, onDismiss: () -> Unit, onSave: (Map<String, String?>) -> Unit) {
    val plain = remember { p.settings.filter { !it.secret }.associate { it.key to mutableStateOf(it.value.orEmpty()) } }
    val secret = remember { p.settings.filter { it.secret }.associate { it.key to TextFieldState() } }
    val clear = remember { p.settings.filter { it.secret }.associate { it.key to mutableStateOf(false) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                p.settings.forEach { s ->
                    if (s.secret) {
                        OutlinedSecureTextField(
                            state = secret.getValue(s.key),
                            label = { Text(s.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            placeholder = if (s.isSet) { { Text("Saved. Leave empty to keep.", maxLines = 1, overflow = TextOverflow.Ellipsis) } } else null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (s.isSet) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Remove saved value", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                Switch(checked = clear.getValue(s.key).value, onCheckedChange = { clear.getValue(s.key).value = it })
                            }
                        }
                    } else {
                        var value by plain.getValue(s.key)
                        OutlinedTextField(value = value, onValueChange = { value = it }, singleLine = true, label = { Text(s.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.fillMaxWidth())
                    }
                    if (s.help.isNotBlank()) Text(s.help, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val out = mutableMapOf<String, String?>()
                plain.forEach { (k, v) -> out[k] = v.value.trim() }
                secret.forEach { (k, field) ->
                    val typed = field.text.toString()
                    when {
                        clear.getValue(k).value -> out[k] = ""
                        typed.isNotEmpty() -> out[k] = typed
                    }
                }
                onSave(out)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
