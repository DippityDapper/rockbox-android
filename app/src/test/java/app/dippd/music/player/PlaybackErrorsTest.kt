package app.dippd.music.player

import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

class PlaybackErrorsTest {
    private fun error(code: Int, cause: Throwable? = null) = PlaybackException("Source error", cause, code)

    @Test
    fun errorBodiesAreNotAudio() {
        assertFalse(PlaybackErrors.isPlayableContentType("application/json"))
        assertFalse(PlaybackErrors.isPlayableContentType("application/json; charset=utf-8"))
        assertFalse(PlaybackErrors.isPlayableContentType("application/problem+json"))
        assertFalse(PlaybackErrors.isPlayableContentType("text/xml"))
        assertFalse(PlaybackErrors.isPlayableContentType("application/xml;charset=UTF-8"))
        assertFalse(PlaybackErrors.isPlayableContentType("text/html"))
        assertFalse(PlaybackErrors.isPlayableContentType("TEXT/PLAIN"))
    }

    @Test
    fun audioAndUnknownTypesPlay() {
        assertTrue(PlaybackErrors.isPlayableContentType(null))
        assertTrue(PlaybackErrors.isPlayableContentType(""))
        assertTrue(PlaybackErrors.isPlayableContentType("application/octet-stream"))
        assertTrue(PlaybackErrors.isPlayableContentType("audio/mpeg"))
        assertTrue(PlaybackErrors.isPlayableContentType("audio/flac"))
        assertTrue(PlaybackErrors.isPlayableContentType("audio/ogg; codecs=opus"))
        assertTrue(PlaybackErrors.isPlayableContentType("video/mp4"))
    }

    @Test
    fun errorCodesGetPlainMessages() {
        assertEquals(PlaybackErrors.SERVER_SENT_ERROR, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE)))
        assertEquals(PlaybackErrors.UNSUPPORTED, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)))
        assertEquals(PlaybackErrors.UNREADABLE, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)))
        assertEquals(PlaybackErrors.CANT_DECODE, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_DECODING_FAILED)))
        assertEquals(PlaybackErrors.CANT_DECODE, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)))
    }

    @Test
    fun pluginErrorsShowTheirFirstMessage() {
        val wrapped = IOException("The plugin for “quarry” isn't installed or is turned off.", IllegalStateException("inner"))
        assertEquals("The plugin for “quarry” isn't installed or is turned off.", PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, wrapped)))
        val blank = IOException(" ", IllegalStateException("Not signed in"))
        assertEquals("Not signed in", PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, blank)))
    }

    @Test
    fun networkFailuresAndUnknownsStayPlain() {
        val offline = IOException(UnknownHostException("Unable to resolve host \"music.example\""))
        assertEquals(PlaybackErrors.CANT_REACH, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, offline)))
        val technical = IOException(IllegalStateException("Not signed in"))
        assertEquals("Not signed in", PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, technical)))
        assertEquals(PlaybackErrors.CANT_REACH, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, UnknownHostException("x"))))
        assertEquals(PlaybackErrors.FALLBACK, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_IO_UNSPECIFIED)))
        assertEquals(PlaybackErrors.FALLBACK, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_UNSPECIFIED, IllegalStateException("boom"))))
        assertEquals(PlaybackErrors.FALLBACK, PlaybackErrors.describe(error(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, java.io.FileNotFoundException("/x: open failed: ENOENT"))))
    }

    @Test
    fun parsingErrorsClearTheCache() {
        assertTrue(PlaybackErrors.isFormatError(error(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)))
        assertTrue(PlaybackErrors.isFormatError(error(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)))
        assertTrue(PlaybackErrors.isFormatError(error(PlaybackException.ERROR_CODE_UNSPECIFIED, ParserException.createForMalformedContainer("bad", null))))
        assertFalse(PlaybackErrors.isFormatError(error(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)))
        assertFalse(PlaybackErrors.isFormatError(error(PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE)))
    }
}
