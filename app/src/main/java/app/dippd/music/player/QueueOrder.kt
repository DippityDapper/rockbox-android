package app.dippd.music.player

import kotlin.random.Random

class QueueOrder(private val random: Random = Random.Default) {
    private var ranks: MutableList<Int>? = null

    val shuffled: Boolean get() = ranks != null

    fun shuffle(size: Int, current: Int): List<Int> {
        val base = ranks?.takeIf { it.size == size }
        val order = if (size == 0) emptyList() else {
            val first = current.coerceIn(0, size - 1)
            listOf(first) + (0 until size).filter { it != first }.shuffled(random)
        }
        ranks = order.map { base?.get(it) ?: it }.toMutableList()
        return order
    }

    fun unshuffle(size: Int): List<Int> {
        val r = ranks?.takeIf { it.size == size }
        ranks = null
        return if (r == null) List(size) { it } else (0 until size).sortedBy { r[it] }
    }

    fun start(size: Int, startIndex: Int): List<Int> {
        val order = if (startIndex in 0 until size) {
            listOf(startIndex) + (0 until size).filter { it != startIndex }.shuffled(random)
        } else {
            (0 until size).shuffled(random)
        }
        ranks = order.toMutableList()
        return order
    }

    fun inserted(index: Int, count: Int) {
        val r = ranks ?: return
        if (count <= 0) return
        val at = index.coerceIn(0, r.size)
        if (at == r.size) {
            val base = r.size
            r.addAll(List(count) { base + it })
            return
        }
        val after = if (at == 0) -1 else r[at - 1]
        for (i in r.indices) if (r[i] > after) r[i] += count
        r.addAll(at, List(count) { after + 1 + it })
    }

    fun removed(fromIndex: Int, toIndex: Int) {
        val r = ranks ?: return
        val from = fromIndex.coerceIn(0, r.size)
        val to = toIndex.coerceIn(from, r.size)
        if (from == to) return
        r.subList(from, to).clear()
        normalize(r)
    }

    fun moved(fromIndex: Int, toIndex: Int, newIndex: Int) {
        val r = ranks ?: return
        val from = fromIndex.coerceIn(0, r.size)
        val to = toIndex.coerceIn(from, r.size)
        if (from == to) return
        val moving = r.subList(from, to).toList()
        r.subList(from, to).clear()
        r.addAll(newIndex.coerceIn(0, r.size), moving)
    }

    fun replaced(fromIndex: Int, toIndex: Int, count: Int) {
        if (count == toIndex - fromIndex) return
        removed(fromIndex, toIndex)
        inserted(fromIndex, count)
    }

    fun ensure(size: Int) {
        val r = ranks ?: return
        when {
            r.size > size -> removed(size, r.size)
            r.size < size -> inserted(r.size, size - r.size)
        }
    }

    fun ranksFor(indices: List<Int>): List<Int>? {
        val r = ranks ?: return null
        val kept = indices.map { r.getOrNull(it) ?: return null }.toMutableList()
        normalize(kept)
        return kept
    }

    fun restore(shuffled: Boolean, saved: List<Int>?, size: Int) {
        ranks = when {
            !shuffled -> null
            saved != null && saved.size == size && saved.sorted() == List(size) { it } -> saved.toMutableList()
            else -> MutableList(size) { it }
        }
    }

    private fun normalize(r: MutableList<Int>) {
        r.indices.sortedBy { r[it] }.forEachIndexed { rank, i -> r[i] = rank }
    }
}
