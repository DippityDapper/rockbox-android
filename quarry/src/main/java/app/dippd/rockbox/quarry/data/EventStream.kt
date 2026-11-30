package app.dippd.rockbox.quarry.data

import android.util.Log
import app.dippd.rockbox.quarry.api.normalizeBaseUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.min

sealed interface StreamItem {
    data object Connected : StreamItem

    data class Event(val event: ServerEvent) : StreamItem

    data class Disconnected(val reason: String?, val retryInMs: Long) : StreamItem
}

data class EventTarget(val baseUrl: String, val session: String)

@OptIn(ExperimentalCoroutinesApi::class)
class EventStream(
    client: OkHttpClient,
    target: Flow<EventTarget?>,
    private val json: Json,
    scope: CoroutineScope,
) {
    private val sseClient: OkHttpClient = client.newBuilder()
        .readTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val _connected = MutableStateFlow(false)

    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    val items: SharedFlow<StreamItem> = target
        .distinctUntilChanged()
        .flatMapLatest { t -> if (t == null) paused() else reconnectingStream(t.baseUrl) }
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000), replay = 0)

    val events: Flow<ServerEvent> = items.filterIsInstance<StreamItem.Event>().map { it.event }

    private fun paused(): Flow<StreamItem> = flow { _connected.value = false }

    private fun reconnectingStream(base: String): Flow<StreamItem> = flow {
        var attempt = 0
        while (true) {
            var reason: String? = null
            try {
                connectOnce(base).collect { item ->
                    if (item is StreamItem.Connected) {
                        attempt = 0
                        _connected.value = true
                    }
                    emit(item)
                }
                reason = "server closed the stream"
            } catch (e: CancellationException) {
                _connected.value = false
                throw e
            } catch (e: Throwable) {
                reason = e.message ?: e.javaClass.simpleName
            }
            _connected.value = false
            val wait = min(30_000L, 1_000L shl min(attempt, 5))
            attempt++
            Log.i(TAG, "events disconnected ($reason), retrying in $wait ms")
            emit(StreamItem.Disconnected(reason, wait))
            delay(wait)
        }
    }

    private fun connectOnce(base: String): Flow<StreamItem> = callbackFlow {
        val request = Request.Builder()
            .url(normalizeBaseUrl(base) + "v1/events")
            .header("Accept", "text/event-stream")
            .build()
        val listener = object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                trySend(StreamItem.Connected)
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                trySend(StreamItem.Event(parseServerEvent(type, data, json)))
            }

            override fun onClosed(eventSource: EventSource) {
                channel.close()
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                val message = when {
                    response != null -> "HTTP ${response.code}"
                    t != null -> t.message ?: t.javaClass.simpleName
                    else -> "connection failed"
                }
                channel.close(IOException(message, t))
            }
        }
        val source = EventSources.createFactory(sseClient).newEventSource(request, listener)
        awaitClose { source.cancel() }
    }.buffer(Channel.UNLIMITED)

    private companion object {
        const val TAG = "EventStream"
    }
}
