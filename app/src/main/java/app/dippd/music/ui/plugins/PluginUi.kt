package app.dippd.music.ui.plugins

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExtensionOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.plugins.Contribution
import app.dippd.music.ui.common.appContainer
import app.dippd.rockbox.sdk.HostUi
import app.dippd.rockbox.sdk.LocalPluginResources
import app.dippd.rockbox.sdk.ScreenScope
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.SlotScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

@Composable
fun rememberContributions(): List<Contribution> {
    val container = appContainer()
    val all by container.plugins.contributions.collectAsStateWithLifecycle()
    return all
}

inline fun <reified T : Slot> List<Contribution>.slots(): List<Pair<Contribution, T>> =
    mapNotNull { c -> (c.slot as? T)?.let { c to it } }

@Composable
fun PluginContent(contribution: Contribution, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPluginResources provides contribution.resources) { content() }
}

@Composable
private fun PluginPage(contribution: Contribution, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PluginContent(contribution, content)
    }
}

private class HostScreenScope(override val ui: HostUi, private val onBack: () -> Unit) : ScreenScope {
    override fun back() = onBack()
}

private class HostSlotScope(override val ui: HostUi) : SlotScope {
    override val searchQuery: kotlinx.coroutines.flow.StateFlow<String> get() = app.dippd.music.ui.search.SearchQuery.current
}

@Composable
fun PluginScreenHost(pluginId: String, screen: String, args: String, onBack: () -> Unit) {
    val contributions = rememberContributions()
    val match = contributions.slots<Slot.Screen>().firstOrNull { (c, s) -> c.pluginId == pluginId && s.id == screen }
    if (match == null) {
        MissingPluginScreen(onBack)
        return
    }
    val (contribution, slot) = match
    val scope = remember(contribution) { HostScreenScope(contribution.context.ui, onBack) }
    val json = remember(args) { runCatching { Json.parseToJsonElement(args).jsonObject }.getOrDefault(JsonObject(emptyMap())) }
    PluginPage(contribution) { slot.content(scope, json) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MissingPluginScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Plugin") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Default.ExtensionOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("This plugin isn't available any more. It may have been turned off or removed.", Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
fun PluginHomeSection(contribution: Contribution, slot: Slot.HomeSection) {
    val scope = remember(contribution) { HostSlotScope(contribution.context.ui) }
    PluginContent(contribution) { slot.content(scope) }
}

@Composable
fun PluginTab(contribution: Contribution, slot: Slot.Tab) {
    val scope = remember(contribution) { HostSlotScope(contribution.context.ui) }
    PluginContent(contribution) { slot.content(scope) }
}

object SlotLists {
    fun List<Contribution>.homeSections(): List<Pair<Contribution, Slot.HomeSection>> = slots<Slot.HomeSection>().sortedBy { it.second.order }
    fun List<Contribution>.navEntries(): List<Pair<Contribution, Slot.NavEntry>> = slots<Slot.NavEntry>().sortedBy { it.second.order }
    fun List<Contribution>.actions(placement: app.dippd.rockbox.sdk.Placement): List<Pair<Contribution, Slot.Action>> =
        slots<Slot.Action>().filter { placement in it.second.placements }
}

@Composable
fun PluginSettingsHost(pluginId: String, page: String, onBack: () -> Unit) {
    val contributions = rememberContributions()
    val match = contributions.slots<Slot.SettingsPage>().firstOrNull { (c, s) -> c.pluginId == pluginId && s.id == page }
    if (match == null) {
        MissingPluginScreen(onBack)
        return
    }
    val (contribution, slot) = match
    val scope = remember(contribution) { HostScreenScope(contribution.context.ui, onBack) }
    PluginPage(contribution) { slot.content(scope) }
}
