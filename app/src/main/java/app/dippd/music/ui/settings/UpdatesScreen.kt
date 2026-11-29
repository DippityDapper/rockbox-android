package app.dippd.music.ui.settings

import android.content.Intent
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.BuildConfig
import app.dippd.music.ui.common.appContainer
import app.dippd.music.updates.ApkInstaller
import app.dippd.music.updates.UpdateItem
import app.dippd.music.updates.UpdateKind
import app.dippd.music.updates.UpdatePhase
import app.dippd.music.updates.UpdatesState
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.SettingsHeader
import app.dippd.rockbox.sdk.ui.SwitchRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(onBack: () -> Unit) {
    val container = appContainer()
    val state by container.updates.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val start = rememberUpdateStarter()
    LifecycleResumeEffect(Unit) {
        container.updates.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) { container.updates.checkIfStale() }

    Scaffold(topBar = { TopAppBar(title = { Text("Updates") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            if (!state.canInstall && state.items.any { it.checkable }) InstallPermissionCard()
            val ready = state.available.filter { !it.busy }
            if (ready.size > 1) {
                FilledTonalButton(onClick = { start(ready) }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Update all (${ready.size})")
                }
            }

            state.items.filter { it.kind == UpdateKind.APP }.forEach { item ->
                SettingsHeader(item.name)
                UpdateBlock(item, state)
            }
            val plugins = state.items.filter { it.kind == UpdateKind.PLUGIN }
            SettingsHeader("Plugins")
            if (plugins.isEmpty()) Note("No plugin apps are installed. Built-in plugins update together with ${BuildConfig.APP_NAME}.")
            plugins.forEach { UpdateBlock(it, state) }

            if (state.items.none { it.checkable }) {
                Note("Nothing here is updated from GitHub, so ${BuildConfig.APP_NAME} doesn't check for updates on this phone.")
                return@Column
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(onClick = { scope.launch { container.updates.check() } }, enabled = !state.checking) {
                    Text(if (state.checking) "Checking…" else "Check now")
                }
                if (state.checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            val now = rememberNow()
            Note(if (state.lastChecked > 0) "Last checked ${ago(state.lastChecked, now)}." else "Not checked yet.")
            state.error?.let { Note("The last check didn't finish: $it", error = true) }
            Note(
                "${BuildConfig.APP_NAME} checks GitHub for new versions once a day, and right away when your Quarry server says there's one. " +
                    "Updates set to install automatically go in as soon as they're found. When ${BuildConfig.APP_NAME} updates itself it restarts, " +
                    "and music that was playing carries on afterwards. Android may ask you to confirm (always on Android 11 and older) or offer to scan the app first.",
            )
        }
    }
}

@Composable
fun UpdateBlock(item: UpdateItem, state: UpdatesState, showAutoSwitch: Boolean = true) {
    val container = appContainer()
    val start = rememberUpdateStarter()
    var notes by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(if (item.kind == UpdateKind.APP) "Version ${item.installedVersion}" else item.name) },
        supportingContent = {
            Text(
                statusText(item, state),
                color = if (item.phase is UpdatePhase.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            when {
                item.phase == UpdatePhase.WaitingForYou -> OutlinedButton(onClick = { container.updates.confirm(item.packageName) }) { Text("Continue") }
                item.busy -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                item.canUpdate -> Button(onClick = { start(listOf(item)) }) { Text("Update") }
            }
        },
    )
    val latest = item.latest
    if (latest != null && latest.notes.isNotBlank()) {
        TextButton(onClick = { notes = true }, modifier = Modifier.padding(start = 8.dp)) { Text("What's new in ${latest.version}") }
    }
    if (showAutoSwitch && item.checkable) {
        SwitchRow(
            "Update automatically",
            item.auto,
            { container.updates.setAuto(item.packageName, it) },
            if (item.auto) "New versions install on their own" else "You'll see “Update available” and choose when",
        )
    }
    if (notes && latest != null) {
        AlertDialog(
            onDismissRequest = { notes = false },
            title = { Text("${item.name} ${latest.version}") },
            text = { Text(plainNotes(latest.notes)) },
            confirmButton = { TextButton(onClick = { notes = false }) { Text("Close") } },
        )
    }
}

@Composable
fun UpdatesAvailableCard(onDetails: () -> Unit) {
    val container = appContainer()
    val state by container.updates.state.collectAsStateWithLifecycle()
    val start = rememberUpdateStarter()
    LifecycleResumeEffect(Unit) {
        container.updates.refresh()
        onPauseOrDispose { }
    }
    val waiting = state.needsYou
    if (waiting.isEmpty()) return
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (waiting.size == 1) "Update available" else "Updates available", style = MaterialTheme.typography.titleMedium)
            Text(waiting.joinToString("\n") { "${it.name} ${it.latest?.version.orEmpty()}" + phaseSuffix(it) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ready = waiting.filter { !it.busy }
                if (ready.isNotEmpty()) Button(onClick = { start(ready) }) { Text("Update") }
                TextButton(onClick = onDetails) { Text("Details") }
            }
        }
    }
}

@Composable
fun rememberUpdateStarter(): (List<UpdateItem>) -> Unit {
    val container = appContainer()
    var permission by remember { mutableStateOf(false) }
    var restart by remember { mutableStateOf<List<UpdateItem>?>(null) }
    val context = LocalContext.current

    if (permission) {
        AlertDialog(
            onDismissRequest = { permission = false },
            title = { Text("Allow updates") },
            text = {
                Text(
                    "Android needs your OK before ${BuildConfig.APP_NAME} can install updates. " +
                        "Turn on “Allow from this source” for ${BuildConfig.APP_NAME}, then come back and tap Update again.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    permission = false
                    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
                }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { permission = false }) { Text("Not now") } },
        )
    }
    restart?.let { items ->
        AlertDialog(
            onDismissRequest = { restart = null },
            title = { Text("Update ${BuildConfig.APP_NAME}?") },
            text = { Text(restartNote()) },
            confirmButton = {
                TextButton(onClick = {
                    restart = null
                    container.updates.updateAll(items.map { it.packageName })
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { restart = null }) { Text("Cancel") } },
        )
    }

    return { items ->
        when {
            items.isEmpty() -> Unit
            !ApkInstaller.canInstall(context) -> permission = true
            items.any { it.kind == UpdateKind.APP } -> restart = items
            else -> container.updates.updateAll(items.map { it.packageName })
        }
    }
}

@Composable
private fun InstallPermissionCard() {
    val context = LocalContext.current
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Allow ${BuildConfig.APP_NAME} to install updates", style = MaterialTheme.typography.titleSmall)
            Text("Android asks once. Until then, updates are found but can't be installed.")
            FilledTonalButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
            }) { Text("Allow") }
        }
    }
}

@Composable
private fun Note(text: String, error: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

fun updatesSummary(state: UpdatesState, now: Long): String {
    val available = state.available
    return when {
        available.isNotEmpty() -> "Update available: " + available.joinToString { "${it.name} ${it.latest?.version.orEmpty()}" }
        state.items.isNotEmpty() && state.items.none { it.checkable } -> "Development build: updated from Android Studio"
        state.lastChecked > 0 -> "Up to date · checked ${ago(state.lastChecked, now)}"
        else -> "Check for new versions of ${BuildConfig.APP_NAME} and its plugins"
    }
}

@Composable
fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(TICK_MS)
            value = System.currentTimeMillis()
        }
    }
    return now
}

internal fun ago(time: Long, now: Long): String =
    if (now - time < DateUtils.MINUTE_IN_MILLIS) "just now"
    else DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS).toString()

private const val TICK_MS = 20_000L

private fun statusText(item: UpdateItem, state: UpdatesState): String {
    val latest = item.latest?.version
    val installed = if (item.kind == UpdateKind.PLUGIN) "Version ${item.installedVersion.ifBlank { "unknown" }}" else null
    val status = when (val phase = item.phase) {
        is UpdatePhase.Downloading -> "Downloading $latest" + (phase.percent?.let { " · $it%" } ?: "…")
        UpdatePhase.Installing -> when {
            item.kind != UpdateKind.APP -> "Installing $latest…"
            android.os.Build.VERSION.SDK_INT <= 30 -> "Installing $latest… ${BuildConfig.APP_NAME} closes, then tap the notification to open it"
            else -> "Installing $latest… ${BuildConfig.APP_NAME} restarts when it's done"
        }
        UpdatePhase.Confirming -> "Confirm the update in Android's window"
        UpdatePhase.WaitingForYou -> "Android is still waiting for you to confirm the update"
        is UpdatePhase.Failed -> phase.message
        UpdatePhase.Idle -> when {
            item.blocked != null -> item.blocked
            latest != null -> "Version $latest is available"
            state.lastChecked > 0 -> "Up to date"
            else -> "Not checked yet"
        }
    }
    return listOfNotNull(installed, status).joinToString(" · ")
}

private fun phaseSuffix(item: UpdateItem): String = when (val phase = item.phase) {
    is UpdatePhase.Downloading -> " · downloading"
    UpdatePhase.Installing -> " · installing"
    UpdatePhase.Confirming -> " · confirm in Android's window"
    UpdatePhase.WaitingForYou -> " · waiting for you"
    is UpdatePhase.Failed -> " · ${phase.message}"
    UpdatePhase.Idle -> ""
}

private fun restartNote(): String =
    if (android.os.Build.VERSION.SDK_INT <= 30) {
        "${BuildConfig.APP_NAME} closes while it updates. This version of Android doesn't let it open itself again, so when it's done a notification pops up: tap it to open the new version."
    } else {
        "${BuildConfig.APP_NAME} closes for a moment while it updates and opens again when it's done. If it doesn't, tap the notification that pops up."
    }

internal fun plainNotes(markdown: String): String = markdown
    .replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1")
    .replace("**", "")
    .replace("`", "")
    .replace(Regex("""(?m)^#+\s*"""), "")
    .replace(Regex("""(?m)^- """), "• ")
    .trim()
