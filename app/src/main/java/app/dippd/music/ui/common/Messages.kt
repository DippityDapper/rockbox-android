package app.dippd.music.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.dippd.rockbox.sdk.ui.LoadViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

data class UiMessage(val text: String, val actionLabel: String? = null, val onAction: (() -> Unit)? = null)

val LocalShowMessage = staticCompositionLocalOf<(UiMessage) -> Unit> { {} }

class MessageQueue {
    private val channel = Channel<UiMessage>(Channel.BUFFERED)
    val flow: Flow<UiMessage> = channel.receiveAsFlow()

    fun show(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        channel.trySend(UiMessage(text, actionLabel, onAction))
    }
}

@Composable
fun ShowMessages(queue: MessageQueue) {
    val show = LocalShowMessage.current
    LaunchedEffect(queue) { queue.flow.collect { show(it) } }
}

@Composable
fun <T> ReloadWhenChanged(loader: LoadViewModel<T>, key: String) {
    var loadedFor by rememberSaveable { mutableStateOf(key) }
    LaunchedEffect(key) {
        if (key != loadedFor) {
            loadedFor = key
            loader.reload()
        }
    }
}
