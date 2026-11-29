package app.dippd.music.data.migration

import app.dippd.music.data.AppJson
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.AudioFormat
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Ref
import app.dippd.rockbox.sdk.ReplayGain
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.TrackStats
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

const val NAVIDROME = "navidrome"

@Serializable
data class LegacyArtistRef(val id: String? = null, val name: String)

@Serializable
data class LegacyGenreRef(val name: String)

@Serializable
data class LegacyReplayGain(
    val trackGain: Float? = null,
    val albumGain: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
    val baseGain: Float? = null,
)

@Serializable
data class LegacySong(
    val id: String,
    val title: String,
    val album: String? = null,
    val albumId: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val track: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val coverArt: String? = null,
    val duration: Int? = null,
    val suffix: String? = null,
    val contentType: String? = null,
    val bitRate: Int? = null,
    val size: Long? = null,
    val starred: String? = null,
    val userRating: Int? = null,
    val playCount: Long? = null,
    val replayGain: LegacyReplayGain? = null,
    val artists: List<LegacyArtistRef> = emptyList(),
    val displayAlbumArtist: String? = null,
    val genres: List<LegacyGenreRef> = emptyList(),
)

object Legacy {
    fun trackId(connection: String, songId: String) = ItemId(Kind.TRACK, NAVIDROME, connection, songId)

    fun albumId(connection: String, id: String) = ItemId(Kind.ALBUM, NAVIDROME, connection, id)

    fun artistId(connection: String, id: String) = ItemId(Kind.ARTIST, NAVIDROME, connection, id)

    fun artwork(connection: String, coverArt: String) = Artwork(NAVIDROME, connection, coverArt)

    fun parse(json: String): LegacySong? = runCatching { AppJson.decodeFromString(LegacySong.serializer(), json) }.getOrNull()

    fun toTrack(song: LegacySong, connection: String): Track {
        val artistRefs = if (song.artists.isNotEmpty()) {
            song.artists.map { Ref(it.id?.let { id -> artistId(connection, id) }, it.name) }
        } else {
            listOfNotNull(song.artist?.let { Ref(song.artistId?.let { id -> artistId(connection, id) }, it) })
        }
        return Track(
            id = trackId(connection, song.id),
            title = song.title,
            artists = artistRefs,
            album = song.album?.let { Ref(song.albumId?.let { id -> albumId(connection, id) }, it) },
            albumArtist = song.displayAlbumArtist,
            durationMs = song.duration?.let { it * 1000L },
            trackNo = song.track,
            discNo = song.discNumber,
            year = song.year,
            genres = song.genres.map { it.name }.ifEmpty { listOfNotNull(song.genre) },
            artwork = song.coverArt?.let { artwork(connection, it) },
            replayGain = song.replayGain?.let { ReplayGain(it.trackGain, it.albumGain, it.trackPeak, it.albumPeak, it.baseGain) },
            stats = TrackStats(plays = song.playCount, liked = song.starred != null, rating = song.userRating),
            format = AudioFormat(song.suffix, song.contentType, song.bitRate, song.size),
            extras = JsonObject(listOfNotNull(song.starred?.let { "starred" to JsonPrimitive(it) }).toMap()),
        )
    }

    fun ruleCollection(connection: String, type: String, refId: String?): ItemId? = when (type) {
        "starred" -> ItemId(Kind.FOLDER, NAVIDROME, connection, "liked")
        "playlist" -> refId?.let { ItemId(Kind.PLAYLIST, NAVIDROME, connection, it) }
        "album" -> refId?.let { ItemId(Kind.ALBUM, NAVIDROME, connection, it) }
        "recently_added" -> ItemId(Kind.FOLDER, NAVIDROME, connection, "newest")
        "most_played" -> ItemId(Kind.FOLDER, NAVIDROME, connection, "frequent")
        "random_mix" -> ItemId(Kind.FOLDER, NAVIDROME, connection, "random-songs")
        else -> null
    }
}
