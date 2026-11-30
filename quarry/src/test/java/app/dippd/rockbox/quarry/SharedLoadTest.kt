package app.dippd.rockbox.quarry

import app.dippd.rockbox.quarry.data.SharedLoad
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedLoadTest {
    @Test
    fun callersAtTheSameTimeShareOneRequest() = runTest {
        val load = SharedLoad<String, String>()
        var calls = 0
        val gate = CompletableDeferred<Unit>()
        val first = async { load.get("c1") { calls++; gate.await(); "sources" } }
        val second = async { load.get("c1") { calls++; "other" } }
        runCurrent()
        gate.complete(Unit)
        assertEquals("sources", first.await())
        assertEquals("sources", second.await())
        assertEquals("sources", load.get("c1") { calls++; "again" })
        assertEquals(1, calls)
    }

    @Test
    fun anotherConnectionLoadsAgain() = runTest {
        val load = SharedLoad<String, String>()
        assertEquals("one", load.get("c1") { "one" })
        assertEquals("two", load.get("c2") { "two" })
        assertEquals("three", load.get("c1") { "three" })
    }

    @Test
    fun failuresAreNotKept() = runTest {
        val load = SharedLoad<String, String>()
        assertNull(load.get("c1") { null })
        assertTrue(runCatching { load.get("c1") { error("offline") } }.isFailure)
        assertEquals("ok", load.get("c1") { "ok" })
    }

    @Test
    fun clearingForgetsTheValue() = runTest {
        val load = SharedLoad<String, String>()
        load.get("c1") { "old" }
        load.clear()
        assertEquals("new", load.get("c1") { "new" })
    }
}
