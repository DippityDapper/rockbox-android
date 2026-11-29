package app.dippd.music.data

import app.dippd.music.data.migration.Legacy
import app.dippd.music.data.migration.QueueConversion
import app.dippd.music.player.SavedQueue
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MigrationTest {
    private val profile = "4d86635e-c771-4e98-8683-6c0a65321152"

    private val songJson = """{"id":"rvMiow","title":"Comics","album":"Robot Face","albumId":"al1","artist":"Caravan Palace","artistId":"ar1",
        "track":3,"discNumber":1,"year":2015,"genre":"Electro Swing","coverArt":"mf-rvMiow","duration":212,"suffix":"m4a","bitRate":256,
        "starred":"2026-11-01T00:00:00Z","userRating":4,"playCount":7,"replayGain":{"trackGain":-6.5},
        "artists":[{"id":"ar1","name":"Caravan Palace"}],"genres":[{"name":"Electro Swing"}],"somethingNew":true}"""

    @Test
    fun `songs become tracks on the profile's Navidrome connection`() {
        val track = Legacy.toTrack(Legacy.parse(songJson)!!, profile)
        assertEquals(ItemId(Kind.TRACK, "navidrome", profile, "rvMiow"), track.id)
        assertEquals("t:navidrome:$profile:rvMiow", track.id.toString())
        assertEquals("Comics", track.title)
        assertEquals("Caravan Palace", track.artistLine)
        assertEquals(ItemId(Kind.ALBUM, "navidrome", profile, "al1"), track.album?.id)
        assertEquals(212_000L, track.durationMs)
        assertEquals("navidrome:$profile:mf-rvMiow", track.artwork.toString())
        assertEquals(true, track.stats.liked)
        assertEquals(4, track.stats.rating)
        assertEquals(7L, track.stats.plays)
        assertEquals(-6.5f, track.replayGain?.trackGain)
        assertEquals("m4a", track.format?.suffix)
        assertEquals(listOf("Electro Swing"), track.genres)
    }

    @Test
    fun `keep rules map to collections`() {
        assertEquals("f:navidrome:$profile:liked", Legacy.ruleCollection(profile, "starred", null).toString())
        assertEquals("pl:navidrome:$profile:6ZD", Legacy.ruleCollection(profile, "playlist", "6ZD").toString())
        assertEquals("f:navidrome:$profile:newest", Legacy.ruleCollection(profile, "recently_added", null).toString())
        assertEquals("f:navidrome:$profile:random-songs", Legacy.ruleCollection(profile, "random_mix", null).toString())
        assertNull(Legacy.ruleCollection(profile, "playlist", null))
        assertNull(Legacy.ruleCollection(profile, "unknown", "x"))
    }

    @Test
    fun `the saved queue keeps its songs, position and order`() {
        val escaped = songJson.replace("\n", " ").replace("\"", "\\\"")
        val old = """{"items":[
            {"mediaId":"preview:yt:1","uri":"x","title":"Preview"},
            {"mediaId":"song:rvMiow","uri":"appsong:rvMiow","title":"Comics","songJson":"$escaped"},
            {"mediaId":"local:42","uri":"content://media/42","title":"Phone song","artist":"Me"}
        ],"index":1,"positionMs":61000,"shuffle":true,"repeatMode":2}"""
        val converted = QueueConversion.convert(old, profile)
        assertNotNull(converted)
        val queue = AppJson.decodeFromString(SavedQueue.serializer(), converted!!)
        assertEquals(2, queue.tracks.size)
        assertEquals("t:navidrome:$profile:rvMiow", queue.tracks[0].id.toString())
        assertEquals("t:local:device:42", queue.tracks[1].id.toString())
        assertEquals(0, queue.index)
        assertEquals(61000L, queue.positionMs)
        assertTrue(queue.shuffle)
        assertEquals(2, queue.repeatMode)
    }

    @Test
    fun `broken song json is skipped`() {
        assertNull(Legacy.parse("not json"))
        assertNull(QueueConversion.convert("""{"items":[{"mediaId":"song:x","songJson":"{"}]}""", profile))
    }
}
