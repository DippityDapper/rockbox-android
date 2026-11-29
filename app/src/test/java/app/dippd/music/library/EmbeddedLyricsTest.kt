package app.dippd.music.library

import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.CommentFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmbeddedLyricsTest {
    private fun uslt(encoding: Int, descriptor: ByteArray, text: ByteArray): ByteArray =
        byteArrayOf(encoding.toByte(), 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte()) + descriptor + text

    @Test
    fun `id3 lyrics in latin-1 and utf-8`() {
        val latin = uslt(0, byteArrayOf(0), "Café song".toByteArray(Charsets.ISO_8859_1))
        assertEquals("Café song", EmbeddedLyricsText.uslt(latin))
        val utf8 = uslt(3, "desc".toByteArray() + 0, "[00:01.00]Hello\n[00:02.00]World".toByteArray())
        assertEquals("[00:01.00]Hello\n[00:02.00]World", EmbeddedLyricsText.uslt(utf8))
    }

    @Test
    fun `id3 lyrics in utf-16 with a byte order mark`() {
        val descriptor = "d".toByteArray(Charsets.UTF_16) + byteArrayOf(0, 0)
        val text = "Line one\nLine two".toByteArray(Charsets.UTF_16)
        assertEquals("Line one\nLine two", EmbeddedLyricsText.uslt(uslt(1, descriptor, text)))
    }

    @Test
    fun `empty or broken frames give nothing`() {
        assertNull(EmbeddedLyricsText.uslt(byteArrayOf(3, 'e'.code.toByte())))
        assertNull(EmbeddedLyricsText.uslt(uslt(3, byteArrayOf(0), ByteArray(0))))
    }

    @Test
    fun `lyrics are found in vorbis comments, mp4 text and id3 frames`() {
        assertEquals("From flac", EmbeddedLyricsText.from(listOf(VorbisComment("ARTIST", "x"), VorbisComment("lyrics", "From flac"))))
        assertEquals("Unsynced", EmbeddedLyricsText.from(listOf(VorbisComment("UNSYNCEDLYRICS", "Unsynced"))))
        assertEquals("From m4a", EmbeddedLyricsText.from(listOf(TextInformationFrame("USLT", null, listOf("From m4a")))))
        assertEquals("From mp3", EmbeddedLyricsText.from(listOf(BinaryFrame("USLT", uslt(3, byteArrayOf(0), "From mp3".toByteArray())))))
        assertNull(EmbeddedLyricsText.from(listOf(CommentFrame("eng", "", "not lyrics"), TextInformationFrame("TIT2", null, listOf("Title")))))
    }
}
