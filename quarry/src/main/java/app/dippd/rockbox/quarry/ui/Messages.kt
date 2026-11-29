package app.dippd.rockbox.quarry.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import app.dippd.rockbox.quarry.Quarry
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

data class UiMessage(val text: String, val actionLabel: String? = null, val onAction: (() -> Unit)? = null)

val LocalShowMessage = staticCompositionLocalOf<(UiMessage) -> Unit> { { Quarry.core.ctx.ui.showMessage(it.text) } }

class MessageQueue {
    private val channel = Channel<UiMessage>(Channel.BUFFERED)
    val flow: Flow<UiMessage> = channel.receiveAsFlow()

    fun show(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        channel.trySend(UiMessage(text, actionLabel, onAction))
    }
}

@Composable
fun ShowMessages(queue: MessageQueue) {
    LaunchedEffect(queue) { queue.flow.collect { Quarry.core.ctx.ui.showMessage(it.text) } }
}
