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
}
