package app.dippd.music.library

import app.dippd.music.data.db.DownloadEntity
import app.dippd.music.data.db.PlayEventEntity
import app.dippd.music.data.db.toJson
import app.dippd.music.data.db.trackFromJson
import app.dippd.music.player.SavedQueue
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Ref
import app.dippd.rockbox.sdk.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RekeyTest {
    private val rekey = Rekey("c1") { kind, key ->
        when {
            kind == Kind.GENRE || kind == Kind.FOLDER -> key
            key.startsWith("old") -> "new" + key.removePrefix("old")
            key.startsWith("mf-old") -> "mf-new" + key.removePrefix("mf-old")
            else -> key
        }
    }

    private fun id(kind: Kind, connection: String, key: String) = ItemId(kind, "navidrome", connection, key).toString()

    private fun song(connection: String, key: String) = Track(
        ItemId(Kind.TRACK, "navidrome", connection, key),
        "Song",
        artists = listOf(Ref(ItemId(Kind.ARTIST, "navidrome", connection, "artist1"), "Artist")),
        album = Ref(ItemId(Kind.ALBUM, "navidrome", connection, "oldAlbum"), "Album"),
        artwork = Artwork("navidrome", connection, "mf-old1_9"),
    )

    @Test
    fun tracksOnTheConnectionMove() {
        val t = rekey.track(song("c1", "old1"))
        assertEquals("new1", t.id.key)
        assertEquals("artist1", t.artists.single().id?.key)
        assertEquals("newAlbum", t.album?.id?.key)
        assertEquals("mf-new1_9", t.artwork?.key)
    }

    @Test
    fun otherConnectionsAndKindsStayPut() {
        val other = song("c2", "old1")
        assertEquals(other, rekey.track(other))
        assertEquals(id(Kind.GENRE, "c1", "oldRock"), rekey.id(id(Kind.GENRE, "c1", "oldRock")))
        assertEquals("not an id", rekey.id("not an id"))
    }

    @Test
    fun savedRowsAreRewritten() {
        val t = song("c1", "old7")
        val play = PlayEventEntity(
            connectionId = "c1", trackId = t.id.toString(), title = "Song", artist = "Artist", artistId = id(Kind.ARTIST, "c1", "artist1"),
            album = "Album", albumId = id(Kind.ALBUM, "c1", "oldAlbum"), artwork = "navidrome:c1:mf-old7_1", genre = null, durationSec = 200,
            playedAt = 5, trackJson = t.toJson(),
        )
        val moved = rekey.play(play)
        assertEquals(id(Kind.TRACK, "c1", "new7"), moved.trackId)
        assertEquals(id(Kind.ALBUM, "c1", "newAlbum"), moved.albumId)
        assertEquals(id(Kind.ARTIST, "c1", "artist1"), moved.artistId)
        assertEquals("navidrome:c1:mf-new7_1", moved.artwork)
        assertEquals("new7", trackFromJson(moved.trackJson)?.id?.key)
        assertEquals(play.playedAt, moved.playedAt)

        val download = DownloadEntity(trackId = t.id.toString(), connectionId = "c1", trackJson = t.toJson(), title = "Song", artist = null, album = null, albumId = null, artistId = null, artwork = null, path = "/x/old7.mp3")
        val d = rekey.download(download)
        assertEquals(id(Kind.TRACK, "c1", "new7"), d.trackId)
        assertEquals("/x/old7.mp3", d.path)
    }

    @Test
    fun unchangedRowsKeepTheirText() {
        val json = song("c2", "old1").toJson()
        assertSame(json, rekey.json(json))
        assertSame("garbage", rekey.json("garbage"))
    }

    @Test
    fun queueAndViewsMove() {
        val q = SavedQueue(tracks = listOf(song("c1", "old1"), song("c2", "old2")), index = 1, positionMs = 42)
        val moved = rekey.queue(q)
        assertEquals(listOf("new1", "old2"), moved.tracks.map { it.id.key })
        assertEquals(42L, moved.positionMs)
        val views = mapOf(id(Kind.PLAYLIST, "c1", "oldList") to 3, id(Kind.PLAYLIST, "c2", "oldList") to 4)
        assertEquals(mapOf(id(Kind.PLAYLIST, "c1", "newList") to 3, id(Kind.PLAYLIST, "c2", "oldList") to 4), rekey.views(views))
    }
}
