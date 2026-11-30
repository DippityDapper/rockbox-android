package app.dippd.music.ui.connections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ExtensionOff
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.plugins.Registered
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.common.withoutName
import app.dippd.music.ui.plugins.PluginContent
import app.dippd.music.ui.plugins.rememberContributions
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.ConnectionDraft
import app.dippd.rockbox.sdk.ConnectionType
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.SetupScope
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.SectionTitle
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionsScreen(onBack: () -> Unit, onSetup: (type: String, connectionId: String?) -> Unit, onPlugins: () -> Unit) {
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val all by container.connections.all.collectAsStateWithLifecycle()
    val active by container.connections.active.collectAsStateWithLifecycle()
    val version by container.plugins.version.collectAsStateWithLifecycle()
    val types = remember(version) { container.plugins.connectionTypes() }
    var removing by remember { mutableStateOf<Connection?>(null) }

    Scaffold(topBar = { TopAppBar(title = { Text("Servers") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Music on this phone always plays. Add a server to stream more.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
            val main = all.filter { it.linkedTo == null }
            main.forEach { c ->
                val linked = all.filter { it.linkedTo == c.id }
                val type = types.firstOrNull { it.value.id == c.type }
                ConnectionRow(
                    connection = c,
                    linked = linked,
                    isActive = c.id == active?.id,
                    pluginMissing = type == null,
                    onActivate = { scope.launch { container.connections.activate(c.id) } },
                    onSignIn = { onSetup(c.type, c.id) },
                    onRemove = { removing = c },
                    onLinkedSignIn = { l -> onSetup(l.type, l.id) },
                    linkedMissing = { l -> types.none { it.value.id == l.type } },
                )
            }
            HorizontalDivider()
            SectionTitle("Add a server")
            if (types.isEmpty()) {
                ListItem(
                    leadingContent = { Icon(Icons.Default.ExtensionOff, null) },
                    headlineContent = { Text("No server plugins on") },
                    supportingContent = { Text("Turn on Navidrome or Quarry in Plugins.") },
                    modifier = Modifier.clickable(onClick = onPlugins),
                )
            }
            types.forEach { t ->
                ListItem(
                    leadingContent = { Icon(t.value.icon, null) },
                    headlineContent = { Text(t.value.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(t.value.summary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable { onSetup(t.value.id, null) },
                )
            }
        }
    }

    removing?.let { c ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${c.name}?", maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text("Its sign-in is removed from this phone. Downloads stay. Nothing changes on the server.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    container.appScope.launch { container.removeConnection(c) }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ConnectionRow(
    connection: Connection,
    linked: List<Connection>,
    isActive: Boolean,
    pluginMissing: Boolean,
    onActivate: () -> Unit,
    onSignIn: () -> Unit,
    onRemove: () -> Unit,
    onLinkedSignIn: (Connection) -> Unit,
    linkedMissing: (Connection) -> Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        leadingContent = { Icon(if (isActive) Icons.Default.CheckCircle else Icons.Default.Dns, null) },
        headlineContent = { Text(connection.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                withoutName(connection.summary, connection.name).ifBlank { null }?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                when {
                    pluginMissing -> Text("Plugin missing or off", color = MaterialTheme.colorScheme.error, maxLines = 1)
                    isActive -> Text("In use", maxLines = 1)
                    else -> Text("Not in use", maxLines = 1)
                }
            }
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!pluginMissing) DropdownMenuItem(text = { Text("Sign in again") }, onClick = { menu = false; onSignIn() })
                    DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onRemove() })
                }
            }
        },
        modifier = Modifier.clickable(onClick = onActivate),
    )
    linked.forEach { l ->
        ListItem(
            leadingContent = { Icon(Icons.Default.Link, null, Modifier.padding(start = 24.dp)) },
            headlineContent = { Text(l.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = if (l.summary.isBlank() && !linkedMissing(l)) {
                null
            } else {
                {
                    Column {
                        l.summary.ifBlank { null }?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        if (linkedMissing(l)) Text("Plugin missing or off", color = MaterialTheme.colorScheme.error, maxLines = 1)
                    }
                }
            },
            modifier = Modifier.clickable { if (!linkedMissing(l)) onLinkedSignIn(l) },
        )
    }
}

@Composable
fun ConnectionSetupHost(type: String, connectionId: String?, onDone: () -> Unit) {
    val container = appContainer()
    val version by container.plugins.version.collectAsStateWithLifecycle()
    val registered: Registered<ConnectionType>? = remember(version, type) { container.plugins.connectionTypes().firstOrNull { it.value.id == type } }
    val contribution = rememberContributions().firstOrNull { it.pluginId == registered?.pluginId }
    if (registered == null) {
        onDone()
        return
    }
    val ctx = container.plugins.contextFor(registered.pluginId) ?: run { onDone(); return }
    val existing = connectionId?.let { container.connections.get(it) }
    val scope = remember(registered, connectionId) {
        object : SetupScope {
            override val ui: HostUi = ctx.ui
            override val existing: Connection? = existing
            override suspend fun save(draft: ConnectionDraft): Connection = ctx.connections.save(type, draft)
            override fun done() = onDone()
            override fun cancel() = onDone()
        }
    }
    if (contribution != null) PluginContent(contribution) { registered.value.Setup(scope) } else registered.value.Setup(scope)
}
