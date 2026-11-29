package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.Album
import app.dippd.rockbox.navidrome.api.Artist
import app.dippd.rockbox.navidrome.api.ArtistWithAlbums
import app.dippd.rockbox.navidrome.api.Genre
import app.dippd.rockbox.navidrome.api.Playlist
import app.dippd.rockbox.navidrome.api.Song
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.AudioFormat
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Ref
import app.dippd.rockbox.sdk.ReplayGain
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.TrackStats
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

const val SOURCE = "navidrome"

fun id(kind: Kind, connection: String, key: String) = ItemId(kind, SOURCE, connection, key)

private fun art(connection: String, coverArt: String?) = coverArt?.let { Artwork(SOURCE, connection, it) }

private fun instant(text: String?): Long? = text?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

private fun extras(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(
    pairs.mapNotNull { (k, v) ->
        when (v) {
            null -> null
            is String -> k to JsonPrimitive(v)
            is Boolean -> k to JsonPrimitive(v)
            is Number -> k to JsonPrimitive(v)
            else -> k to JsonPrimitive(v.toString())
        }
    }.toMap(),
)

fun Song.toTrack(connection: String): Track {
    val artistRefs = if (artists.isNotEmpty()) {
        artists.map { Ref(it.id?.let { a -> id(Kind.ARTIST, connection, a) }, it.name) }
    } else {
        listOfNotNull(artist?.let { Ref(artistId?.let { a -> id(Kind.ARTIST, connection, a) }, it) })
    }
    return Track(
        id = id(Kind.TRACK, connection, id),
        title = title,
        artists = artistRefs,
        album = album?.let { Ref(albumId?.let { a -> id(Kind.ALBUM, connection, a) }, it) },
        albumArtist = displayAlbumArtist,
        durationMs = duration?.let { it * 1000L },
        trackNo = track,
        discNo = discNumber,
        year = year,
        genres = genres.map { it.name }.ifEmpty { listOfNotNull(genre) },
        artwork = art(connection, coverArt),
        replayGain = replayGain?.let { ReplayGain(it.trackGain, it.albumGain, it.trackPeak, it.albumPeak, it.baseGain) },
        stats = TrackStats(plays = playCount, lastPlayed = instant(played), liked = starred != null, rating = userRating, added = instant(created)),
        format = AudioFormat(suffix, contentType, bitRate, size),
        extras = extras("starred" to starred),
    )
}

fun Album.toCollection(connection: String) = Collection(
    id = id(Kind.ALBUM, connection, id),
    title = name,
    subtitle = artist,
    artwork = art(connection, coverArt),
    count = songCount,
    year = year,
    owner = artist?.let { Ref(artistId?.let { a -> id(Kind.ARTIST, connection, a) }, it) },
    durationMs = duration?.let { it * 1000L },
    extras = extras("starred" to (starred != null), "genre" to genre),
)

fun Artist.toCollection(connection: String) = Collection(
    id = id(Kind.ARTIST, connection, id),
    title = name,
    subtitle = albumCount?.let { if (it == 1) "1 album" else "$it albums" },
    artwork = art(connection, coverArt),
    count = albumCount,
    extras = extras("starred" to (starred != null), "imageUrl" to artistImageUrl),
)

fun ArtistWithAlbums.toCollection(connection: String) = Collection(
    id = id(Kind.ARTIST, connection, id),
    title = name,
    subtitle = if (album.size == 1) "1 album" else "${album.size} albums",
    artwork = art(connection, coverArt),
    count = album.size,
    extras = extras("starred" to (starred != null), "imageUrl" to artistImageUrl),
)

fun Playlist.toCollection(connection: String) = Collection(
    id = id(Kind.PLAYLIST, connection, id),
    title = name,
    subtitle = owner?.let { "by $it" },
    artwork = art(connection, coverArt),
    count = songCount ?: entry.size.takeIf { it > 0 },
    owner = owner?.let { Ref(null, it) },
    durationMs = duration?.let { it * 1000L },
    readOnly = readonly,
    extras = extras("comment" to comment, "public" to public),
)

fun Genre.toCollection(connection: String) = Collection(
    id = id(Kind.GENRE, connection, name),
    title = name,
    subtitle = "${if (songCount == 1) "1 song" else "$songCount songs"} · ${if (albumCount == 1) "1 album" else "$albumCount albums"}",
    count = songCount,
)

fun Track.toSong(): Song = Song(
    id = id.key,
    title = title,
    artist = artists.firstOrNull()?.name,
    artistId = artists.firstOrNull()?.id?.key,
    album = album?.name,
    albumId = album?.id?.key,
    genre = genres.firstOrNull(),
    duration = durationMs?.let { (it / 1000).toInt() },
)
