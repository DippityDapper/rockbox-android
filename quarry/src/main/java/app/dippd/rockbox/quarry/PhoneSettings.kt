package app.dippd.rockbox.quarry

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.api.DiscoverSourceOut
import app.dippd.rockbox.quarry.api.FeaturesOut
import app.dippd.rockbox.quarry.api.ProviderOut
import app.dippd.rockbox.sdk.PluginSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PhoneFeature(val key: String, val title: String, val summary: String) {
    UPLOADS("phone.uploads", "Uploads", "Upload songs from this phone to your server"),
    FIXES("phone.fixes", "Fixes", "Suggest fixes in song menus, the fixes inbox and fixes found after downloads"),
    LYRICS("phone.lyrics", "Lyrics from LRCLIB", "Look up lyrics for songs that have none"),
    DISCOVERY("phone.discovery", "Discovery", "From the web on Home, recommended songs and similar songs online"),
    TOGETHER("phone.together", "Listen together", "Rooms where friends hear what you play"),
    ;

    fun onServer(features: FeaturesOut?): Boolean = when (this) {
        UPLOADS -> features?.uploadsEnabled != false
        FIXES -> features?.fixesEnabled != false
        LYRICS -> features?.lyricsFetch == true
        DISCOVERY -> features?.discoveryEnabled == true
        TOGETHER -> true
    }
}

class PhoneSettings(private val settings: PluginSettings) {
    private val _off = MutableStateFlow(readOff())
    val off: StateFlow<Set<PhoneFeature>> = _off.asStateFlow()

    private val _sourcesOff = MutableStateFlow(readSourcesOff())
    val sourcesOff: StateFlow<Set<String>> = _sourcesOff.asStateFlow()

    private val _chipsOff = MutableStateFlow(parse(settings.string(CHIPS_OFF)))
    val chipsOff: StateFlow<Set<String>> = _chipsOff.asStateFlow()

    fun isOn(feature: PhoneFeature): Boolean = feature !in _off.value

    fun set(feature: PhoneFeature, on: Boolean) {
        settings.putBoolean(feature.key, on)
        _off.value = readOff()
    }

    fun usesSource(id: String): Boolean = id !in _sourcesOff.value

    fun setSource(id: String, on: Boolean) {
        val next = if (on) _sourcesOff.value - id else _sourcesOff.value + id
        settings.putString(SOURCES_OFF, next.sorted().joinToString(","))
        _sourcesOff.value = next
    }

    fun discoveryUses(id: String): Boolean = id !in _sourcesOff.value && id !in _chipsOff.value

    fun setChip(id: String, on: Boolean) {
        val next = if (on) _chipsOff.value - id else _chipsOff.value + id
        settings.putString(CHIPS_OFF, next.sorted().joinToString(","))
        _chipsOff.value = next
    }

    private fun readOff(): Set<PhoneFeature> = PhoneFeature.entries.filter { !settings.boolean(it.key, default = true) }.toSet()

    private fun readSourcesOff(): Set<String> {
        settings.string(SOURCES_OFF)?.let { return parse(it) }
        val merged = LEGACY_SOURCE_KEYS.flatMap { parse(settings.string(it)) }.toSet()
        settings.putString(SOURCES_OFF, merged.sorted().joinToString(","))
        LEGACY_SOURCE_KEYS.forEach { settings.putString(it, null) }
        return merged
    }

    companion object {
        const val SOURCES_OFF = "phone.sources.off"
        const val CHIPS_OFF = "phone.discovery.chips.off"
        val LEGACY_SOURCE_KEYS = listOf("phone.search.off", "discovery.off")

        private fun parse(value: String?): Set<String> = value.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }
}

fun QuarryCore.enabled(feature: PhoneFeature): Boolean = feature.onServer(features.value) && phone.isOn(feature)

@Composable
fun QuarryCore.rememberEnabled(feature: PhoneFeature): Boolean {
    val server by features.collectAsStateWithLifecycle()
    val off by phone.off.collectAsStateWithLifecycle()
    return feature.onServer(server) && feature !in off
}

data class PhoneSource(val id: String, val name: String, val summary: String?)

fun phoneSources(providers: List<ProviderOut>?, discovery: List<DiscoverSourceOut>?): List<PhoneSource> {
    val ids = (providers.orEmpty().map { it.id } + discovery.orEmpty().map { it.id }).distinct()
    return ids.map { id ->
        val provider = providers?.firstOrNull { it.id == id }
        val source = discovery?.firstOrNull { it.id == id }
        val uses = listOfNotNull(if (provider != null) "search" else null) + source?.discovers.orEmpty().mapNotNull {
            when (it) {
                "similar" -> "recommended and similar songs"
                "charts" -> "popular now"
                "releases" -> "new releases"
                else -> null
            }
        }
        val summary = listOfNotNull(
            uses.joinToString(", ").replaceFirstChar { it.uppercase() }.ifBlank { null },
            provider?.contacts?.ifBlank { null }?.let { "Sends to $it" },
        ).joinToString(". ").ifBlank { null }
        PhoneSource(id, provider?.name ?: source?.name ?: id, summary)
    }
}
