package com.example.rockboxplugin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dippd.rockbox.sdk.Placement
import app.dippd.rockbox.sdk.Plugin
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.PluginInfo
import app.dippd.rockbox.sdk.Registry
import app.dippd.rockbox.sdk.Slot
import app.dippd.rockbox.sdk.SyncTask
import app.dippd.rockbox.sdk.TaskContext
import app.dippd.rockbox.sdk.TaskResult
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.pluginString
import app.dippd.rockbox.sdk.ui.Loaded
import app.dippd.rockbox.sdk.ui.SwitchRow
import app.dippd.rockbox.sdk.ui.rememberLoader
import app.dippd.rockbox.sdk.vector

class ExamplePlugin : Plugin {
    override val info = PluginInfo(
        id = "example",
        name = "Example",
        summary = "A starting point: a tab, a Home section, a song action, settings and Sync now.",
        version = "1.0",
    )

    override fun onCreate(ctx: PluginContext, registry: Registry) {
        val res = ctx.android.resources
        val icon = res.vector(R.drawable.ic_plugin)

        registry.slot(Slot.NavEntry(id = "nav", label = res.getString(R.string.nav_label), icon = icon, screen = "main"))

        registry.slot(Slot.Screen(id = "main", title = res.getString(R.string.screen_title)) { _, _ -> MainScreen(ctx) })

        registry.slot(Slot.HomeSection(id = "home", title = res.getString(R.string.home_title)) {
            if (ctx.settings.boolean("greet", default = true)) PlayedCount(ctx, Modifier.padding(horizontal = 16.dp))
        })

        registry.slot(
            Slot.Action(
                id = "title",
                label = res.getString(R.string.action_label),
                icon = icon,
                placements = setOf(Placement.SONG_MENU),
                appliesTo = { it is Track },
            ) { scope, items -> scope.ui.showMessage(items.joinToString { it.title }) },
        )

        registry.slot(Slot.SettingsPage(id = "settings", title = res.getString(R.string.settings_title)) {
            var greet by remember { mutableStateOf(ctx.settings.boolean("greet", default = true)) }
            Column {
                SwitchRow(title = pluginString(R.string.greeting_setting), checked = greet, onChange = {
                    greet = it
                    ctx.settings.putBoolean("greet", it)
                })
            }
        })

        registry.sync(object : SyncTask {
            override val id = "count"
            override val label = res.getString(R.string.sync_label)
            override val summary = res.getString(R.string.sync_summary)
            override suspend fun run(ctx2: TaskContext): TaskResult {
                ctx2.progress("Counting…")
                val count = ctx.history.recent(1000).map { it.track.id }.distinct().size
                return TaskResult(ok = true, message = "$count songs in your history")
            }
        })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(ctx: PluginContext) {
    Scaffold(topBar = { TopAppBar(title = { Text(pluginString(R.string.screen_title)) }) }) { padding ->
        PlayedCount(ctx, Modifier.padding(padding).padding(16.dp))
    }
}

@Composable
private fun PlayedCount(ctx: PluginContext, modifier: Modifier = Modifier) {
    val loader = rememberLoader("example.count") { ctx.history.recent(1000).map { it.track.id }.distinct().size }
    Loaded(loader) { count ->
        Text(pluginString(R.string.liked_count, count), modifier = modifier)
    }
}
