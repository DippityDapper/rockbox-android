package app.dippd.music.player

import androidx.media3.common.Player
import app.dippd.music.data.AppJson
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Ref
import app.dippd.rockbox.sdk.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QueueStoreTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun track(key: String, title: String) =
        Track(id = ItemId(Kind.TRACK, "navidrome", "c1", key), title = title, artists = listOf(Ref(null, "Artist \"$key\"")))

    private val tracks = listOf(track("1", "One"), track("2", "Two, with a comma"), track("3", "Three {braces}"))

    private fun snapshot(stamp: Long, order: List<Int>? = null) = QueueStore.Snapshot(
        tracks = tracks.map { AppJson.encodeToString(Track.serializer(), it) },
        kept = intArrayOf(0, 2, 5),
        shuffle = order != null,
        repeatMode = Player.REPEAT_MODE_ALL,
        order = order,
        stamp = stamp,
    )

    @Test
    fun fullSaveRoundTrips() {
        val store = QueueStore(dir.root)
        store.writeFull(snapshot(7, order = listOf(2, 0, 1)), QueueStore.Position(1, 42_000))
        val loaded = store.load()!!
        assertEquals(tracks, loaded.tracks)
        assertEquals(1, loaded.index)
        assertEquals(42_000, loaded.positionMs)
        assertEquals(true, loaded.shuffle)
        assertEquals(Player.REPEAT_MODE_ALL, loaded.repeatMode)
        assertEquals(listOf(2, 0, 1), loaded.order)
        assertEquals(7, loaded.stamp)
    }

    @Test
    fun positionSavesOverrideOnlyTheirOwnQueue() {
        val store = QueueStore(dir.root)
        val first = snapshot(7)
        store.writeFull(first, QueueStore.Position(0, 1_000))
        store.writePosition(first, QueueStore.Position(2, 9_000))
        assertEquals(2, store.load()!!.index)
        assertEquals(9_000, store.load()!!.positionMs)

        store.writePosition(snapshot(8), QueueStore.Position(1, 5_000))
        assertEquals(0, store.load()!!.index)
        assertEquals(1_000, store.load()!!.positionMs)
    }

    @Test
    fun positionsMapToSavedSongs() {
        val store = QueueStore(dir.root)
        val s = snapshot(1)
        assertEquals(QueueStore.Position(1, 300), store.position(s, 2, 300))
        assertEquals(QueueStore.Position(2, 0), store.position(s, 5, -4))
        assertEquals(QueueStore.Position(0, 0), store.position(s, 3, 300))
    }

    @Test
    fun clearRemovesEverything() {
        val store = QueueStore(dir.root)
        val s = snapshot(3)
        store.writeFull(s, QueueStore.Position(0, 0))
        store.writePosition(s, QueueStore.Position(1, 10))
        store.clear()
        assertNull(store.load())
    }
}
