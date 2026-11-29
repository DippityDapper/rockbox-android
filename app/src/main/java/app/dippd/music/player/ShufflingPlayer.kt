package app.dippd.music.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

@OptIn(UnstableApi::class)
class ShufflingPlayer(private val exo: ExoPlayer, private val order: QueueOrder = QueueOrder()) : ForwardingSimpleBasePlayer(exo) {
    init {
        exo.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(exo.mediaItemCount))
    }

    fun restore(items: List<MediaItem>, index: Int, positionMs: Long, shuffled: Boolean, ranks: List<Int>?) {
        exo.shuffleModeEnabled = false
        order.restore(false, null, 0)
        exo.setMediaItems(items, index, positionMs)
        if (!shuffled) return
        if (ranks == null) {
            shuffleModeEnabled = true
        } else {
            order.restore(true, ranks, items.size)
            exo.shuffleModeEnabled = true
        }
    }

    fun savedRanks(indices: List<Int>): List<Int>? {
        if (!exo.shuffleModeEnabled) return null
        order.ensure(exo.mediaItemCount)
        return order.ranksFor(indices)
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        if (shuffleModeEnabled == exo.shuffleModeEnabled) return Futures.immediateVoidFuture()
        val count = exo.mediaItemCount
        order.ensure(count)
        val arrangement = if (shuffleModeEnabled) order.shuffle(count, exo.currentMediaItemIndex) else order.unshuffle(count)
        arrange(arrangement)
        exo.shuffleModeEnabled = shuffleModeEnabled
        return Futures.immediateVoidFuture()
    }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        if (!exo.shuffleModeEnabled) return super.handleSetMediaItems(mediaItems, startIndex, startPositionMs)
        val arrangement = order.start(mediaItems.size, startIndex)
        val arranged = arrangement.map { mediaItems[it] }.toMutableList()
        val start = if (startIndex == C.INDEX_UNSET || arranged.isEmpty()) C.INDEX_UNSET else 0
        return super.handleSetMediaItems(arranged, start, startPositionMs)
    }

    override fun handleAddMediaItems(index: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        if (exo.shuffleModeEnabled) {
            order.ensure(exo.mediaItemCount)
            order.inserted(index, mediaItems.size)
        }
        return super.handleAddMediaItems(index, mediaItems)
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        if (exo.shuffleModeEnabled) {
            order.ensure(exo.mediaItemCount)
            order.removed(fromIndex, toIndex)
        }
        return super.handleRemoveMediaItems(fromIndex, toIndex)
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        if (exo.shuffleModeEnabled) {
            order.ensure(exo.mediaItemCount)
            order.moved(fromIndex, toIndex, newIndex)
        }
        return super.handleMoveMediaItems(fromIndex, toIndex, newIndex)
    }

    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        if (exo.shuffleModeEnabled) {
            order.ensure(exo.mediaItemCount)
            order.replaced(fromIndex, toIndex, mediaItems.size)
        }
        return super.handleReplaceMediaItems(fromIndex, toIndex, mediaItems)
    }

    private fun arrange(arrangement: List<Int>) {
        val count = exo.mediaItemCount
        if (count < 2 || arrangement.size != count || arrangement.withIndex().all { (i, v) -> i == v }) return
        val items = List(count) { exo.getMediaItemAt(it) }
        val current = exo.currentMediaItemIndex
        val at = arrangement.indexOf(current)
        if (current + 1 < count) exo.removeMediaItems(current + 1, count)
        if (current > 0) exo.removeMediaItems(0, current)
        if (at > 0) exo.addMediaItems(0, arrangement.subList(0, at).map { items[it] })
        if (at + 1 < count) exo.addMediaItems(at + 1, arrangement.subList(at + 1, count).map { items[it] })
    }
}
