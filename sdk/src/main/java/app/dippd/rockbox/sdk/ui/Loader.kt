package app.dippd.rockbox.sdk.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Error(val message: String) : LoadState<Nothing>
    data class Ready<T>(val data: T) : LoadState<T>
}

fun Throwable.friendlyMessage(): String = when (this) {
    is IOException -> "Can't reach the server. Check your connection."
    else -> message?.takeIf { it.isNotBlank() } ?: "Something went wrong"
}

suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

class LoadViewModel<T>(private val block: suspend () -> T) : ViewModel() {
    private val _state = MutableStateFlow<LoadState<T>>(LoadState.Loading)
    val state: StateFlow<LoadState<T>> = _state.asStateFlow()

    init {
        reload()
    }

    fun reload(quiet: Boolean = false) = reloadWith(quiet, block)

    fun reloadWith(quiet: Boolean = false, once: suspend () -> T) = viewModelScope.launch {
        if (!quiet || _state.value !is LoadState.Ready) _state.value = LoadState.Loading
        _state.value = attempt { once() }.fold({ LoadState.Ready(it) }, { LoadState.Error(it.friendlyMessage()) })
    }
}

@Composable
fun <T> rememberLoader(key: String, block: suspend () -> T): LoadViewModel<T> = viewModel(key = key) { LoadViewModel(block) }

@Composable
fun <T> Loaded(loader: LoadViewModel<T>, content: @Composable (T) -> Unit) {
    val state by loader.state.collectAsStateWithLifecycle()
    when (val s = state) {
        LoadState.Loading -> LoadingBox()
        is LoadState.Error -> ErrorBox(s.message, onRetry = { loader.reload() })
        is LoadState.Ready -> content(s.data)
    }
}
