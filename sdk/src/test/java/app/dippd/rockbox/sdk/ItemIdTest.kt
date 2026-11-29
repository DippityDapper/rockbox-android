package app.dippd.rockbox.sdk

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ItemIdTest {
    @Test
    fun `text form round trips`() {
        val id = ItemId(Kind.TRACK, "navidrome", "4d86", "rvMiow")
        assertEquals("t:navidrome:4d86:rvMiow", id.toString())
        assertEquals(id, ItemId.parse(id.toString()))
    }

    @Test
    fun `keys may contain colons`() {
        val id = ItemId(Kind.ALBUM, "local", "device", "content://media/1:2")
        assertEquals(id, ItemId.parse(id.toString()))
    }

    @Test
    fun `bad text is rejected`() {
        assertNull(ItemId.parse("song:abc"))
        assertNull(ItemId.parse("x:navidrome:c:k"))
        assertNull(ItemId.parse("t::c:k"))
        assertNull(ItemId.parse("t:navidrome:c:"))
    }

    @Test
    fun `tracks serialize with their kind codes`() {
        val track = Track(ItemId(Kind.TRACK, "navidrome", "c", "k"), "Comics", artists = listOf(Ref(null, "Caravan Palace")))
        val text = Json.encodeToString(Track.serializer(), track)
        assertEquals(track, Json.decodeFromString(Track.serializer(), text))
        assertEquals("Caravan Palace", track.artistLine)
    }

    @Test
    fun `artwork text round trips`() {
        val art = Artwork("navidrome", "c", "mf-123_abc")
        assertEquals(art, Artwork.parse(art.toString()))
    }
}
