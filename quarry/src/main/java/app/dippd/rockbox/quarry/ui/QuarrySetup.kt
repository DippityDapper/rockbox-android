package app.dippd.rockbox.quarry.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import app.dippd.rockbox.quarry.api.toApiException
import app.dippd.rockbox.quarry.quarry
import app.dippd.rockbox.sdk.SetupScope
import app.dippd.rockbox.sdk.ui.BackButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuarrySetup(scope: SetupScope) {
    val core = quarry()
    val existing = scope.existing
    val linked = existing?.linkedTo?.let { core.ctx.connections.get(it) }
    val known = remember { if (existing == null) core.navidromeConnection() else null }
    var quarryUrl by rememberSaveable { mutableStateOf((existing?.config?.get("url") as? JsonPrimitive)?.content ?: "https://") }
    var navidromeUrl by rememberSaveable { mutableStateOf(((linked ?: known)?.config?.get("url") as? JsonPrimitive)?.content ?: "https://") }
    var navidromeSettled by rememberSaveable { mutableStateOf(linked != null || known != null) }
    var navidromeHint by rememberSaveable { mutableStateOf(if (known != null) "From your Navidrome connection" else null) }
    var username by rememberSaveable { mutableStateOf(((existing ?: known)?.config?.get("username") as? JsonPrimitive)?.content ?: "") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val coroutines = rememberCoroutineScope()

    fun signIn() {
        busy = true
        error = null
        coroutines.launch {
            val reuse = known?.takeIf { sameServer((it.config["url"] as? JsonPrimitive)?.content, navidromeUrl) }?.id
            runCatching { core.signIn(existing, quarryUrl, navidromeUrl, username, password, reuse) }
                .onSuccess {
                    password = ""
                    busy = false
                    scope.done()
                }
                .onFailure {
                    busy = false
                    error = it.toApiException().message ?: "Couldn't sign in"
                }
        }
    }

    LaunchedEffect(quarryUrl) {
        if (navidromeSettled || !looksLikeServer(quarryUrl)) return@LaunchedEffect
        delay(700)
        val found = core.serverNavidromeUrl(quarryUrl) ?: return@LaunchedEffect
        if (!navidromeSettled) {
            navidromeUrl = found
            navidromeHint = "Found through your Quarry server"
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text(if (existing == null) "Connect to Quarry" else "Sign in to Quarry") }, navigationIcon = { BackButton({ scope.cancel() }) }) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Quarry runs next to your Navidrome server and adds online search, downloads, discovery and library tools. " +
                    "Sign in with your Navidrome account. Your password is only used to sign in and is never saved.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(quarryUrl, { quarryUrl = it }, label = { Text("Quarry address") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(
                navidromeUrl,
                {
                    navidromeUrl = it
                    navidromeSettled = true
                    navidromeHint = null
                },
                label = { Text("Navidrome address") },
                supportingText = navidromeHint?.let { hint -> { Text(hint) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(username, { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { signIn() }, enabled = !busy && quarryUrl.length > 8 && navidromeUrl.length > 8 && username.isNotBlank() && password.isNotEmpty()) {
                    Text("Sign in")
                }
                TextButton(onClick = { scope.cancel() }) { Text("Cancel") }
                if (busy) CircularProgressIndicator(Modifier.padding(start = 8.dp))
            }
        }
    }
}

internal fun sameServer(a: String?, b: String?): Boolean {
    val left = a?.trim()?.trimEnd('/')?.lowercase()
    return !left.isNullOrEmpty() && left == b?.trim()?.trimEnd('/')?.lowercase()
}

internal fun looksLikeServer(url: String): Boolean {
    val host = url.trim().removePrefix("https://").removePrefix("http://").substringBefore('/')
    return host.length > 3 && ('.' in host || ':' in host)
}
