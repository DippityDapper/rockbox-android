package app.dippd.rockbox.quarry.data

import kotlinx.coroutines.CompletableDeferred

class SharedLoad<K : Any, V : Any> {
    private var key: K? = null
    private var value: V? = null
    private var running: CompletableDeferred<V?>? = null

    suspend fun get(k: K, load: suspend () -> V?): V? {
        val (waiter, mine) = synchronized(this) {
            if (key != k) {
                key = k
                value = null
                running = null
            }
            value?.let { return it }
            running?.let { return@synchronized it to false }
            CompletableDeferred<V?>().also { running = it } to true
        }
        if (!mine) return waiter.await()
        val result = try {
            load()
        } catch (e: Throwable) {
            synchronized(this) { if (running === waiter) running = null }
            waiter.complete(null)
            throw e
        }
        synchronized(this) {
            if (running === waiter) {
                running = null
                if (key == k && result != null) value = result
            }
        }
        waiter.complete(result)
        return result
    }

    fun clear() = synchronized(this) {
        key = null
        value = null
        running = null
    }
}
