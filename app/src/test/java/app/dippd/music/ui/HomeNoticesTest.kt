package app.dippd.music.ui

import app.dippd.music.plugins.PluginEntry
import app.dippd.music.plugins.PluginStatus
import app.dippd.music.ui.home.ConnectionTypeInfo
import app.dippd.music.ui.home.HomeNotices
import app.dippd.music.ui.home.NoticeTarget
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.Notice
import app.dippd.rockbox.sdk.NoticeAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeNoticesTest {
    private fun entry(id: String, name: String, status: PluginStatus = PluginStatus.ON, requires: Set<String> = emptySet(), pkg: String? = null) =
        PluginEntry(
            key = pkg?.let { "pkg:$it" } ?: "builtin:$id",
            packageName = pkg,
            pluginId = id,
            name = name,
            summary = "",
            version = "1.0",
            builtIn = pkg == null,
            fingerprint = null,
            status = status,
            requires = requires,
        )

    private val navidrome = entry("navidrome", "Navidrome")
    private val quarry = entry("quarry", "Quarry", requires = setOf("navidrome"), pkg = "app.dippd.rockbox.quarry")
    private val types = listOf(ConnectionTypeInfo("navidrome", "navidrome"), ConnectionTypeInfo("quarry", "quarry"))
    private val nd = Connection("c1", "navidrome", "navidrome", "Home server")
    private val q = Connection("c2", "quarry", "quarry", "Quarry", linkedTo = "c1")

    private fun compute(
        entries: List<PluginEntry> = listOf(navidrome, quarry),
        connections: List<Connection> = listOf(nd, q),
        active: Connection? = nd,
        signInNeeded: Set<String> = emptySet(),
        fromPlugins: List<Pair<String, Notice>> = emptyList(),
        welcome: Boolean = false,
    ) = HomeNotices.compute(entries, types, connections, active, signInNeeded, fromPlugins, safeMode = false, welcome = welcome)

    @Test
    fun `nothing to say when everything is signed in`() {
        assertEquals(emptyList<Any>(), compute())
    }

    @Test
    fun `a plugin that is on without a sign-in says so`() {
        val notices = compute(connections = listOf(nd))
        assertEquals(1, notices.size)
        assertEquals("Quarry is on but not signed in.", notices[0].text)
        assertEquals(NoticeTarget.Dismiss("not-signed-in-quarry"), notices[0].buttons[0].target)
        assertEquals(NoticeTarget.Setup("quarry"), notices[0].buttons[1].target)
    }

    @Test
    fun `the welcome card replaces sign-in reminders`() {
        assertEquals(emptyList<Any>(), compute(connections = emptyList(), active = null, welcome = true))
    }

    @Test
    fun `a rejected sign-in comes first and opens that connection's setup`() {
        val notices = compute(connections = listOf(nd), signInNeeded = setOf("c1"))
        assertEquals("signin-c1", notices[0].id)
        assertTrue(notices[0].urgent)
        assertEquals(NoticeTarget.Setup("navidrome", "c1"), notices[0].buttons.single().target)
    }

    @Test
    fun `turning off the active server's plugin is called out`() {
        val notices = compute(entries = listOf(navidrome.copy(status = PluginStatus.OFF), quarry.copy(status = PluginStatus.MISSING_REQUIREMENT)))
        assertEquals(listOf("Navidrome is off, so Home server can't play."), notices.map { it.text })
    }

    @Test
    fun `plugins waiting on a chain are grouped under the plugin that is off`() {
        val downloads = entry("quarry-downloads", "Quarry downloads", PluginStatus.MISSING_REQUIREMENT, setOf("quarry"), "app.dippd.rockbox.quarry")
        val tools = entry("quarry-tools", "Quarry library tools", PluginStatus.MISSING_REQUIREMENT, setOf("quarry"), "app.dippd.rockbox.quarry")
        val notices = compute(
            entries = listOf(navidrome.copy(status = PluginStatus.OFF), quarry.copy(status = PluginStatus.MISSING_REQUIREMENT), downloads, tools),
            active = null,
        )
        assertEquals(1, notices.size)
        assertEquals("Quarry and 2 more need Navidrome, which is off.", notices[0].text)
    }

    @Test
    fun `plugin notices keep their action`() {
        val notices = compute(fromPlugins = listOf("quarry" to Notice("expired", "Quarry sign-in expired.", NoticeAction.SignIn("c2", "Sign in again"), urgent = true)))
        assertEquals("plugin-quarry-expired", notices[0].id)
        assertEquals(NoticeTarget.Setup("quarry", "c2"), notices[0].buttons.single().target)
    }

    @Test
    fun `untrusted packages get one notice each`() {
        val a = entry("quarry", "Quarry", PluginStatus.UNTRUSTED, pkg = "p")
        val b = entry("quarry-downloads", "Quarry downloads", PluginStatus.UNTRUSTED, pkg = "p")
        val notices = compute(entries = listOf(navidrome, a, b), connections = listOf(nd))
        assertEquals(listOf("Quarry is installed. Review it to turn it on."), notices.map { it.text })
        assertEquals(NoticeTarget.Dismiss("untrusted-p"), notices[0].buttons[0].target)
        val hidden = HomeNotices.compute(listOf(navidrome, a, b), types, listOf(nd), nd, emptySet(), emptyList(), safeMode = false, welcome = false, dismissed = setOf("untrusted-p"))
        assertEquals(emptyList<Any>(), hidden)
    }

    @Test
    fun `plugin reminders can be put off`() {
        val reminder = Notice("history-c1", "Sign in to Home server again.", NoticeAction.SignIn("c1"))
        val notices = compute(fromPlugins = listOf("navidrome" to reminder))
        assertEquals(listOf(NoticeTarget.Dismiss("plugin-navidrome-history-c1"), NoticeTarget.Setup("navidrome", "c1")), notices.single().buttons.map { it.target })
        val hidden = HomeNotices.compute(listOf(navidrome, quarry), types, listOf(nd, q), nd, emptySet(), listOf("navidrome" to reminder), safeMode = false, welcome = false, dismissed = setOf("plugin-navidrome-history-c1"))
        assertEquals(emptyList<Any>(), hidden)
    }
}
