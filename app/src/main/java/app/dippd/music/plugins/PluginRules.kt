package app.dippd.music.plugins

object PluginRules {
    sealed interface VersionCheck {
        data object Ok : VersionCheck
        data class Problem(val message: String) : VersionCheck
    }

    fun checkVersion(pluginMajor: Int, pluginMinor: Int, hostMajor: Int, hostMinor: Int): VersionCheck = when {
        pluginMajor < 0 || pluginMinor < 0 -> VersionCheck.Problem("It doesn't say which plugin SDK it was built for.")
        pluginMajor > hostMajor -> VersionCheck.Problem("Needs a newer Rockbox (plugin SDK $pluginMajor.$pluginMinor; this Rockbox has $hostMajor.$hostMinor).")
        pluginMajor < hostMajor -> VersionCheck.Problem("Built for an older Rockbox (plugin SDK $pluginMajor.$pluginMinor). Ask its developer for an update.")
        pluginMinor > hostMinor -> VersionCheck.Problem("Needs a newer Rockbox (plugin SDK $pluginMajor.$pluginMinor; this Rockbox has $hostMajor.$hostMinor).")
        else -> VersionCheck.Ok
    }

    fun isTrusted(fingerprint: String?, hostFingerprint: String?, trustedFingerprint: String?): Boolean =
        fingerprint != null && (fingerprint == hostFingerprint || fingerprint == trustedFingerprint)

    fun unmetRequirements(loaded: Map<String, Set<String>>): Map<String, List<String>> {
        val active = loaded.keys.toMutableSet()
        val dropped = mutableListOf<String>()
        while (true) {
            val missing = active.filter { id -> loaded[id].orEmpty().any { it !in active } }
            if (missing.isEmpty()) break
            dropped += missing
            active.removeAll(missing.toSet())
        }
        return dropped.associateWith { id -> loaded[id].orEmpty().filter { it !in active } }
    }

    fun readyToReturn(waiting: Map<String, Set<String>>, active: Set<String>): Set<String> =
        waiting.filterValues { needs -> needs.all { it in active } }.keys

    fun needsText(names: List<String>): String = when (names.size) {
        0 -> "Needs another plugin."
        1 -> "Needs the ${names[0]} plugin."
        else -> "Needs the ${names.dropLast(1).joinToString(", ")} and ${names.last()} plugins."
    }
}
