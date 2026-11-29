package app.dippd.rockbox.sdk

object RockboxSdk {
    const val PLUGIN_ACTION = "app.dippd.rockbox.PLUGIN"
    const val META_ENTRY = "rockbox.entry"
    const val META_SDK_MAJOR = "rockbox.sdk.major"
    const val META_SDK_MINOR = "rockbox.sdk.minor"
    val major: Int get() = BuildConfig.SDK_MAJOR
    val minor: Int get() = BuildConfig.SDK_MINOR
    val version: String get() = "$major.$minor"
}

data class PluginInfo(
    val id: String,
    val name: String,
    val summary: String,
    val version: String = "",
    val requires: Set<String> = emptySet(),
    val usesNetwork: Boolean = false,
    val outsideServices: List<String> = emptyList(),
)

interface Plugin {
    val info: PluginInfo
    fun onCreate(ctx: PluginContext, registry: Registry)
    fun onDestroy() {}
}

interface PluginBundle {
    fun plugins(): List<Plugin>
}
