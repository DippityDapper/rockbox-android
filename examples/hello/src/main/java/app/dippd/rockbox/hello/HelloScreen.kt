package app.dippd.rockbox.hello

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.dippd.rockbox.sdk.PlayerControl
import app.dippd.rockbox.sdk.ScreenScope
import app.dippd.rockbox.sdk.SlotScope
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.pluginString
import app.dippd.rockbox.sdk.pluginVector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

class HelloViewModel : ViewModel() {
    private val _taps = MutableStateFlow(0)
    val taps: StateFlow<Int> = _taps

    fun tap() = _taps.update { it + 1 }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelloScreen(scope: ScreenScope, sentFlow: StateFlow<List<Track>>, player: PlayerControl) {
    val vm: HelloViewModel = viewModel()
    val taps by vm.taps.collectAsStateWithLifecycle()
    val sent by sentFlow.collectAsStateWithLifecycle()
    var crash by rememberSaveable { mutableStateOf(false) }
    if (crash) error("Hello plugin crashed on purpose")

    Scaffold(topBar = { TopAppBar(title = { Text(pluginString(R.string.screen_title)) }) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(pluginVector(R.drawable.ic_hello), null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.size(12.dp))
                        Text(pluginString(R.string.screen_intro), style = MaterialTheme.typography.bodyLarge)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { vm.tap() }) { Text(pluginString(R.string.tap)) }
                        Text(pluginString(R.string.counter, taps))
                    }
                    OutlinedButton(onClick = { crash = true }) { Text(pluginString(R.string.crash)) }
                    Text(pluginString(R.string.sent_title), style = MaterialTheme.typography.titleMedium)
                    if (sent.isEmpty()) Text(pluginString(R.string.nothing_sent), style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(sent, key = { it.id.toString() }) { track ->
                ListItem(
                    headlineContent = { Text(track.title) },
                    supportingContent = { Text(track.artistLine) },
                    trailingContent = { TextButton(onClick = { player.playNext(listOf(track)) }) { Text(pluginString(R.string.play_next)) } },
                )
            }
        }
    }
}

@Composable
fun HelloHomeSection(scope: SlotScope, sentFlow: StateFlow<List<Track>>) {
    val sent by sentFlow.collectAsStateWithLifecycle()
    app.dippd.rockbox.sdk.ui.SectionTitle(pluginString(R.string.home_title))
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(pluginString(R.string.home_body, sent.size), Modifier.weight(1f))
            TextButton(onClick = { scope.ui.open("main") }) { Text(pluginString(R.string.open)) }
        }
    }
}
