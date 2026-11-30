package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.SubsonicException
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.NotFoundException
import app.dippd.rockbox.sdk.PlayInfo
import app.dippd.rockbox.sdk.SignInRequiredException
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.file.Files

class ScrobbleAndLyricsTest {
    private val server = MockWebServer()
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        server.start()
        dir = Files.createTempDirectory("navidrome-plugin").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun http(code: Int) = HttpException(Response.error<Any>(code, "".toResponseBody()))

    private fun plugin(secrets: Map<String, String>? = signedIn(), connections: List<Connection> = listOf(navidromeConnection("c1", server.url("/").toString()))): FakeRegistry {
        val stored = mutableMapOf<String, Map<String, String>>()
        if (secrets != null) stored["c1"] = secrets
        val registry = FakeRegistry()
        NavidromePlugin().onCreate(FakeContext(FakeConnections(connections, stored), dir, scope), registry)
        return registry
    }

    private fun respond(handler: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = handler(request)
        }
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private val play = PlayInfo(Track(ItemId(Kind.TRACK, SOURCE, "c1", "s1"), "Lone Digger"), startedAt = 1_000L, listenedMs = 120_000L)

    @Test
    fun `only network trouble is retried`() {
        assertTrue(NavidromePlugin.retryPlayLater(IOException("Connection refused")))
        assertTrue(NavidromePlugin.retryPlayLater(SocketTimeoutException("timeout")))
        assertTrue(NavidromePlugin.retryPlayLater(http(500)))
        assertTrue(NavidromePlugin.retryPlayLater(http(503)))
        assertTrue(NavidromePlugin.retryPlayLater(http(429)))
        assertTrue(NavidromePlugin.retryPlayLater(SerializationException("captive portal page")))
        assertFalse(NavidromePlugin.retryPlayLater(http(404)))
        assertFalse(NavidromePlugin.retryPlayLater(http(401)))
        assertFalse(NavidromePlugin.retryPlayLater(SubsonicException(70, "Song not found")))
        assertFalse(NavidromePlugin.retryPlayLater(SubsonicException(40, "Wrong username or password")))
        assertFalse(NavidromePlugin.retryPlayLater(SubsonicException(0, "generic")))
        assertFalse(NavidromePlugin.retryPlayLater(NotFoundException("This server was removed.")))
        assertFalse(NavidromePlugin.retryPlayLater(SignInRequiredException("c1")))
    }

    @Test
    fun `a delivered play counts as done`() = runBlocking {
        respond { json(ok()) }
        assertTrue(plugin().listeners.single().onCounted(play))
        val sent = generateSequence { server.takeRequest() }.first { it.requestUrl?.encodedPath != "/rest/ping" }
        assertEquals("/rest/scrobble", sent.requestUrl?.encodedPath)
        assertEquals("true", sent.requestUrl?.queryParameter("submission"))
        assertEquals("1000", sent.requestUrl?.queryParameter("time"))
    }

    @Test
    fun `permanent failures are dropped so the queue keeps moving`() = runBlocking {
        respond { json(failed(70, "Song not found")) }
        assertTrue(plugin().listeners.single().onCounted(play))
        respond { json(failed(40)) }
        assertTrue(plugin().listeners.single().onCounted(play))
        assertTrue(plugin(secrets = null).listeners.single().onCounted(play))
        assertTrue(plugin(connections = emptyList()).listeners.single().onCounted(play))
    }

    @Test
    fun `network and server errors are kept for later`() = runBlocking {
        respond { MockResponse().setResponseCode(503) }
        assertFalse(plugin().listeners.single().onCounted(play))
        val listener = plugin().listeners.single()
        server.shutdown()
        assertFalse(listener.onCounted(play))
    }

    @Test
    fun `other sources are left alone`() = runBlocking {
        val other = PlayInfo(Track(ItemId(Kind.TRACK, "local", "device", "1"), "x"), 0, 60_000)
        assertTrue(plugin().listeners.single().onCounted(other))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `missing lyrics are reported as none`() = runBlocking {
        respond { r ->
            when (r.requestUrl?.encodedPath) {
                "/rest/getLyricsBySongId" -> json(failed(70))
                else -> json(ok(""""lyrics":{}"""))
            }
        }
        assertNull(plugin().lyrics.single().lyrics(play.track))
    }

    @Test
    fun `lyrics fall back to the plain endpoint`() = runBlocking {
        respond { r ->
            when (r.requestUrl?.encodedPath) {
                "/rest/getLyricsBySongId" -> MockResponse().setResponseCode(404)
                else -> json(ok(""""lyrics":{"value":"line one\nline two"}"""))
            }
        }
        val lyrics = plugin().lyrics.single().lyrics(play.track)
        assertEquals(listOf("line one", "line two"), lyrics?.lines?.map { it.value })
    }

    @Test
    fun `lyrics failures are not mistaken for no lyrics`() = runBlocking {
        respond { MockResponse().setResponseCode(500) }
        assertThrowsIo { plugin().lyrics.single().lyrics(play.track) }
        respond { MockResponse().setHeader("Content-Type", "text/html").setBody("<html>Sign in to the Wi-Fi</html>") }
        assertThrowsIo { plugin().lyrics.single().lyrics(play.track) }
        respond { json(failed(40)) }
        assertThrowsIo { plugin().lyrics.single().lyrics(play.track) }
        assertThrowsIo { plugin(secrets = null).lyrics.single().lyrics(play.track) }
    }

    private inline fun assertThrowsIo(block: () -> Unit) {
        try {
            block()
        } catch (e: IOException) {
            return
        }
        throw AssertionError("expected an IOException")
    }
}
