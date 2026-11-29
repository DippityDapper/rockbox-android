package app.dippd.music.plugins

import android.content.Context
import androidx.core.content.edit

class PluginStore(context: Context) {
    private val prefs = context.getSharedPreferences("plugins", Context.MODE_PRIVATE)

    fun trustedFingerprint(packageName: String): String? = prefs.getString("trusted.$packageName", null)

    fun trust(packageName: String, fingerprint: String) = prefs.edit(commit = true) { putString("trusted.$packageName", fingerprint) }

    fun untrust(packageName: String) = prefs.edit(commit = true) { remove("trusted.$packageName") }

    fun isDisabled(pluginId: String): Boolean = pluginId in (prefs.getStringSet("disabled", emptySet()) ?: emptySet())

    fun setDisabled(pluginId: String, disabled: Boolean) {
        val current = prefs.getStringSet("disabled", emptySet()).orEmpty().toMutableSet()
        if (disabled) current += pluginId else current -= pluginId
        prefs.edit(commit = true) { putStringSet("disabled", current) }
    }

    fun isCrashDisabled(pluginId: String): Boolean = pluginId in (prefs.getStringSet("crash_disabled", emptySet()) ?: emptySet())

    fun crashCount(pluginId: String): Int = crashes(pluginId).size

    fun recordCrash(pluginId: String, now: Long = System.currentTimeMillis()) {
        val recent = (crashes(pluginId) + now).filter { now - it < CRASH_WINDOW_MS }
        prefs.edit(commit = true) {
            putString("crashes.$pluginId", recent.joinToString(","))
            if (recent.size >= CRASH_LIMIT) {
                putStringSet("crash_disabled", prefs.getStringSet("crash_disabled", emptySet()).orEmpty() + pluginId)
                putString("last_crash_disabled", pluginId)
            }
        }
    }

    fun clearCrashes(pluginId: String) = prefs.edit(commit = true) {
        remove("crashes.$pluginId")
        putStringSet("crash_disabled", prefs.getStringSet("crash_disabled", emptySet()).orEmpty() - pluginId)
    }

    fun takeCrashDisabledNotice(): String? {
        val id = prefs.getString("last_crash_disabled", null) ?: return null
        prefs.edit(commit = true) { remove("last_crash_disabled") }
        return id
    }

    fun markLoading(pluginId: String) = prefs.edit(commit = true) { putString("loading", pluginId) }

    fun clearLoading() = prefs.edit(commit = true) { remove("loading") }

    fun leftoverLoading(): String? = prefs.getString("loading", null)

    fun recordEarlyCrash() = prefs.edit(commit = true) { putInt("early_crashes", prefs.getInt("early_crashes", 0) + 1) }

    fun takeSafeModeRequest(): Boolean {
        val safe = prefs.getBoolean("safe_mode_next", false) || prefs.getInt("early_crashes", 0) >= CRASH_LIMIT
        prefs.edit(commit = true) {
            remove("safe_mode_next")
            if (safe) remove("early_crashes")
        }
        return safe
    }

    fun clearEarlyCrashes() = prefs.edit(commit = true) { remove("early_crashes") }

    fun requestSafeMode() = prefs.edit(commit = true) { putBoolean("safe_mode_next", true) }

    private fun crashes(pluginId: String): List<Long> =
        prefs.getString("crashes.$pluginId", null)?.split(",")?.mapNotNull { it.toLongOrNull() }.orEmpty()

    companion object {
        const val CRASH_LIMIT = 2
        const val CRASH_WINDOW_MS = 24 * 60 * 60 * 1000L
    }
}
