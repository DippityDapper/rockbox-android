package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.HistoryResult
import app.dippd.rockbox.navidrome.api.NavidromeHistory
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavidromeHistoryTest {
    private val server = MockWebServer()
    private val history = NavidromeHistory(OkHttpClient())

    @After
    fun stop() = server.shutdown()

    private fun base() = server.url("/").toString()

    @Test
    fun fetchesPlaysAndKeepsTheRefreshedSession() = runTest {
        server.enqueue(
            MockResponse()
                .setHeader("X-ND-Authorization", "fresh")
                .setBody("""[{"id":1,"mediaFileId":"s1","submissionTime":1700000000},{"id":2,"mediaFileId":"s2","submissionTime":1700000100}]"""),
        )
        val r = history.fetch(base(), "old", 1_600_000_000, 1_800_000_000)
        assertTrue(r is HistoryResult.Ok)
        r as HistoryResult.Ok
        assertEquals(listOf("s1", "s2"), r.scrobbles.map { it.mediaFileId })
        assertEquals("fresh", r.session)
        val sent = server.takeRequest()
        assertEquals("Bearer old", sent.getHeader("X-ND-Authorization"))
        assertEquals("/api/scrobble", sent.requestUrl?.encodedPath)
        assertEquals("1600000000", sent.requestUrl?.queryParameter("from"))
        assertEquals("1800000000", sent.requestUrl?.queryParameter("to"))
        assertEquals("0", sent.requestUrl?.queryParameter("_start"))
    }

    @Test
    fun aRejectedSessionAsksForSignIn() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(HistoryResult.Rejected, history.fetch(base(), "old", 0, 1))
    }

    @Test
    fun serversWithoutHistoryAreMissing() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(HistoryResult.Missing, history.fetch(base(), "s", 0, 1))
        server.enqueue(MockResponse().setBody("<html>not navidrome</html>"))
        assertEquals(HistoryResult.Missing, history.fetch(base(), "s", 0, 1))
    }

    @Test
    fun probingTellsNavidromeFromOtherServers() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(true, history.available(base()))
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(false, history.available(base()))
        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(null, history.available(base()))
    }

    @Test
    fun longHistoriesArePaged() = runTest {
        val page = (0 until 1000).joinToString(",", "[", "]") { """{"id":$it,"mediaFileId":"a$it","submissionTime":$it}""" }
        server.enqueue(MockResponse().setBody(page))
        server.enqueue(MockResponse().setBody("""[{"id":5000,"mediaFileId":"last","submissionTime":5000}]"""))
        val r = history.fetch(base(), "s", 0, 10_000) as HistoryResult.Ok
        assertEquals(1001, r.scrobbles.size)
        server.takeRequest()
        assertEquals("1000", server.takeRequest().requestUrl?.queryParameter("_start"))
    }
}
