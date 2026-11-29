package app.dippd.music.ui.common

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity

@Composable
fun Modifier.swipeDownToClose(): Modifier {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return this
    val gesture = remember(dispatcher) { SwipeDownGesture(dispatcher) }
    val state = rememberDraggableState { gesture.move(it) }
    return this
        .onSizeChanged { gesture.height = it.height.coerceAtLeast(1).toFloat() }
        .nestedScroll(gesture.connection)
        .draggable(state, Orientation.Vertical, onDragStopped = { velocity -> gesture.end(velocity) })
}

private class SwipeDownGesture(private val dispatcher: OnBackPressedDispatcher) {
    var height = 1f
    private var dragY = 0f
    private var started = false

    fun move(delta: Float): Float {
        val next = (dragY + delta).coerceAtLeast(0f)
        if (!started && next <= 0f) return 0f
        val used = next - dragY
        dragY = next
        if (!started) {
            started = true
            dispatcher.dispatchOnBackStarted(event())
        }
        dispatcher.dispatchOnBackProgressed(event())
        return used
    }

    fun end(velocity: Float) {
        if (!started) return
        started = false
        val close = dragY / height > CLOSE_FRACTION || velocity > CLOSE_VELOCITY
        dragY = 0f
        if (close) dispatcher.onBackPressed() else dispatcher.dispatchOnBackCancelled()
    }

    private fun event() = BackEventCompat(0f, dragY, (dragY / height).coerceIn(0f, 1f), BackEventCompat.EDGE_NONE)

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (started && available.y < 0) Offset(0f, move(available.y)) else Offset.Zero

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (source == NestedScrollSource.UserInput && available.y > 0) Offset(0f, move(available.y)) else Offset.Zero

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!started) return Velocity.Zero
            end(available.y)
            return available
        }
    }

    private companion object {
        const val CLOSE_FRACTION = 0.25f
        const val CLOSE_VELOCITY = 1500f
    }
}
