package app.dippd.music.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.dippd.music.data.AppJson
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Track

object MediaItems {
    const val TRACK_SCHEME = "rbtrack"
    const val PREVIEW_SCHEME = "rbpreview"
    const val EXTRA_TRACK = "track_json"
    const val PREVIEW_PREFIX = "preview:"

    @Volatile
    var artworkUri: (Artwork, Int) -> Uri? = { _, _ -> null }

    fun trackUri(id: ItemId): Uri = Uri.Builder().scheme(TRACK_SCHEME).opaquePart(id.toString()).build()

    fun track(track: Track): MediaItem {
        val uri = trackUri(track.id)
        val extras = Bundle().apply { putString(EXTRA_TRACK, AppJson.encodeToString(Track.serializer(), track)) }
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artistLine.ifBlank { null })
                    .setAlbumTitle(track.album?.name)
                    .setAlbumArtist(track.albumArtist)
                    .setTrackNumber(track.trackNo)
                    .setDiscNumber(track.discNo)
                    .setRecordingYear(track.year)
                    .setGenre(track.genres.firstOrNull())
                    .setDurationMs(track.durationMs)
                    .setArtworkUri(track.artwork?.let { artworkUri(it, 600) })
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setExtras(extras)
                    .build(),
            )
            .build()
    }

    fun tracks(tracks: List<Track>): List<MediaItem> = tracks.map { track(it) }

    fun trackOf(item: MediaItem?): Track? = item?.mediaMetadata?.extras?.getString(EXTRA_TRACK)?.let { decodeTrack(it) }

    fun decodeTrack(json: String): Track? = runCatching { AppJson.decodeFromString(Track.serializer(), json) }.getOrNull()

    fun idOf(item: MediaItem?): ItemId? = item?.mediaId?.let { ItemId.parse(it) }

    fun preview(token: String, title: String, subtitle: String, artworkUrl: String?): MediaItem {
        val uri = Uri.Builder().scheme(PREVIEW_SCHEME).opaquePart(token).build()
        return MediaItem.Builder()
            .setMediaId("$PREVIEW_PREFIX$token")
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(subtitle)
                    .setAlbumTitle("Preview")
                    .setArtworkUri(artworkUrl?.let(Uri::parse))
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build(),
            )
            .build()
    }
}
