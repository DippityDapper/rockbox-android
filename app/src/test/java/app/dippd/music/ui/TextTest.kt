package app.dippd.music.ui

import app.dippd.music.ui.common.plural
import app.dippd.music.ui.common.shortMessage
import app.dippd.music.ui.common.withoutName
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class TextTest {
    @Test
    fun pluralsUseOneOnlyForOne() {
        assertEquals("0 songs", plural(0, "song"))
        assertEquals("1 song", plural(1, "song"))
        assertEquals("2 songs", plural(2, "song"))
        assertEquals("1 crash", plural(1, "crash", "crashes"))
        assertEquals("3 crashes", plural(3, "crash", "crashes"))
        assertEquals("1 download", plural(1, "download"))
    }

    @Test
    fun shortMessagesHideNetworkDetails() {
        assertEquals("Can't reach the server. Check your connection.", IOException("timeout").shortMessage("Couldn't rate it"))
        assertEquals("Songs from another library can only go in playlists on this phone.", IllegalArgumentException("Songs from another library can only go in playlists on this phone.").shortMessage("Couldn't add it"))
        assertEquals("Couldn't add it", IllegalStateException("  ").shortMessage("Couldn't add it"))
        assertEquals("Couldn't add it", RuntimeException().shortMessage("Couldn't add it"))
        assertEquals("Couldn't add it", IllegalStateException("java.lang.IllegalStateException: Expected BEGIN_OBJECT").shortMessage("Couldn't add it"))
        assertEquals("Couldn't add it", NullPointerException("x").shortMessage("Couldn't add it"))
    }

    @Test
    fun summariesDropTheName() {
        assertEquals("tester", withoutName("tester · 127.0.0.1:4533", "127.0.0.1:4533"))
        assertEquals("tester · 127.0.0.1:8600", withoutName("tester · 127.0.0.1:8600", "Quarry"))
        assertEquals("", withoutName("music.example", "music.example"))
    }
}
