package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.FeaturesOut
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
        assertTrue(phone.usesProvider("youtube"))
        assertTrue(phone.off.value.isEmpty())
    }

    @Test
    fun choicesAreSavedOnThePhone() {
        val store = MemorySettings()
        PhoneSettings(store).apply {
            set(PhoneFeature.FIXES, false)
            setProvider("soundcloud", false)
            setProvider("youtube", false)
        }
        val again = PhoneSettings(store)
        assertFalse(again.isOn(PhoneFeature.FIXES))
        assertTrue(again.isOn(PhoneFeature.UPLOADS))
        assertEquals(setOf(PhoneFeature.FIXES), again.off.value)
        assertEquals(setOf("soundcloud", "youtube"), again.searchOff.value)
        assertEquals("soundcloud,youtube", store.values[PhoneSettings.SEARCH_OFF])
    }

    @Test
    fun turningAProviderBackOnForgetsIt() {
        val store = MemorySettings()
        val phone = PhoneSettings(store)
        phone.setProvider("youtube", false)
        phone.setProvider("youtube", true)
        assertTrue(phone.usesProvider("youtube"))
        assertNull(store.values[PhoneSettings.SEARCH_OFF])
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
}
