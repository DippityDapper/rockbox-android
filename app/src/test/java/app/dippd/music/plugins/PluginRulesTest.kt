package app.dippd.music.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginRulesTest {
    @Test
    fun `same major and older or equal minor loads`() {
        assertEquals(PluginRules.VersionCheck.Ok, PluginRules.checkVersion(1, 0, 1, 0))
        assertEquals(PluginRules.VersionCheck.Ok, PluginRules.checkVersion(1, 2, 1, 5))
    }

    @Test
    fun `newer minor, other majors and missing versions are refused`() {
        assertTrue(PluginRules.checkVersion(1, 6, 1, 5) is PluginRules.VersionCheck.Problem)
        assertTrue(PluginRules.checkVersion(2, 0, 1, 5) is PluginRules.VersionCheck.Problem)
        assertTrue(PluginRules.checkVersion(0, 9, 1, 5) is PluginRules.VersionCheck.Problem)
        assertTrue(PluginRules.checkVersion(-1, -1, 1, 5) is PluginRules.VersionCheck.Problem)
    }

    @Test
    fun `trust needs the host key or a trusted key`() {
        assertTrue(PluginRules.isTrusted("AA", "AA", null))
        assertTrue(PluginRules.isTrusted("BB", "AA", "BB"))
        assertFalse(PluginRules.isTrusted("CC", "AA", "BB"))
        assertFalse(PluginRules.isTrusted(null, "AA", null))
    }

    @Test
    fun `shared and internal class names`() {
        assertTrue(PluginClassLoader.isShared("androidx.compose.runtime.Composer"))
        assertTrue(PluginClassLoader.isShared("app.dippd.rockbox.sdk.Plugin"))
        assertTrue(PluginClassLoader.isShared("kotlin.Unit"))
        assertFalse(PluginClassLoader.isShared("app.dippd.rockbox.hello.HelloPlugin"))
        assertTrue(PluginClassLoader.isHostInternal("app.dippd.music.AppContainer"))
        assertFalse(PluginClassLoader.isHostInternal("app.dippd.musicplugin.X"))
    }

    @Test
    fun `missing requirements drop everything that depends on them`() {
        val loaded = mapOf(
            "quarry" to setOf("navidrome"),
            "quarry-downloads" to setOf("quarry"),
            "quarry-social" to setOf("quarry", "quarry-downloads"),
            "mixes" to emptySet(),
        )
        val unmet = PluginRules.unmetRequirements(loaded)
        assertEquals(setOf("quarry", "quarry-downloads", "quarry-social"), unmet.keys)
        assertEquals(listOf("navidrome"), unmet["quarry"])
        assertEquals(listOf("quarry"), unmet["quarry-downloads"])
        assertEquals(listOf("quarry", "quarry-downloads"), unmet["quarry-social"])
    }

    @Test
    fun `nothing is dropped when every requirement is loaded`() {
        val loaded = mapOf("navidrome" to emptySet(), "quarry" to setOf("navidrome"), "quarry-downloads" to setOf("quarry"))
        assertTrue(PluginRules.unmetRequirements(loaded).isEmpty())
    }

    @Test
    fun `waiting plugins come back once their requirements are on`() {
        val waiting = mapOf("quarry" to setOf("navidrome"), "quarry-downloads" to setOf("quarry"))
        assertEquals(setOf("quarry"), PluginRules.readyToReturn(waiting, setOf("navidrome", "mixes")))
        assertEquals(setOf("quarry", "quarry-downloads"), PluginRules.readyToReturn(waiting, setOf("navidrome", "quarry")))
        assertTrue(PluginRules.readyToReturn(waiting, setOf("mixes")).isEmpty())
    }

    @Test
    fun `needs text names the plugins`() {
        assertEquals("Needs the Navidrome plugin.", PluginRules.needsText(listOf("Navidrome")))
        assertEquals("Needs the Navidrome and Quarry plugins.", PluginRules.needsText(listOf("Navidrome", "Quarry")))
        assertEquals("Needs the A, B and C plugins.", PluginRules.needsText(listOf("A", "B", "C")))
    }
}
