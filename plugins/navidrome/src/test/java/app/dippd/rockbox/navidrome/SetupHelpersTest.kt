package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.ApiException
import app.dippd.rockbox.navidrome.api.NowPlayingEntry
import app.dippd.rockbox.navidrome.api.SubsonicException
import kotlinx.serialization.SerializationException
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.ConnectException

class SetupHelpersTest {
    @Test
    fun `pasted web addresses are trimmed to the server`() {
        assertEquals("https://music.example.com", cleanServerAddress("https://music.example.com/app/#/album/123/show"))
        assertEquals("https://music.example.com", cleanServerAddress("  https://music.example.com/  "))
        assertEquals("https://example.com/navidrome", cleanServerAddress("https://example.com/navidrome/app/"))
        assertEquals("https://music.example.com", cleanServerAddress("https://music.example.com/rest/ping?u=x"))
        assertEquals("https://music.example.com", cleanServerAddress("music.example.com"))
        assertEquals("http://192.168.1.5:4533", cleanServerAddress("http://192.168.1.5:4533/#/"))
        assertEquals("http://app:4533", cleanServerAddress("http://app:4533/app/"))
        assertEquals("http://rest", cleanServerAddress("http://rest/"))
    }

    @Test
    fun `sign-in errors are short and plain`() {
        assertEquals("Wrong username or password", signInError(SubsonicException(40, "Wrong username or password")))
        assertEquals("Wrong username or password", signInError(ApiException(401, "bad_credentials", "Wrong username or password")))
        assertEquals("Too many tries. Wait a minute and try again.", signInError(ApiException(429, "too_many_attempts", "Too many tries. Wait a minute and try again.")))
        assertEquals("Can't reach that server. Check the address.", signInError(ConnectException("Failed to connect to /10.0.0.1:4533")))
        assertEquals("The server sent an unexpected answer. Check the address.", signInError(SerializationException("Unexpected JSON token at offset 0: <html>")))
        assertEquals("No server found at that address.", signInError(HttpException(Response.error<Any>(404, "".toResponseBody()))))
        assertEquals("Server error (502)", signInError(HttpException(Response.error<Any>(502, "".toResponseBody()))))
        assertEquals("That address doesn't look right. Check it.", signInError(IllegalArgumentException("Expected URL scheme 'http' or 'https'")))
    }

    @Test
    fun `listening now hides me and never repeats a key`() {
        fun entry(user: String, id: String, player: String? = null) = NowPlayingEntry(id = id, title = id, username = user, playerName = player)
        val entries = listOf(
            entry("Alice", "s1"),
            entry("bob", "s1", "phone"),
            entry("bob", "s1", "phone"),
            entry("bob", "s1", "desktop"),
            entry("carol", "s2"),
        )
        val shown = othersListening(entries, listOf("alice"))
        assertEquals(listOf("bob|phone|s1", "bob|desktop|s1", "carol||s2"), shown.map { listeningKey(it) })
    }
}
