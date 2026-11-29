package app.dippd.music.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueOrderTest {
    private class Queue(size: Int, seed: Int = 7) {
        val order = QueueOrder(Random(seed))
        var items = MutableList(size) { "s$it" }
        var current = 0

        val playing get() = items[current]

        fun shuffleOn() {
            val arrangement = order.shuffle(items.size, current)
            apply(arrangement)
        }

        fun shuffleOff() {
            apply(order.unshuffle(items.size))
        }

        fun start(list: List<String>, startIndex: Int) {
            val arrangement = order.start(list.size, startIndex)
            items = arrangement.map { list[it] }.toMutableList()
            current = 0
        }

        fun playNext(vararg new: String) {
            order.inserted(current + 1, new.size)
            items.addAll(current + 1, new.toList())
        }

        fun addToQueue(vararg new: String) {
            order.inserted(items.size, new.size)
            items.addAll(new.toList())
        }

        fun remove(index: Int) {
            val playingNow = playing
            order.removed(index, index + 1)
            items.removeAt(index)
            current = items.indexOf(playingNow)
        }

        fun move(from: Int, to: Int) {
            val playingNow = playing
            order.moved(from, from + 1, to)
            items.add(to, items.removeAt(from))
            current = items.indexOf(playingNow)
        }

        private fun apply(arrangement: List<Int>) {
            val playingNow = playing
            items = arrangement.map { items[it] }.toMutableList()
            current = items.indexOf(playingNow)
        }
    }

    @Test
    fun shufflingPutsTheCurrentSongFirstAndKeepsEverySong() {
        val q = Queue(20)
        q.current = 5
        q.shuffleOn()
        assertEquals("s5", q.items.first())
        assertEquals(0, q.current)
        assertEquals((0 until 20).map { "s$it" }.toSet(), q.items.toSet())
        assertTrue(q.order.shuffled)
    }

    @Test
    fun unshufflingRestoresTheOriginalOrderAndKeepsPlaying() {
        val q = Queue(12)
        q.current = 3
        q.shuffleOn()
        q.current = 4
        val playing = q.playing
        q.shuffleOff()
        assertEquals((0 until 12).map { "s$it" }, q.items)
        assertEquals(playing, q.playing)
        assertFalse(q.order.shuffled)
    }

    @Test
    fun playNextWhileShuffledComesRightAfterTheCurrentSong() {
        val q = Queue(10)
        q.current = 2
        q.shuffleOn()
        q.playNext("a", "b")
        assertEquals(listOf("s2", "a", "b"), q.items.take(3))
        q.shuffleOff()
        assertEquals(listOf("s0", "s1", "s2", "a", "b", "s3"), q.items.take(6))
    }

    @Test
    fun addToQueueWhileShuffledGoesToTheEnd() {
        val q = Queue(8)
        q.shuffleOn()
        q.addToQueue("x")
        assertEquals("x", q.items.last())
        q.shuffleOff()
        assertEquals((0 until 8).map { "s$it" } + "x", q.items)
    }

    @Test
    fun removingAndMovingWhileShuffledKeepTheOriginalOrderOfTheRest() {
        val q = Queue(10)
        q.shuffleOn()
        val gone = q.items[4]
        q.remove(4)
        q.move(6, 2)
        q.shuffleOff()
        assertEquals((0 until 10).map { "s$it" } - gone, q.items)
    }

    @Test
    fun aNewQueueWhileShuffledStartsWithTheChosenSong() {
        val q = Queue(0)
        q.order.shuffle(0, 0)
        val list = (0 until 15).map { "n$it" }
        q.start(list, 9)
        assertEquals("n9", q.items.first())
        assertEquals(list.toSet(), q.items.toSet())
        q.shuffleOff()
        assertEquals(list, q.items)
    }

    @Test
    fun replacingASongKeepsItsPlace() {
        val q = Queue(6)
        q.shuffleOn()
        val old = q.items[3]
        q.order.replaced(3, 4, 1)
        q.items[3] = "r"
        q.shuffleOff()
        assertEquals((0 until 6).map { "s$it" }.map { if (it == old) "r" else it }, q.items)
    }

    @Test
    fun savedRanksSurviveARestart() {
        val q = Queue(9)
        q.current = 4
        q.shuffleOn()
        val keep = (0 until 9).filter { it != 2 }
        val ranks = q.order.ranksFor(keep)!!
        val restored = QueueOrder(Random(1))
        restored.restore(true, ranks, keep.size)
        val saved = keep.map { q.items[it] }
        val back = restored.unshuffle(saved.size).map { saved[it] }
        assertEquals((0 until 9).map { "s$it" } - q.items[2], back)
    }

    @Test
    fun badSavedRanksFallBackToTheSavedOrder() {
        val order = QueueOrder()
        order.restore(true, listOf(0, 0, 1), 3)
        assertEquals(listOf(0, 1, 2), order.unshuffle(3))
        order.restore(false, listOf(2, 1, 0), 3)
        assertNull(order.ranksFor(listOf(0, 1, 2)))
    }

    @Test
    fun ensureRepairsAQueueChangedBehindItsBack() {
        val order = QueueOrder(Random(3))
        order.shuffle(5, 0)
        order.ensure(7)
        assertEquals(7, order.unshuffle(7).toSet().size)
        order.shuffle(7, 0)
        order.ensure(4)
        assertEquals((0 until 4).toSet(), order.unshuffle(4).toSet())
    }
}
