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
}
