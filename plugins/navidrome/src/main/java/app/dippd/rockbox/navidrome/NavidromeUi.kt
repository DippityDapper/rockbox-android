package app.dippd.rockbox.navidrome

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.navidrome.api.NavidromeAuth
import app.dippd.rockbox.navidrome.api.NowPlayingEntry
import app.dippd.rockbox.navidrome.api.SubsonicApi
import app.dippd.rockbox.navidrome.api.SubsonicAuthInterceptor
import app.dippd.rockbox.navidrome.api.SubsonicCredentials
import app.dippd.rockbox.navidrome.api.SubsonicException
import app.dippd.rockbox.navidrome.api.SubsonicRepository
import app.dippd.rockbox.navidrome.api.createService
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.ConnectionDraft
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.SetupScope
import app.dippd.rockbox.sdk.SlotScope
import app.dippd.rockbox.sdk.okhttp.okHttp
import app.dippd.rockbox.sdk.ui.ArtworkImage
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.SectionTitle
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavidromeSetup(ctx: PluginContext, scope: SetupScope, onSaved: (String) -> Unit) {
    val existing = scope.existing
    var url by rememberSaveable { mutableStateOf((existing?.config?.get("url") as? JsonPrimitive)?.content ?: "https://") }
    var username by rememberSaveable { mutableStateOf((existing?.config?.get("username") as? JsonPrimitive)?.content ?: "") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val coroutines = rememberCoroutineScope()

    fun signIn() {
        busy = true
        error = null
        coroutines.launch {
            val result = runCatching {
                val base = url.trim().trimEnd('/')
                val login = NavidromeAuth(ctx.okHttp).login(base, username.trim(), password)
                val creds = login?.credentials ?: SubsonicCredentials.fromPassword(username.trim(), password)
                val http = ctx.okHttp.newBuilder().addInterceptor(SubsonicAuthInterceptor { creds }).build()
                SubsonicRepository { createService(base, http, SubsonicApi::class.java) }.ping()
                val host = base.substringAfter("://")
                scope.save(
                    ConnectionDraft(
                        name = existing?.name ?: host,
                        config = NavidromePlugin.config(base, username.trim()),
                        secrets = mapOf("username" to creds.username, "salt" to creds.salt, "token" to creds.token),
                        id = existing?.id,
                    ),
                )
            }
            busy = false
            result.onSuccess {
                password = ""
                onSaved(it.id)
                scope.done()
            }.onFailure { e ->
                error = when (e) {
                    is SubsonicException -> if (e.code == 40) "Wrong username or password" else e.message
                    is IOException -> "Can't reach that server. Check the address."
                    else -> e.message ?: "Couldn't sign in"
                }
            }
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text(if (existing == null) "Add a Navidrome server" else "Sign in to ${existing.name}") }, navigationIcon = { BackButton({ scope.cancel() }) }) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Works with Navidrome and other Subsonic-compatible servers. Your password is only used to sign in and is never saved.", style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(url, { url = it }, label = { Text("Server address") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(username, { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { signIn() }, enabled = !busy && url.length > 8 && username.isNotBlank() && password.isNotEmpty()) { Text("Sign in") }
                TextButton(onClick = { scope.cancel() }) { Text("Cancel") }
                if (busy) CircularProgressIndicator(Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
fun ListeningNow(ctx: PluginContext, source: NavidromeSource, scope: SlotScope) {
    val active by ctx.connections.active.collectAsStateWithLifecycle()
    val offline by ctx.network.offlineMode.collectAsStateWithLifecycle()
    val connection = active?.takeIf { it.type == SOURCE } ?: return
    if (offline) return
    var entries by remember(connection.id) { mutableStateOf<List<NowPlayingEntry>>(emptyList()) }
    val me = (connection.config["username"] as? JsonPrimitive)?.content
    val coroutines = rememberCoroutineScope()
    LaunchedEffect(connection.id) {
        entries = runCatching { source.client(connection.id).repo.nowPlaying() }.getOrDefault(emptyList()).filter { it.username != me }
    }
    if (entries.isEmpty()) return
    Column {
        SectionTitle("Listening now")
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(entries, key = { it.username + it.id }) { e ->
                Column(
                    Modifier.width(140.dp).clickable {
                        coroutines.launch {
                            runCatching { source.client(connection.id).repo.song(e.id).toTrack(connection.id) }
                                .onSuccess { ctx.player.play(listOf(it)) }
                                .onFailure { scope.ui.showMessage("Couldn't play it: ${it.message}") }
                        }
                    },
                ) {
                    ArtworkImage(e.coverArt?.let { Artwork(SOURCE, connection.id, it) }, size = 140.dp)
                    Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    Text("${e.username}${e.artist?.let { " · $it" } ?: ""}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
