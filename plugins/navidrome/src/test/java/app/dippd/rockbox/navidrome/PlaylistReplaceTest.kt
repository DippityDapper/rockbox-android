package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.QueryChunks
import app.dippd.rockbox.navidrome.api.SubsonicApi
import app.dippd.rockbox.navidrome.api.SubsonicAuthInterceptor
import app.dippd.rockbox.navidrome.api.SubsonicRepository
import app.dippd.rockbox.navidrome.api.createService
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import java.util.concurrent.atomic.AtomicInteger

class PlaylistReplaceTest {
    private val server = MockWebServer()
    private val songIds = (1..2_000).map { "song${it.toString().padStart(4, '0')}AbCdEfGhIjKlMn" }

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.shutdown()

    private fun repo(): SubsonicRepository {
        val creds = app.dippd.rockbox.navidrome.api.SubsonicCredentials("alice", "c19b2d", "26719a1196d2a940705a59634eb18eab")
        val http = OkHttpClient.Builder().addInterceptor(SubsonicAuthInterceptor { creds }).build()
        val api = createService(server.url("/").toString(), http, SubsonicApi::class.java)
        return SubsonicRepository { api }
    }

    private fun requests(): List<RecordedRequest> = List(server.requestCount) { server.takeRequest() }

    private fun accepted() = MockResponse().setHeader("Content-Type", "application/json").setBody(ok())

    @Test
    fun `chunks keep every id, in order, within the size limit`() {
        val chunks = QueryChunks.songIds(songIds)
        assertTrue(chunks.size > 1)
        assertEquals(songIds, chunks.flatten())
        chunks.forEach { chunk -> assertTrue(chunk.sumOf { "songIdToAdd".length + 2 + it.length } <= QueryChunks.MAX_CHARS) }
    }

    @Test
    fun `removals go from the highest index down`() {
        val chunks = QueryChunks.removals((0 until 3_000).toList().shuffled() + listOf(5, 5))
        assertEquals((0 until 3_000).reversed().toList(), chunks.flatten())
        chunks.forEach { chunk -> assertEquals(chunk.sortedDescending(), chunk) }
    }

    @Test
    fun `an id longer than the limit still gets sent on its own`() {
        val long = "x".repeat(QueryChunks.MAX_CHARS * 2)
        assertEquals(listOf(listOf("a"), listOf(long), listOf("b")), QueryChunks.chunk(listOf("a", long, "b"), "p", QueryChunks.MAX_CHARS) { it })
        assertEquals(emptyList<List<String>>(), QueryChunks.songIds(emptyList()))
    }

    @Test
    fun `replace adds the new songs first, then removes the old ones from the end`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = accepted()
        }
        repo().replacePlaylistSongs("p1", currentCount = 1_500, songIds = songIds)
        val sent = requests()
        val adds = sent.takeWhile { it.requestUrl!!.queryParameterValues("songIdToAdd").isNotEmpty() }
        val removes = sent.drop(adds.size)
        assertEquals(songIds, adds.flatMap { it.requestUrl!!.queryParameterValues("songIdToAdd") })
        assertTrue(removes.all { it.requestUrl!!.queryParameterValues("songIdToAdd").isEmpty() })
        assertEquals((0 until 1_500).reversed().map { it.toString() }, removes.flatMap { it.requestUrl!!.queryParameterValues("songIndexToRemove") })
        assertTrue(sent.all { it.requestUrl!!.queryParameter("playlistId") == "p1" })
        assertTrue(sent.all { it.requestUrl.toString().length < 6_000 })
    }

    @Test
    fun `a failed add never empties the playlist`() = runBlocking {
        val calls = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                if (calls.incrementAndGet() == 2) MockResponse().setResponseCode(502) else accepted()
        }
        val failed = runCatching { repo().replacePlaylistSongs("p1", currentCount = 300, songIds = songIds) }.exceptionOrNull()
        assertTrue(failed is HttpException)
        assertTrue(requests().none { it.requestUrl!!.queryParameterValues("songIndexToRemove").isNotEmpty() })
    }

    @Test
    fun `a big new playlist is created in parts`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.requestUrl!!.encodedPath) {
                "/rest/createPlaylist" -> MockResponse().setHeader("Content-Type", "application/json")
                    .setBody(ok(""""playlist":{"id":"p9","name":"Big","songCount":1}"""))
                else -> accepted()
            }
        }
        val made = repo().createPlaylist("Big", songIds)
        assertEquals("p9", made?.id)
        assertEquals(songIds.size, made?.songCount)
        val sent = requests()
        assertEquals("/rest/createPlaylist", sent.first().requestUrl!!.encodedPath)
        val all = sent.first().requestUrl!!.queryParameterValues("songId") + sent.drop(1).flatMap { it.requestUrl!!.queryParameterValues("songIdToAdd") }
        assertEquals(songIds, all)
        assertTrue(sent.drop(1).all { it.requestUrl!!.queryParameter("playlistId") == "p9" })
        assertTrue(sent.all { it.requestUrl.toString().length < 6_000 })
    }
}
