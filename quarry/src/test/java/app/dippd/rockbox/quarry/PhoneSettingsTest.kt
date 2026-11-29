package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.DiscoverSourceOut
import app.dippd.rockbox.quarry.api.FeaturesOut
import app.dippd.rockbox.quarry.api.ProviderOut
import app.dippd.rockbox.sdk.PluginSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSettingsTest {
    private class MemorySettings : PluginSettings {
        val values = mutableMapOf<String, String>()
        override fun string(key: String): String? = values[key]
        override fun putString(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
        override val changes: Flow<String> = emptyFlow()
    }

    @Test
    fun everythingIsOnUntilThisPhoneTurnsItOff() {
        val phone = PhoneSettings(MemorySettings())
        PhoneFeature.entries.forEach { assertTrue(phone.isOn(it)) }
        assertTrue(phone.usesSource("youtube"))
        assertTrue(phone.off.value.isEmpty())
    }

    @Test
    fun choicesAreSavedOnThePhone() {
        val store = MemorySettings()
        PhoneSettings(store).apply {
            set(PhoneFeature.FIXES, false)
            setSource("soundcloud", false)
            setSource("youtube", false)
        }
        val again = PhoneSettings(store)
        assertFalse(again.isOn(PhoneFeature.FIXES))
        assertTrue(again.isOn(PhoneFeature.UPLOADS))
        assertEquals(setOf(PhoneFeature.FIXES), again.off.value)
        assertEquals(setOf("soundcloud", "youtube"), again.sourcesOff.value)
        assertEquals("soundcloud,youtube", store.values[PhoneSettings.SOURCES_OFF])
    }

    @Test
    fun turningAProviderBackOnForgetsIt() {
        val store = MemorySettings()
        val phone = PhoneSettings(store)
        phone.setSource("youtube", false)
        phone.setSource("youtube", true)
        assertTrue(phone.usesSource("youtube"))
        assertEquals("", store.values[PhoneSettings.SOURCES_OFF])
        assertTrue(PhoneSettings(store).sourcesOff.value.isEmpty())
        phone.set(PhoneFeature.LYRICS, false)
        phone.set(PhoneFeature.LYRICS, true)
        assertTrue(phone.isOn(PhoneFeature.LYRICS))
    }

    @Test
    fun theServerStillDecidesWhatIsAllowed() {
        val server = FeaturesOut(fixesEnabled = false, uploadsEnabled = true, lyricsFetch = true, discoveryEnabled = false)
        assertFalse(PhoneFeature.FIXES.onServer(server))
        assertTrue(PhoneFeature.UPLOADS.onServer(server))
        assertTrue(PhoneFeature.LYRICS.onServer(server))
        assertFalse(PhoneFeature.DISCOVERY.onServer(server))
        assertTrue(PhoneFeature.TOGETHER.onServer(server))
        assertFalse(PhoneFeature.LYRICS.onServer(null))
        assertTrue(PhoneFeature.FIXES.onServer(null))
    }

    @Test
    fun searchAndDiscoveryChoicesFromOlderVersionsBecomeOneList() {
        val store = MemorySettings()
        store.values["phone.search.off"] = "soundcloud,youtube"
        store.values["discovery.off"] = "youtube_music"
        val phone = PhoneSettings(store)
        assertEquals(setOf("soundcloud", "youtube", "youtube_music"), phone.sourcesOff.value)
        assertEquals("soundcloud,youtube,youtube_music", store.values[PhoneSettings.SOURCES_OFF])
        assertNull(store.values["phone.search.off"])
        assertNull(store.values["discovery.off"])
        store.values["discovery.off"] = "ignored"
        assertEquals(setOf("soundcloud", "youtube", "youtube_music"), PhoneSettings(store).sourcesOff.value)
    }

    @Test
    fun oneSwitchPerSourceSaysWhatItIsUsedFor() {
        val providers = listOf(
            ProviderOut(id = "youtube_music", name = "YouTube Music", contacts = "music.youtube.com"),
            ProviderOut(id = "soundcloud", name = "SoundCloud", contacts = "soundcloud.com"),
            ProviderOut(id = "archive", name = "Internet Archive"),
        )
        val discovery = listOf(
            DiscoverSourceOut("youtube_music", "YouTube Music", listOf("similar", "charts", "releases")),
            DiscoverSourceOut("soundcloud", "SoundCloud", listOf("similar")),
        )
        val sources = phoneSources(providers, discovery)
        assertEquals(listOf("youtube_music", "soundcloud", "archive"), sources.map { it.id })
        assertEquals("Search, recommended and similar songs, popular now, new releases. Sends to music.youtube.com", sources[0].summary)
        assertEquals("Search, recommended and similar songs. Sends to soundcloud.com", sources[1].summary)
        assertEquals("Search", sources[2].summary)
        assertEquals(listOf("Recommended and similar songs"), phoneSources(null, discovery.drop(1)).map { it.summary })
        assertTrue(phoneSources(null, null).isEmpty())
    }

    @Test
    fun chipsNarrowDiscoveryButNeverBringBackASourceTurnedOff() {
        val store = MemorySettings()
        val phone = PhoneSettings(store)
        phone.setSource("soundcloud", false)
        phone.setChip("youtube", false)
        assertFalse(phone.discoveryUses("soundcloud"))
        assertFalse(phone.discoveryUses("youtube"))
        assertTrue(phone.discoveryUses("youtube_music"))
        assertTrue(phone.usesSource("youtube"))
        phone.setChip("soundcloud", true)
        assertFalse(phone.discoveryUses("soundcloud"))
        val again = PhoneSettings(store)
        assertEquals(setOf("youtube"), again.chipsOff.value)
        assertEquals(setOf("soundcloud"), again.sourcesOff.value)
    }
}
