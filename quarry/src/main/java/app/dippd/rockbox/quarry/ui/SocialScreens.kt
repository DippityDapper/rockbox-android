package app.dippd.rockbox.quarry.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.QuarryCore
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.userMessage
import app.dippd.rockbox.quarry.api.AdminLibraryOut
import app.dippd.rockbox.quarry.api.AdminUserCreate
import app.dippd.rockbox.quarry.api.AdminUserOut
import app.dippd.rockbox.quarry.api.AdminUserPatch
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.ui.ArtworkImage
import app.dippd.rockbox.quarry.ui.LocalShowMessage
import app.dippd.rockbox.sdk.ui.SectionTitle
import app.dippd.rockbox.quarry.ui.UiMessage
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.ui.BackButton
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
fun ListenTogetherScreen(onBack: () -> Unit) {
    val container = quarry()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val together = container.together
    val room by together.room.collectAsStateWithLifecycle()
    val message by together.message.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf("") }

    Scaffold(topBar = { TopAppBar(title = { Text("Listen together") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            val r = room
            if (r == null) {
                Text("One person plays; everyone hears it on their own phone.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { scope.launch { together.create().onFailure { showMessage(UiMessage(it.userMessage)) } } },
                    modifier = Modifier.fillMaxWidth()) { Text("Start a room") }
                HorizontalDivider()
                OutlinedTextField(value = code, onValueChange = { code = it.uppercase().take(6) }, singleLine = true,
                    label = { Text("Room code") }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = { scope.launch { together.join(code).onFailure { showMessage(UiMessage(it.userMessage)) } } },
                    enabled = code.length == 6, modifier = Modifier.fillMaxWidth(),
                ) { Text("Join") }
            } else {
                Text("Room code", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.code, fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "Join me in Rockbox: Listen together, code ${r.code}")
                        context.startActivity(Intent.createChooser(intent, "Share the code"))
                    }) { Icon(Icons.Default.Share, "Share the code") }
                }
                Text(if (together.isHost) "You're the host. Everyone hears what you play." else "${r.host.name} is playing. Your player follows along.",
                    style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                r.state.title?.let {
                    ListItem(
                        leadingContent = { ArtworkImage(r.state.coverArt?.let { c -> container.navidromeConnectionId()?.let { Artwork("navidrome", it, c) } }) },
                        headlineContent = { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(listOfNotNull(r.state.artist?.ifBlank { null }, if (r.state.playing) "Playing" else "Paused").joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                    )
                }
                SectionTitle("In the room (${r.members.size})")
                r.members.forEach { m ->
                    ListItem(leadingContent = { Icon(Icons.Default.Person, null) }, headlineContent = { Text(m.name + if (m.id == r.host.id) " (host)" else "", maxLines = 1, overflow = TextOverflow.Ellipsis) })
                }
                OutlinedButton(onClick = { scope.launch { together.leave() } }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (together.isHost) "End room" else "Leave")
                }
            }
        }
    }
}

data class PeoplePage(val users: List<AdminUserOut>, val libraries: List<AdminLibraryOut>)

@Composable
fun PeopleScreen(onBack: () -> Unit) {
    val container = quarry()
    val showMessage = LocalShowMessage.current
    val loader = rememberApiLoader("people") {
        coroutineScope {
            val users = async { container.musicApi.users() }
            val libs = async { container.musicApi.allLibraries() }
            PeoplePage(users.await(), libs.await())
        }
    }
    var editing by remember { mutableStateOf<AdminUserOut?>(null) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<AdminUserOut?>(null) }
    val me = container.me.value?.user?.username ?: container.tokens()?.user?.username

    Scaffold(topBar = { TopAppBar(title = { Text("People") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            ApiLoaded(loader) { page ->
                LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                    items(page.users, key = { it.id }) { u ->
                        ListItem(
                            modifier = Modifier.clickable { editing = u },
                            leadingContent = { Icon(if (u.isAdmin) Icons.Default.AdminPanelSettings else Icons.Default.Person, null) },
                            headlineContent = {
                                Text(u.name?.takeIf { it.isNotBlank() && it != u.username }?.let { "$it (${u.username})" } ?: u.username, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Text(
                                    listOfNotNull(
                                        if (u.isAdmin) "Admin" else null,
                                        page.libraries.filter { it.id in u.libraryIds }.joinToString(", ") { it.name }.ifBlank { "No libraries" },
                                    ).joinToString(" · "),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = {
                                if (u.username != me) IconButton(onClick = { removing = u }) { Icon(Icons.Default.Delete, "Remove") }
                            },
                        )
                    }
                }
                editing?.let { u -> UserDialog(u, page.libraries, onDismiss = { editing = null }) { patch, _ ->
                    editing = null
                    container.appScope.launch {
                        apiCall { container.musicApi.updateUser(u.id, patch) }
                            .onSuccess { loader.reload(quiet = true) }
                            .onFailure { showMessage(UiMessage(it.userMessage)) }
                    }
                } }
                if (adding) UserDialog(null, page.libraries, onDismiss = { adding = false }) { _, create ->
                    adding = false
                    container.appScope.launch {
                        apiCall { container.musicApi.createUser(create!!) }
                            .onSuccess { loader.reload(quiet = true); showMessage(UiMessage("Added ${it.username}")) }
                            .onFailure { showMessage(UiMessage(it.userMessage)) }
                    }
                }
            }
            ExtendedFloatingActionButton(
                onClick = { adding = true }, icon = { Icon(Icons.Default.PersonAdd, null) }, text = { Text("Add someone") },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
    }
    removing?.let { u ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${u.username}?", maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text("Deletes their account, playlists and play counts. Music files stay.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    container.appScope.launch {
                        apiCall { container.musicApi.deleteUser(u.id) }
                            .onSuccess { loader.reload(quiet = true) }
                            .onFailure { showMessage(UiMessage(it.userMessage)) }
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun UserDialog(
    user: AdminUserOut?,
    libraries: List<AdminLibraryOut>,
    onDismiss: () -> Unit,
    onSave: (AdminUserPatch, AdminUserCreate?) -> Unit,
) {
    var username by remember { mutableStateOf(user?.username ?: "") }
    var name by remember { mutableStateOf(user?.name ?: "") }
    var admin by remember { mutableStateOf(user?.isAdmin ?: false) }
    val password = remember { TextFieldState() }
    val chosen = remember { mutableStateListOf<Int>().apply { addAll(user?.libraryIds ?: libraries.filter { it.defaultNewUsers }.map { it.id }) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (user == null) "Add someone" else user.username, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (user == null) OutlinedTextField(value = username, onValueChange = { username = it.trim() }, singleLine = true, label = { Text("Username") })
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name") })
                OutlinedSecureTextField(state = password, label = { Text(if (user == null) "Password" else "New password (optional)") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Admin", Modifier.weight(1f))
                    Switch(checked = admin, onCheckedChange = { admin = it })
                }
                Text("Libraries", style = MaterialTheme.typography.titleSmall)
                libraries.forEach { lib ->
                    Row(Modifier.fillMaxWidth().clickable { if (lib.id in chosen) chosen.remove(lib.id) else chosen.add(lib.id) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = lib.id in chosen, onCheckedChange = null)
                        Text(lib.name, Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = user != null || (username.isNotBlank() && password.text.length >= 4),
                onClick = {
                    val pw = password.text.toString().ifEmpty { null }
                    if (user == null) {
                        onSave(AdminUserPatch(), AdminUserCreate(username, pw!!, name.ifBlank { null }, null, admin, chosen.toList()))
                    } else {
                        onSave(AdminUserPatch(name = name, isAdmin = admin, password = pw, libraryIds = chosen.toList()), null)
                    }
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
