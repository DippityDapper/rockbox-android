package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.SubsonicAuth
import app.dippd.rockbox.navidrome.api.SubsonicAuthInterceptor
import app.dippd.rockbox.navidrome.api.SubsonicCredentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsonicAuthTest {
    private val creds = SubsonicCredentials(username = "alice", salt = "c19b2d", token = "26719a1196d2a940705a59634eb18eab")

    @Test
    fun `token is md5 of password plus salt, as in the Subsonic API documentation`() {
        assertEquals("26719a1196d2a940705a59634eb18eab", SubsonicAuth.token("sesame", "c19b2d"))
        assertEquals(creds.token, SubsonicAuth.token("sesame", creds.salt))
    }

    @Test
    fun `params use the server-issued username, salt and token`() {
        assertEquals(
            mapOf(
                "u" to "alice",
                "t" to "26719a1196d2a940705a59634eb18eab",
                "s" to "c19b2d",
                "v" to "1.16.1",
                "c" to "Rockbox",
                "f" to "json",
            ),
            SubsonicAuth.params(creds),
        )
    }

    @Test
    fun `interceptor helper adds the auth parameters and keeps the others`() {
        val url = "https://music.example/rest/getAlbum?id=42&u=stale".toHttpUrl()
        val signed = SubsonicAuthInterceptor.withAuth(url, creds)
        assertEquals("42", signed.queryParameter("id"))
        assertEquals(listOf("alice"), signed.queryParameterValues("u"))
        assertEquals("c19b2d", signed.queryParameter("s"))
        assertEquals(creds.token, signed.queryParameter("t"))
        assertEquals("json", signed.queryParameter("f"))

        assertTrue("sesame" !in signed.toString())
    }
}
