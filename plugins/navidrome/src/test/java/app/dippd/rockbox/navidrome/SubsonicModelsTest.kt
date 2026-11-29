package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.NavJson as AppJson
import app.dippd.rockbox.navidrome.api.SubsonicException
import app.dippd.rockbox.navidrome.api.SubsonicEnvelope
import app.dippd.rockbox.navidrome.api.SubsonicRepository.Companion.unwrap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SubsonicModelsTest {
    private fun decode(text: String) = AppJson.decodeFromString(SubsonicEnvelope.serializer(), text)

    @Test
    fun `getArtists index decodes`() {
        val r = decode(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","serverVersion":"0.58.0","openSubsonic":true,
               "artists":{"ignoredArticles":"The","index":[{"name":"C","artist":[{"id":"ar1","name":"Caravan Palace","albumCount":4,"coverArt":"ar-ar1"}]}]}}}""",
        ).unwrap()
        assertEquals("Caravan Palace", r.artists!!.index.single().artist.single().name)
    }

    @Test
    fun `getAlbum songs decode with Navidrome ids`() {
        val album = decode(
            """{"subsonic-response":{"status":"ok","version":"1.16.1","album":{"id":"al1","name":"Robot Face","artist":"Caravan Palace",
               "coverArt":"al-al1","songCount":2,"song":[
                 {"id":"s1","title":"Lone Digger","album":"Robot Face","artist":"Caravan Palace","track":2,"duration":233,"suffix":"m4a","coverArt":"mf-s1"},
                 {"id":"s2","title":"Midnight","track":3}
               ]}}}""",
        ).unwrap().album!!
        assertEquals(listOf("s1", "s2"), album.song.map { it.id })
        assertEquals(233, album.song[0].duration)
    }

    @Test
    fun `status failed becomes a SubsonicException`() {
        val envelope = decode("""{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":40,"message":"Wrong username or password"}}}""")
        val e = assertThrows(SubsonicException::class.java) { envelope.unwrap() }
        assertEquals(40, e.code)
        assertEquals("Wrong username or password", e.message)
    }
}
