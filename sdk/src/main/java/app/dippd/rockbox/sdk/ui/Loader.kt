package app.dippd.rockbox.sdk.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Error @JvmOverloads constructor(val message: String, val cause: Throwable? = null) : LoadState<Nothing>
    data class Ready<T>(val data: T) : LoadState<T>
}

private const val GENERIC = "Something went wrong"

private val HTTP_STATUS = Regex("""^HTTP (\d{3})\b""")

private val RAW_TEXT = Regex(
    """\b(?:java|javax|kotlin|kotlinx|android|androidx|okhttp3|okio|retrofit2|dalvik)\.[a-z]|\b[a-z][a-z0-9_]*(?:\.[a-z0-9_]+)*\.[A-Z][A-Za-z0-9_]*\b|\b[A-Z][A-Za-z]*(?:Exception|Error)\b|\bat [\w.$]+\(|(?i:<html|<!doctype)|\{\s*"|\$[A-Za-z]""",
)

private fun String.readable(): Boolean = isNotBlank() && length <= 300 && !RAW_TEXT.containsMatchIn(this)

private const val NETWORK = "Can't reach the server. Check your connection."

private val SERVER_STATUS = Regex("""^Server error \(\d{3}\)$""")

private fun IOException.ioMessage(text: String): String = when {
    this is java.net.SocketException || this is java.net.UnknownHostException || this is java.io.InterruptedIOException ||
        this is java.net.ProtocolException || this is java.io.EOFException -> NETWORK
    javaClass == IOException::class.java -> if (SERVER_STATUS.matches(text)) text else NETWORK
    text.readable() && ':' !in text && '/' !in text -> text
    else -> GENERIC
}

fun Throwable.friendlyMessage(): String {
    val text = message?.trim().orEmpty()
    return when (this) {
        is TimeoutCancellationException -> "The server took too long to answer. Try again."
        is CancellationException -> GENERIC
        is SerializationException -> "The server sent an unexpected answer. Check the address."
        is SSLHandshakeException, is SSLPeerUnverifiedException -> "Can't connect securely to the server. Check the address."
        is IOException -> ioMessage(text)
        is Error, is NullPointerException, is ClassCastException, is IndexOutOfBoundsException,
        is NoSuchElementException, is NumberFormatException, is UnsupportedOperationException,
        is ConcurrentModificationException -> GENERIC
        else -> HTTP_STATUS.find(text)?.let { "Server error (${it.groupValues[1]})" }
            ?: text.takeIf { it.readable() }
            ?: GENERIC
    }
}

suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    currentCoroutineContext().ensureActive()
    Result.failure(e)
} catch (e: Throwable) {
    Result.failure(e)
}

class LoadViewModel<T>(private val block: suspend () -> T) : ViewModel() {
    private val _state = MutableStateFlow<LoadState<T>>(LoadState.Loading)
    val state: StateFlow<LoadState<T>> = _state.asStateFlow()

    @Volatile
    private var latest: suspend () -> T = block
    private var running: Job? = null

    init {
        reload()
    }

    internal fun use(block: suspend () -> T) {
        latest = block
    }

    fun reload(quiet: Boolean = false): Job = reloadWith(quiet) { latest() }

    fun reloadWith(quiet: Boolean = false, once: suspend () -> T): Job {
        running?.cancel()
        return viewModelScope.launch {
            if (!quiet || _state.value !is LoadState.Ready) _state.value = LoadState.Loading
            val next = attempt { once() }.fold({ LoadState.Ready(it) }, { LoadState.Error(it.friendlyMessage(), it) })
            currentCoroutineContext().ensureActive()
            _state.value = next
        }.also { running = it }
    }
}

@Composable
fun <T> rememberLoader(key: String, block: suspend () -> T): LoadViewModel<T> {
    val loader = viewModel(key = key) { LoadViewModel(block) }
    SideEffect { loader.use(block) }
    return loader
}

@Composable
fun <T> Loaded(loader: LoadViewModel<T>, content: @Composable (T) -> Unit) {
    val state by loader.state.collectAsStateWithLifecycle()
    when (val s = state) {
        LoadState.Loading -> LoadingBox()
        is LoadState.Error -> ErrorBox(s.message, onRetry = { loader.reload() })
        is LoadState.Ready -> content(s.data)
    }
}
