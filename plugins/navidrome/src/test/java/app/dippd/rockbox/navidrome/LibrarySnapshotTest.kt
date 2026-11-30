package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.NavJson
import app.dippd.rockbox.navidrome.api.Song
import app.dippd.rockbox.navidrome.api.SubsonicApi
import app.dippd.rockbox.navidrome.api.SubsonicRepository
import app.dippd.rockbox.navidrome.api.createService
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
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
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class LibrarySnapshotTest {
    private val server = MockWebServer()
    private lateinit var dir: File
    private val offsets = CopyOnWriteArrayList<Int>()
    @Volatile
    private var slowFrom = Int.MAX_VALUE
    private var now = 10 * 24 * 3_600_000L
    private val total = 1_234

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val offset = request.requestUrl!!.queryParameter("songOffset")!!.toInt()
                val count = request.requestUrl!!.queryParameter("songCount")!!.toInt()
                offsets += offset
                val songs = (offset until minOf(offset + count, total)).joinToString(",") { """{"id":"s$it","title":"Song $it"}""" }
                val response = MockResponse().setHeader("Content-Type", "application/json").setBody(ok(""""searchResult3":{"song":[$songs]}"""))
                return if (offset >= slowFrom) response.setHeadersDelay(5, TimeUnit.SECONDS) else response
            }
        }
        server.start()
        dir = Files.createTempDirectory("navidrome-snapshot").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        dir.deleteRecursively()
    }

    private fun snapshot(metered: Boolean = false) = LibrarySnapshot(
        dir,
        SubsonicRepository { createService(server.url("/").toString(), OkHttpClient(), SubsonicApi::class.java) },
        "c1",
        LibrarySnapshot.profile(server.url("/").toString(), "alice"),
        metered = { metered },
        clock = { now },
    )

    private fun pid() = "c1-" + LibrarySnapshot.profile(server.url("/").toString(), "alice")

    private fun write(name: String, data: LibrarySnapshot.Data) = File(dir, name).writeText(NavJson.encodeToString(LibrarySnapshot.Data.serializer(), data))

    @Test
    fun `fetches the whole library and saves it under its profile`() = runBlocking {
        val data = snapshot().get()!!
        assertEquals(total, data.songs.size)
        assertEquals(listOf(0, 500, 1000), offsets)
        assertTrue(File(dir, "library-${pid()}.json").exists())
        offsets.clear()
        assertEquals(total, snapshot().get()!!.songs.size)
        assertEquals(emptyList<Int>(), offsets)
    }

    @Test
    fun `a cut-off fetch resumes where it stopped`() = runBlocking {
        slowFrom = 1000
        val snapshot = snapshot()
        assertNull(withTimeoutOrNull(1_000) { snapshot.get() })
        assertEquals(listOf(0, 500, 1000), offsets)
        slowFrom = Int.MAX_VALUE
        offsets.clear()
        assertEquals(total, snapshot.get()!!.songs.size)
        assertEquals(listOf(1000), offsets)
    }

    @Test
    fun `different server or user means a different file`() {
        assertFalse(LibrarySnapshot.profile("https://a.example", "alice") == LibrarySnapshot.profile("https://b.example", "alice"))
        assertFalse(LibrarySnapshot.profile("https://a.example", "alice") == LibrarySnapshot.profile("https://a.example", "bob"))
        assertEquals(LibrarySnapshot.profile("https://a.example/", "Alice"), LibrarySnapshot.profile("https://a.example", "alice"))
    }

    @Test
    fun `an old snapshot file is moved over instead of refetched`() = runBlocking {
        write("library-c1.json", LibrarySnapshot.Data("c1", now - 3_600_000L, listOf(Song("s1", "Old"))))
        val data = snapshot().get()!!
        assertEquals(listOf("s1"), data.songs.map { it.id })
        assertEquals(emptyList<Int>(), offsets)
        assertFalse(File(dir, "library-c1.json").exists())
        assertTrue(File(dir, "library-${pid()}.json").exists())
    }

    @Test
    fun `stale data is refetched, except on mobile data`() = runBlocking {
        write("library-${pid()}.json", LibrarySnapshot.Data(pid(), now - 7 * 3_600_000L, listOf(Song("s1", "Old"))))
        assertEquals(1, snapshot(metered = true).get()!!.songs.size)
        assertEquals(emptyList<Int>(), offsets)
        assertEquals(total, snapshot(metered = false).get()!!.songs.size)
    }

    @Test
    fun `a sign-in after the snapshot was taken refetches it, even on mobile data`() = runBlocking {
        write("library-${pid()}.json", LibrarySnapshot.Data(pid(), now - 3_600_000L, listOf(Song("s1", "Old"))))
        val snapshot = snapshot(metered = true)
        assertEquals(1, snapshot.get(notBefore = now - 3_600_000L)!!.songs.size)
        assertEquals(emptyList<Int>(), offsets)
        assertEquals(total, snapshot.get(notBefore = now - 60_000L)!!.songs.size)
        offsets.clear()
        assertEquals(total, snapshot.get(notBefore = now - 60_000L)!!.songs.size)
        assertEquals(emptyList<Int>(), offsets)
    }

    @Test
    fun `a sign-in time from the future is ignored`() = runBlocking {
        write("library-${pid()}.json", LibrarySnapshot.Data(pid(), now - 3_600_000L, listOf(Song("s1", "Old"))))
        assertEquals(listOf("s1"), snapshot().get(notBefore = now + 3_600_000L)!!.songs.map { it.id })
        assertEquals(emptyList<Int>(), offsets)
    }

    @Test
    fun `a failed refresh keeps the saved data`() = runBlocking {
        write("library-${pid()}.json", LibrarySnapshot.Data(pid(), now - 7 * 3_600_000L, listOf(Song("s1", "Old"))))
        server.shutdown()
        assertEquals(listOf("s1"), snapshot().get()!!.songs.map { it.id })
    }

    @Test
    fun `cleanup removes only the right files`() {
        listOf("library-c1.json", "library-c1-aaa.json", "library-c1-bbb.json", "library-c1-bbb.json.tmp", "library-c2-aaa.json", "library-c3.json", "other.json")
            .forEach { File(dir, it).writeText("{}") }
        LibrarySnapshot.deleteFiles(dir, "c1", keepProfile = "bbb")
        assertEquals(listOf("library-c1-bbb.json", "library-c2-aaa.json", "library-c3.json", "other.json"), dir.list()!!.sorted())
        LibrarySnapshot.deleteOrphans(dir, listOf("c1", "c2"))
        assertEquals(listOf("library-c1-bbb.json", "library-c2-aaa.json", "other.json"), dir.list()!!.sorted())
    }
}
