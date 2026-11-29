package app.dippd.music.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.dippd.music.data.AppJson
import app.dippd.music.library.ListView
import app.dippd.music.library.SongSort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable

private val Context.prefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "prefs")

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
enum class ReplayGainMode { OFF, TRACK, ALBUM }

@Serializable
data class Prefs(

    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val pureBlack: Boolean = false,
    val animations: Boolean = true,

    val crossfadeSeconds: Int = 0,
    val replayGain: ReplayGainMode = ReplayGainMode.OFF,
    val replayGainPreampDb: Float = 0f,
    val skipSilence: Boolean = false,
    val wifiBitrate: Int = 0,
    val mobileBitrate: Int = 0,
    val transcodeFormat: String = "opus",
    val streamCacheMb: Int = 1024,
    val resumeQueue: Boolean = true,
    val scrobble: Boolean = true,
    val listeningExcluded: Set<String> = emptySet(),

    val downloadBitrate: Int = 0,
    val downloadOnWifiOnly: Boolean = true,
    val offlineMode: Boolean = false,

    val showFixes: Boolean = true,
    val showOnlineSearch: Boolean = true,
    val equalizerEnabled: Boolean = false,
    val equalizerPreset: Int = -1,
    val equalizerBands: List<Int> = emptyList(),
    val bassBoost: Int = 0,

    val songSort: SongSort = SongSort.TITLE,
    val songSortReversed: Boolean = false,
    val playlistViews: Map<String, ListView> = emptyMap(),
)

class UserPrefs(private val context: Context, scope: CoroutineScope) {
    val prefs: StateFlow<Prefs> = context.prefsDataStore.data
        .map { p -> p[KEY]?.let { runCatching { AppJson.decodeFromString(Prefs.serializer(), it) }.getOrNull() } ?: Prefs() }
        .stateIn(scope, SharingStarted.Eagerly, Prefs())

    val current: Prefs get() = prefs.value

    suspend fun update(transform: (Prefs) -> Prefs) {
        context.prefsDataStore.edit { p ->
            val old = p[KEY]?.let { runCatching { AppJson.decodeFromString(Prefs.serializer(), it) }.getOrNull() } ?: Prefs()
            p[KEY] = AppJson.encodeToString(Prefs.serializer(), transform(old))
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("prefs_json")
    }
}
