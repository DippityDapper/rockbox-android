package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.ApiException
import app.dippd.rockbox.quarry.api.BAD_RESPONSE
import app.dippd.rockbox.quarry.api.LocalFileException
import app.dippd.rockbox.quarry.api.MeOut
import app.dippd.rockbox.quarry.api.QJson
import app.dippd.rockbox.quarry.api.apiCall
import app.dippd.rockbox.quarry.api.parseApiError
import app.dippd.rockbox.quarry.api.userMessage
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException

class ErrorMessagesTest {
    @Test
    fun aWrongShapedAnswerNeverShowsParserText() {
        val e = runCatching { QJson.decodeFromString(MeOut.serializer(), "[]") }.exceptionOrNull()!!
        assertEquals(BAD_RESPONSE, e.userMessage)
        val wrapped = runBlocking { apiCall { QJson.decodeFromString(MeOut.serializer(), "[]") } }.exceptionOrNull()!!
        assertEquals("bad_response", (wrapped as ApiException).code)
        assertEquals(BAD_RESPONSE, wrapped.userMessage)
    }

    @Test
    fun networkProblemsAreShort() {
        assertEquals("Can't reach the server", SocketTimeoutException("timeout after 10000ms").userMessage)
        assertEquals("Can't reach the server", IOException("unexpected end of stream on http://x").userMessage)
    }

    @Test
    fun phoneFileProblemsAreNotNetworkProblems() {
        assertEquals("Can't read “Song” on this phone.", LocalFileException("Can't read “Song” on this phone.").userMessage)
    }

    @Test
    fun notSignedInIsNotANetworkProblem() {
        assertEquals("Sign in to Quarry in Settings › Servers.", IllegalStateException("Sign in to Quarry in Settings › Servers.").userMessage)
    }

    @Test
    fun technicalTextIsHidden() {
        assertEquals("Something went wrong", IllegalStateException("java.lang.NullPointerException at Foo").userMessage)
        assertEquals("Something went wrong", RuntimeException().userMessage)
        assertEquals("Something went wrong", IllegalStateException("x".repeat(300)).userMessage)
    }

    @Test
    fun httpErrorsWithoutABodySayServerError() {
        val e = HttpException(Response.error<Any>(502, "<html>Bad Gateway</html>".toResponseBody()))
        assertEquals("Server error (502)", e.userMessage)
        assertEquals("Server error (500)", parseApiError(500, null).message)
    }

    @Test
    fun serverMessagesAreKept() {
        val e = HttpException(Response.error<Any>(403, """{"error":{"code":"feature_off","message":"Downloading is turned off on this server"}}""".toResponseBody()))
        assertEquals("Downloading is turned off on this server", e.userMessage)
        assertTrue(e.userMessage.length < 80)
    }
}
