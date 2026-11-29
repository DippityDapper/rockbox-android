package app.dippd.music.plugins

import app.dippd.rockbox.mixes.MixesPlugin
import app.dippd.rockbox.navidrome.NavidromePlugin
import app.dippd.rockbox.sdk.Plugin

object BuiltInPlugins {
    fun all(): List<Plugin> = listOf(NavidromePlugin(), MixesPlugin())
}
