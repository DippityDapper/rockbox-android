package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.SubsonicException
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.NotFoundException
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.Shelf
import app.dippd.rockbox.sdk.SignInRequiredException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class NavidromeSourceTest {
    private val server = MockWebServer()
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before
    fun setUp() {
        server.start()
        dir = Files.createTempDirectory("navidrome-source").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun connection() = navidromeConnection("c1", server.url("/").toString())

    private fun source(secrets: Map<String, String>? = signedIn(), connections: List<Connection> = listOf(connection())): NavidromeSource {
        val stored = mutableMapOf<String, Map<String, String>>()
        if (secrets != null) stored["c1"] = secrets
        return NavidromeSource(FakeContext(FakeConnections(connections, stored), dir, scope))
    }

    private fun respond(handler: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = handler(request)
        }
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private inline fun <reified T : Throwable> expect(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("expected ${T::class.java.simpleName}, got $e", e)
        }
        fail("expected ${T::class.java.simpleName}")
        throw AssertionError()
    }

    private val albums = """"albumList2":{"album":[{"id":"al1","name":"Robot Face","artist":"Caravan Palace"}]}"""

    @Test
    fun `home asks to sign in again when the server rejects the sign-in`() = runBlocking {
        respond { json(failed(40, "Wrong username or password")) }
        val e = expect<SignInRequiredException> { source().home("c1") }
        assertEquals("c1", e.connectionId)
        assertTrue(e.message!!.contains("Settings › Servers"))
    }

    @Test
    fun `home rethrows when every shelf failed`() = runBlocking {
        respond { MockResponse().setResponseCode(502) }
        expect<HttpException> { source().home("c1") }
        Unit
    }

    @Test
    fun `home keeps the shelves that loaded`() = runBlocking {
        respond { r -> if (r.requestUrl?.queryParameter("type") == Folders.NEWEST) json(ok(albums)) else MockResponse().setResponseCode(500) }
        val shelves = source().home("c1")
        assertEquals(listOf("Recently added"), shelves.map { it.title })
    }

    @Test
    fun `an empty server gives an empty home without an error`() = runBlocking {
        respond { json(ok(""""albumList2":{"album":[]}""")) }
        assertEquals(emptyList<Shelf>(), source().home("c1"))
    }

    @Test
    fun `home shelves rules`() {
        val shelf = Shelf("x", "X", emptyList())
        val good = Shelf("y", "Y", listOf(app.dippd.rockbox.sdk.Collection(ItemId(Kind.ALBUM, SOURCE, "c1", "a"), "A")))
        assertEquals(listOf(good), NavidromeSource.homeShelves(listOf(Result.success(shelf), Result.success(good), Result.failure(IllegalStateException()))))
        expect<SubsonicException> { NavidromeSource.homeShelves(listOf(Result.success(good), Result.failure(SubsonicException(41, "no tokens")))) }
        expect<IllegalStateException> { NavidromeSource.homeShelves(listOf(Result.failure(IllegalStateException("a")), Result.failure(RuntimeException("b")))) }
        assertEquals(emptyList<Shelf>(), NavidromeSource.homeShelves(emptyList()))
    }

    @Test
    fun `library calls map sign-in and missing errors`() = runBlocking {
        respond { r ->
            when (r.requestUrl?.encodedPath) {
                "/rest/getAlbum" -> json(failed(70, "The requested data was not found"))
                else -> json(failed(40))
            }
        }
        val source = source()
        expect<NotFoundException> { source.browse(ItemId(Kind.ALBUM, SOURCE, "c1", "gone")) }
        expect<SignInRequiredException> { source.browse(ItemId(Kind.FOLDER, SOURCE, "c1", Folders.PLAYLISTS)) }
        expect<SignInRequiredException> { source.search("c1", "caravan") }
        Unit
    }

    @Test
    fun `signed out and removed connections say so`() = runBlocking {
        val signedOut = expect<SignInRequiredException> { source(secrets = null).home("c1") }
        assertEquals("c1", signedOut.connectionId)
        assertTrue(signedOut.message!!.startsWith("Signed out of"))
        val removed = expect<NotFoundException> { source(connections = emptyList()).home("c1") }
        assertEquals("This server was removed.", removed.message)
    }

    @Test
    fun `the artist list is fetched once while paging`() = runBlocking {
        val artists = (1..250).joinToString(",") { """{"id":"ar$it","name":"Artist $it"}""" }
        respond { json(ok(""""artists":{"index":[{"name":"A","artist":[$artists]}]}""")) }
        val source = source()
        val folder = ItemId(Kind.FOLDER, SOURCE, "c1", Folders.ARTISTS)
        val first = source.browse(folder, Page(0, 100))
        val second = source.browse(folder, Page(100, 100))
        val third = source.browse(folder, Page(200, 100))
        assertEquals(100, first.items.size)
        assertEquals(100, second.items.size)
        assertEquals(50, third.items.size)
        assertTrue(first.hasMore && second.hasMore && !third.hasMore)
        assertEquals(1, server.requestCount)
        source.browse(folder, Page(0, 100))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a slow top songs lookup doesn't hold up the artist page`() = runBlocking {
        respond { r ->
            when (r.requestUrl?.encodedPath) {
                "/rest/getArtist" -> json(ok(""""artist":{"id":"ar1","name":"Caravan Palace","album":[{"id":"al1","name":"Robot Face"}]}"""))
                else -> json(ok(""""topSongs":{"song":[]}""")).setHeadersDelay(6, TimeUnit.SECONDS)
            }
        }
        val started = System.currentTimeMillis()
        val page = source().browse(ItemId(Kind.ARTIST, SOURCE, "c1", "ar1"))
        assertEquals(listOf("Robot Face"), page.items.map { it.title })
        assertTrue(System.currentTimeMillis() - started < 5_500)
    }

    @Test
    fun `stats refetch the library after signing in again`() = runBlocking {
        respond { json(ok(""""searchResult3":{"song":[{"id":"s1","title":"New","playCount":9}]}""")) }
        val pid = "c1-" + LibrarySnapshot.profile(server.url("/").toString(), "alice")
        val stored = mutableMapOf("c1" to signedIn() + (NavidromeSource.SIGNED_IN_AT to "${System.currentTimeMillis() - 60_000L}"))
        val before = System.currentTimeMillis() - 3_600_000L
        File(dir, "library-$pid.json").writeText("""{"profileId":"$pid","takenAt":$before,"songs":[{"id":"s1","title":"Old","playCount":2}]}""")
        val tracks = NavidromeSource(FakeContext(FakeConnections(listOf(connection()), stored), dir, scope)).statsSnapshot("c1")
        assertEquals(listOf("New"), tracks.map { it.title })
    }

    @Test
    fun `an earlier history sign-in counts as the last sign-in`() = runBlocking {
        respond { json(ok(""""searchResult3":{"song":[{"id":"s1","title":"New"}]}""")) }
        val pid = "c1-" + LibrarySnapshot.profile(server.url("/").toString(), "alice")
        val signedInAt = System.currentTimeMillis() - 60_000L
        val stored = mutableMapOf("c1" to signedIn() + mapOf(NavidromeSource.SESSION to "jwt", NavidromeSource.SESSION_AT to "$signedInAt"))
        val before = System.currentTimeMillis() - 3_600_000L
        File(dir, "library-$pid.json").writeText("""{"profileId":"$pid","takenAt":$before,"songs":[{"id":"s1","title":"Old"}]}""")
        val tracks = NavidromeSource(FakeContext(FakeConnections(listOf(connection()), stored), dir, scope)).statsSnapshot("c1")
        assertEquals(listOf("New"), tracks.map { it.title })
        assertEquals("$signedInAt", stored["c1"]!![NavidromeSource.SIGNED_IN_AT])
    }

    @Test
    fun `removing a connection deletes its library snapshots`() = runBlocking {
        File(dir, "library-c1.json").writeText("{}")
        File(dir, "library-c1-abc.json").writeText("{}")
        File(dir, "library-c2-abc.json").writeText("{}")
        source().removed("c1")
        assertEquals(listOf("library-c2-abc.json"), dir.list()!!.sorted())
    }
}
