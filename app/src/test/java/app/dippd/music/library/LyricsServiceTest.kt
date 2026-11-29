package app.dippd.music.library

import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Lrc
import app.dippd.rockbox.sdk.LyricLine
import app.dippd.rockbox.sdk.Lyrics
import app.dippd.rockbox.sdk.LyricsProvider
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LyricsServiceTest {
    private val track = Track(ItemId(Kind.TRACK, "navidrome", "c", "s1"), "Comics")

    private class Provider(override val id: String, override val priority: Int, val answer: () -> Lyrics?) : LyricsProvider {
        var calls = 0
        override val label = id
        override suspend fun lyrics(track: Track): Lyrics? {
            calls++
            return answer()
        }
    }

    private fun service(vararg providers: LyricsProvider, offline: Boolean = false, onDevice: List<LyricsProvider> = emptyList()) =
        LyricsService(android.app.Application(), { providers.toList() }, { false }, { offline }, onDevice)

    @Test
    fun `providers are asked in priority order`() = runTest {
        val low = Provider("low", 50) { Lyrics(lines = listOf(LyricLine(null, "B"))) }
        val high = Provider("high", 10) { Lyrics(lines = listOf(LyricLine(null, "A"))) }
        val r = service(low, high).get(track)
        assertEquals("A", (r as LyricsService.Result.Found).lyrics.lines.single().value)
        assertEquals("high", r.source)
        assertEquals(0, low.calls)
    }

    @Test
    fun `an empty answer falls through to the next provider`() = runTest {
        val empty = Provider("empty", 10) { Lyrics(lines = listOf(LyricLine(null, " "))) }
        val real = Provider("real", 20) { Lyrics(lines = listOf(LyricLine(null, "Hi"))) }
        assertTrue(service(empty, real).get(track) is LyricsService.Result.Found)
    }

    @Test
    fun `nothing found anywhere is none`() = runTest {
        assertEquals(LyricsService.Result.None, service(Provider("a", 1) { null }).get(track))
    }

    @Test
    fun `a dropped connection is not remembered as none`() = runTest {
        var fail = true
        val p = Provider("net", 1) { if (fail) throw IOException("offline") else Lyrics(lines = listOf(LyricLine(null, "Back"))) }
        val s = service(p)
        assertEquals(LyricsService.Result.None, s.get(track))
        fail = false
        assertTrue(s.get(track) is LyricsService.Result.Found)
    }

    @Test
    fun `offline, providers aren't asked`() = runTest {
        val p = Provider("a", 1) { Lyrics(lines = listOf(LyricLine(null, "x"))) }
        assertEquals(LyricsService.Result.None, service(p, offline = true).get(track))
        assertEquals(0, p.calls)
    }

    @Test
    fun `lyrics in the file work offline and come first online`() = runTest {
        val file = Provider("file", 0) { Lyrics(lines = listOf(LyricLine(null, "From the file"))) }
        val net = Provider("net", 10) { Lyrics(lines = listOf(LyricLine(null, "From the net"))) }
        val off = service(net, offline = true, onDevice = listOf(file)).get(track)
        assertEquals("From the file", (off as LyricsService.Result.Found).lyrics.lines.single().value)
        assertEquals(0, net.calls)
        val on = service(net, onDevice = listOf(file)).get(track)
        assertEquals("file", (on as LyricsService.Result.Found).source)
    }

    @Test
    fun `lrc text parses into synced lines`() {
        val l = Lrc.parse("[00:01.50] Hello\n[01:02.3]World")
        assertTrue(l.synced)
        assertEquals(listOf(1500L, 62300L), l.lines.map { it.start })
        assertEquals("World", l.lines[1].value)
        assertEquals(false, Lrc.parse("plain\ntext").synced)
    }
}
