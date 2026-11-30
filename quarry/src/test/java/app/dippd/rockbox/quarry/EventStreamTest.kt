package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.api.QJson
import app.dippd.rockbox.quarry.data.EventStream
import app.dippd.rockbox.quarry.data.EventTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.concurrent.TimeUnit

class EventStreamTest {
    private val first = MockWebServer()
    private val second = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun MockWebServer.stream() = enqueue(
        MockResponse()
            .setHeader("Content-Type", "text/event-stream")
            .setBody("event: ping\ndata: {}\n\n")
            .setBodyDelay(0, TimeUnit.MILLISECONDS),
    )

    @After
    fun stop() {
        scope.cancel()
        first.shutdown()
        second.shutdown()
    }

    @Test
    fun switchingServersMovesTheStream() = runBlocking {
        repeat(3) { first.stream() }
        repeat(3) { second.stream() }
        val target = MutableStateFlow<EventTarget?>(EventTarget(first.url("/").toString(), "c1:u1"))
        val events = EventStream(OkHttpClient(), target, QJson, scope)
        val collector = scope.launch { events.items.collect { } }

        val toFirst = first.takeRequest(5, TimeUnit.SECONDS)
        assertNotNull(toFirst)
        assertEquals("/v1/events", toFirst!!.path)

        target.value = EventTarget(second.url("/").toString(), "c2:u1")
        assertNotNull(second.takeRequest(5, TimeUnit.SECONDS))

        target.value = null
        withTimeout(5_000) { events.connected.first { !it } }
        assertFalse(events.connected.value)
        collector.cancel()
    }
}
