package app.dippd.music.ui.home

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.music.plugins.PluginEntry
import app.dippd.music.plugins.PluginStatus
import app.dippd.music.ui.common.appContainer
import app.dippd.music.ui.plugins.routeId
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.Notice
import app.dippd.rockbox.sdk.NoticeAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject

sealed interface NoticeTarget {
    data class Setup(val type: String, val connectionId: String? = null) : NoticeTarget
    data class PluginDetails(val routeId: String) : NoticeTarget
    data class SetPluginEnabled(val entryKey: String, val pluginId: String, val enabled: Boolean) : NoticeTarget
    data class PluginScreen(val pluginId: String, val screen: String, val args: JsonObject) : NoticeTarget
    data object Plugins : NoticeTarget
    data object Servers : NoticeTarget
    data class Dismiss(val noticeId: String) : NoticeTarget
}

data class NoticeButton(val label: String, val target: NoticeTarget)

data class HomeNotice(val id: String, val text: String, val buttons: List<NoticeButton> = emptyList(), val urgent: Boolean = false)

data class ConnectionTypeInfo(val pluginId: String, val typeId: String)

object HomeNotices {
    private val PROBLEMS = setOf(PluginStatus.CRASHED, PluginStatus.FAILED, PluginStatus.NEEDS_UPDATE)

    fun compute(
        entries: List<PluginEntry>,
        types: List<ConnectionTypeInfo>,
        connections: List<Connection>,
        active: Connection?,
        signInNeeded: Set<String>,
        fromPlugins: List<Pair<String, Notice>>,
        safeMode: Boolean,
        welcome: Boolean,
        dismissed: Set<String> = emptySet(),
    ): List<HomeNotice> {
        val out = mutableListOf<HomeNotice>()
        val byPlugin = entries.filter { it.pluginId != null }.associateBy { it.pluginId!! }

        connections.filter { it.id in signInNeeded }.forEach { c ->
            out += HomeNotice(
                "signin-${c.id}",
                "${c.name} needs you to sign in again.",
                listOf(NoticeButton("Sign in", NoticeTarget.Setup(c.type, c.id))),
                urgent = true,
            )
        }

        fromPlugins.forEach { (pluginId, n) ->
            val button = when (val a = n.action) {
                is NoticeAction.SignIn -> connections.firstOrNull { it.id == a.connectionId }?.let { NoticeButton(a.label, NoticeTarget.Setup(it.type, it.id)) }
                is NoticeAction.Open -> NoticeButton(a.label, NoticeTarget.PluginScreen(pluginId, a.screen, a.args))
                null -> null
            }
            val id = "plugin-$pluginId-${n.id}"
            val later = if (n.urgent) null else NoticeButton("Not now", NoticeTarget.Dismiss(id))
            out += HomeNotice(id, n.text, listOfNotNull(later, button), n.urgent)
        }

        active?.let { c ->
            val e = byPlugin[c.pluginId]
            when {
                e == null -> out += HomeNotice(
                    "active-missing-${c.id}",
                    "The plugin for ${c.name} isn't installed.",
                    listOf(NoticeButton("Servers", NoticeTarget.Servers)),
                    urgent = true,
                )
                e.status == PluginStatus.OFF -> out += HomeNotice(
                    "active-off-${c.id}",
                    "${e.name} is off, so ${c.name} can't play.",
                    listOf(NoticeButton("Turn on", NoticeTarget.SetPluginEnabled(e.key, c.pluginId, true))),
                    urgent = true,
                )
            }
        }

        if (safeMode) {
            out += HomeNotice("safe-mode", "Safe mode is on. Installed plugins are off.", listOf(NoticeButton("Plugins", NoticeTarget.Plugins)))
        }

        entries.filter { it.status in PROBLEMS }.forEach { e ->
            val text = when (e.status) {
                PluginStatus.CRASHED -> "${e.name} kept crashing and was turned off."
                PluginStatus.NEEDS_UPDATE -> "${e.name} needs an update."
                else -> "${e.name} couldn't start."
            }
            out += HomeNotice("status-${e.key}-${e.pluginId}", text, listOf(NoticeButton("Details", NoticeTarget.PluginDetails(e.routeId))))
        }

        val covered = out.mapNotNull { n -> (n.buttons.firstOrNull()?.target as? NoticeTarget.SetPluginEnabled)?.takeIf { it.enabled }?.pluginId }.toSet()
        missingRequirements(entries, byPlugin).filter { n -> n.id.removePrefix("needs-") !in covered }.forEach { out += it }

        entries.filter { it.status == PluginStatus.UNTRUSTED }.distinctBy { it.packageName ?: it.key }.forEach { e ->
            val id = "untrusted-${e.packageName ?: e.key}"
            out += HomeNotice(
                id,
                "${e.name} is installed. Review it to turn it on.",
                listOf(NoticeButton("Not now", NoticeTarget.Dismiss(id)), NoticeButton("Review", NoticeTarget.PluginDetails(e.routeId))),
            )
        }

        if (!welcome) {
            entries.filter { it.status == PluginStatus.ON && it.pluginId != null }.forEach { e ->
                val mine = types.filter { it.pluginId == e.pluginId }
                if (mine.isEmpty()) return@forEach
                if (connections.any { c -> mine.any { it.typeId == c.type } }) return@forEach
                val id = "not-signed-in-${e.pluginId}"
                out += HomeNotice(
                    id,
                    "${e.name} is on but not signed in.",
                    listOf(
                        NoticeButton("Not now", NoticeTarget.Dismiss(id)),
                        NoticeButton("Sign in", NoticeTarget.Setup(mine.first().typeId)),
                    ),
                )
            }
        }

        return out.distinctBy { it.id }.filter { it.id !in dismissed }
    }

    private fun missingRequirements(entries: List<PluginEntry>, byPlugin: Map<String, PluginEntry>): List<HomeNotice> {
        val waiting = entries.filter { it.status == PluginStatus.MISSING_REQUIREMENT && it.pluginId != null }
        if (waiting.isEmpty()) return emptyList()
        val blocked = waiting.mapNotNull { it.pluginId }.toSet()
        fun roots(e: PluginEntry, seen: Set<String> = emptySet()): Set<String> = e.requires.flatMap { req ->
            val r = byPlugin[req]
            when {
                req in seen -> emptyList()
                r == null || r.status != PluginStatus.MISSING_REQUIREMENT -> if (r?.status == PluginStatus.ON) emptyList() else listOf(req)
                else -> roots(r, seen + req).toList()
            }
        }.toSet()
        val byRoot = waiting.flatMap { e -> roots(e).map { it to e } }.groupBy({ it.first }, { it.second })
        return byRoot.filterKeys { it !in blocked }.map { (root, dependents) ->
            val r = byPlugin[root]
            val names = dependents.map { it.name }.distinct()
            val who = when (names.size) {
                1 -> "${names[0]} needs"
                2 -> "${names[0]} and ${names[1]} need"
                else -> "${names[0]} and ${names.size - 1} more need"
            }
            if (r != null && r.status == PluginStatus.OFF) {
                HomeNotice("needs-$root", "$who ${r.name}, which is off.", listOf(NoticeButton("Turn on", NoticeTarget.SetPluginEnabled(r.key, root, true))))
            } else {
                HomeNotice("needs-$root", "$who a plugin that isn't working.", listOf(NoticeButton("Plugins", NoticeTarget.Plugins)))
            }
        }
    }
}

@Composable
fun rememberHomeNotices(welcome: Boolean, signInNeeded: Set<String>): List<HomeNotice> {
    val container = appContainer()
    val host = container.plugins
    val entries by host.entries.collectAsStateWithLifecycle()
    val version by host.version.collectAsStateWithLifecycle()
    val safeMode by host.safeMode.collectAsStateWithLifecycle()
    val connections by container.connections.all.collectAsStateWithLifecycle()
    val active by container.connections.active.collectAsStateWithLifecycle()
    val flows = remember(version) { host.noticeFlows() }
    val fromPlugins by remember(flows) { pluginNotices(flows) }.collectAsStateWithLifecycle(emptyList())
    val types = remember(version) { host.connectionTypes().map { ConnectionTypeInfo(it.pluginId, it.value.id) } }
    val dismissed by container.dismissedNotices.ids.collectAsStateWithLifecycle()
    return remember(entries, types, connections, active, signInNeeded, fromPlugins, safeMode, welcome, dismissed) {
        HomeNotices.compute(entries, types, connections, active, signInNeeded, fromPlugins, safeMode, welcome, dismissed)
    }
}

private fun pluginNotices(flows: List<app.dippd.music.plugins.Registered<Flow<List<Notice>>>>): Flow<List<Pair<String, Notice>>> {
    if (flows.isEmpty()) return flowOf(emptyList())
    val tagged = flows.map { r -> r.value.map { list -> list.map { r.pluginId to it } }.catch { emit(emptyList()) } }
    return combine(tagged) { parts -> parts.flatMap { it } }
}

@Composable
fun HomeNoticeCard(notice: HomeNotice, onButton: (NoticeTarget) -> Unit) {
    val colors = if (notice.urgent) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)
    }
    val inline = notice.buttons.size == 1
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), colors = colors) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = if (inline) 4.dp else 12.dp, bottom = if (inline || notice.buttons.isEmpty()) 4.dp else 0.dp)) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (notice.urgent) Icons.Default.ErrorOutline else Icons.Default.Info, null, Modifier.padding(end = 12.dp))
                Text(notice.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (inline) {
                    val b = notice.buttons.single()
                    TextButton(onClick = { onButton(b.target) }) { Text(b.label, maxLines = 1) }
                }
            }
            if (notice.buttons.size > 1) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    notice.buttons.forEach { b ->
                        TextButton(onClick = { onButton(b.target) }) { Text(b.label, maxLines = 1) }
                    }
                }
            }
        }
    }
}

class DismissedNotices(context: Context) {
    private val prefs = context.getSharedPreferences("home_notices", Context.MODE_PRIVATE)
    private val _ids = MutableStateFlow(prefs.getStringSet(KEY, emptySet()).orEmpty().toSet())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    fun dismiss(id: String) {
        val next = _ids.value + id
        prefs.edit { putStringSet(KEY, next) }
        _ids.value = next
    }

    private companion object {
        const val KEY = "dismissed"
    }
}
