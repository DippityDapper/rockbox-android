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
import app.dippd.rockbox.navidrome.api.ApiException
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
import app.dippd.rockbox.sdk.ui.attempt
import app.dippd.rockbox.sdk.ui.friendlyMessage
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.HttpException
import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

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
            val result = attempt {
                val base = cleanServerAddress(url)
                val login = NavidromeAuth(ctx.okHttp).login(base, username.trim(), password)
                val creds = login?.credentials ?: SubsonicCredentials.fromPassword(username.trim(), password)
                val http = ctx.okHttp.newBuilder().addInterceptor(SubsonicAuthInterceptor { creds }).build()
                SubsonicRepository { createService(base, http, SubsonicApi::class.java) }.ping()
                val host = base.substringAfter("://")
                scope.save(
                    ConnectionDraft(
                        name = existing?.name ?: host,
                        config = NavidromePlugin.config(base, username.trim()),
                        secrets = mapOf("username" to creds.username, "salt" to creds.salt, "token" to creds.token, NavidromeSource.signedInNow()) +
                            (login?.session?.let { NavidromeSource.sessionSecrets(it) } ?: emptyMap()),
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
                error = signInError(e)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Add a Navidrome server" else "Sign in to ${existing.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton({ scope.cancel() }) },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Works with Navidrome and other Subsonic servers. Your password isn't saved.", style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(url, { url = it }, label = { Text("Server address") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(username, { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, maxLines = 4, overflow = TextOverflow.Ellipsis) }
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
    val coroutines = rememberCoroutineScope()
    LaunchedEffect(connection.id) {
        val mine = listOfNotNull((connection.config["username"] as? JsonPrimitive)?.content, ctx.connections.secrets(connection.id)["username"])
        entries = othersListening(attempt { source.nowPlaying(connection.id) }.getOrDefault(emptyList()), mine)
    }
    if (entries.isEmpty()) return
    Column {
        SectionTitle("Listening now")
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(entries, key = { listeningKey(it) }) { e ->
                Column(
                    Modifier.width(140.dp).clickable {
                        coroutines.launch {
                            attempt { source.song(connection.id, e.id) }
                                .onSuccess { ctx.player.play(listOf(it)) }
                                .onFailure { scope.ui.showMessage(it.friendlyMessage()) }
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

internal fun listeningKey(e: NowPlayingEntry): String = "${e.username}|${e.playerName.orEmpty()}|${e.id}"

internal fun othersListening(entries: List<NowPlayingEntry>, myNames: List<String>): List<NowPlayingEntry> {
    val mine = myNames.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    return entries.filter { it.username.trim().lowercase() !in mine }.distinctBy { listeningKey(it) }
}

internal fun cleanServerAddress(input: String): String {
    var address = input.trim().substringBefore('#').substringBefore('?').trim().trimEnd('/')
    if (!address.contains("://")) address = "https://$address"
    val pathStart = address.indexOf('/', address.indexOf("://") + 3).takeIf { it >= 0 } ?: return address
    var path = address.drop(pathStart)
    val rest = "$path/".lastIndexOf("/rest/", ignoreCase = true)
    if (rest >= 0) path = path.take(rest).trimEnd('/')
    if (path.endsWith("/app", ignoreCase = true)) path = path.dropLast(4).trimEnd('/')
    return address.take(pathStart) + path
}

internal fun signInError(e: Throwable): String = when (e) {
    is ApiException -> e.message
    is SubsonicException -> if (e.rejectsSignIn) "Wrong username or password" else e.friendlyMessage()
    is SerializationException, is SSLHandshakeException, is SSLPeerUnverifiedException -> e.friendlyMessage()
    is IOException -> "Can't reach that server. Check the address."
    is HttpException -> if (e.code() == 404) "No server found at that address." else e.friendlyMessage()
    is IllegalArgumentException -> "That address doesn't look right. Check it."
    else -> e.friendlyMessage()
}
