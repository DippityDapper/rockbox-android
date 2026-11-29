package app.dippd.rockbox.quarry

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dippd.rockbox.quarry.api.FeaturesOut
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

    private val _searchOff = MutableStateFlow(readSearchOff())
    val searchOff: StateFlow<Set<String>> = _searchOff.asStateFlow()

    fun isOn(feature: PhoneFeature): Boolean = feature !in _off.value

    fun set(feature: PhoneFeature, on: Boolean) {
        settings.putBoolean(feature.key, on)
        _off.value = readOff()
    }

    fun usesProvider(id: String): Boolean = id !in _searchOff.value

    fun setProvider(id: String, on: Boolean) {
        val next = if (on) _searchOff.value - id else _searchOff.value + id
        settings.putString(SEARCH_OFF, next.sorted().joinToString(",").ifEmpty { null })
        _searchOff.value = next
    }

    private fun readOff(): Set<PhoneFeature> = PhoneFeature.entries.filter { !settings.boolean(it.key, default = true) }.toSet()

    private fun readSearchOff(): Set<String> = settings.string(SEARCH_OFF).orEmpty().split(",").filter { it.isNotBlank() }.toSet()

    companion object {
        const val SEARCH_OFF = "phone.search.off"
    }
}

fun QuarryCore.enabled(feature: PhoneFeature): Boolean = feature.onServer(features.value) && phone.isOn(feature)

@Composable
fun QuarryCore.rememberEnabled(feature: PhoneFeature): Boolean {
    val server by features.collectAsStateWithLifecycle()
    val off by phone.off.collectAsStateWithLifecycle()
    return feature.onServer(server) && feature !in off
}
