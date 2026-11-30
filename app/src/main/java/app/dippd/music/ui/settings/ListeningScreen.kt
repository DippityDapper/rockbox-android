package app.dippd.music.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.ui.common.appContainer
import app.dippd.rockbox.sdk.ui.BackButton
import app.dippd.rockbox.sdk.ui.SwitchRow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListeningScreen(onBack: () -> Unit) {
    val container = appContainer()
    val prefs by container.prefs.prefs.collectAsStateWithLifecycle()
    val connections by container.connections.all.collectAsStateWithLifecycle()
    val version by container.plugins.version.collectAsStateWithLifecycle()
    val sources = remember(connections, version) { container.listeningHistory.sources() }
    val scope = rememberCoroutineScope()

    Scaffold(topBar = { TopAppBar(title = { Text("Listening history") }, navigationIcon = { BackButton(onBack) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(
                "Recommendations learn from what you play, like and rate. Choose which sources count.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
            sources.forEach { s ->
                SwitchRow(
                    title = s.name,
                    checked = s.sharesStats && s.key !in prefs.listeningExcluded,
                    onChange = { on ->
                        scope.launch {
                            container.prefs.update { p ->
                                p.copy(listeningExcluded = if (on) p.listeningExcluded - s.key else p.listeningExcluded + s.key)
                            }
                        }
                    },
                    summary = if (s.sharesStats) s.summary else listOf(s.summary, "Doesn't share listening stats").filter { it.isNotBlank() }.joinToString("\n"),
                    enabled = s.sharesStats,
                )
            }
            Text(
                if (prefs.scrobble) "Plays here also go to your server, so they count once."
                else "Send plays is off, so plays here are added to your server's counts.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
