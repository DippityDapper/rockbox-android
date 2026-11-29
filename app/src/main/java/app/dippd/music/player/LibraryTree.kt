package app.dippd.music.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.dippd.music.data.db.DownloadDao
import app.dippd.music.library.LibraryService
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Mix
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.Track
import java.util.concurrent.ConcurrentHashMap

class LibraryTree(
    private val library: LibraryService,
    private val downloads: DownloadDao,
    private val artworkUri: (Artwork) -> Uri?,
    private val hasMixes: () -> Boolean = { false },
    private val mixes: suspend () -> List<Pair<String, Mix>> = { emptyList() },
) {
    private val mixCache = ConcurrentHashMap<String, Mix>()

    val root: MediaItem = folder(ROOT, "Rockbox", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    suspend fun children(parentId: String): List<MediaItem> = when (parentId) {
        ROOT -> buildList {
            add(folder(DOWNLOADED, "Downloaded", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED))
            add(folder(DEVICE, "On this phone", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED))
            if (hasMixes()) add(folder(MIXES, "Mixes", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS))
            library.roots().filter { it.id.key in AUTO_ROOTS }.forEach { add(browsable(it)) }
        }
        DOWNLOADED -> downloads.doneNow().mapNotNull { it.track() }.map { MediaItems.track(it) }
        DEVICE -> library.local.tracks().take(500).map { MediaItems.track(it) }
        MIXES -> loadMixes().map { (key, mix) -> mixItem(key, mix) }
        else -> if (parentId.startsWith(MIX_PREFIX)) {
            mix(parentId)?.tracks?.map { MediaItems.track(it) }.orEmpty()
        } else {
            val id = ItemId.parse(parentId) ?: return emptyList()
            library.browse(id, Page(0, 300)).items.map { toItem(it) }
        }
    }

    suspend fun item(mediaId: String): MediaItem? {
        if (mediaId.startsWith(MIX_PREFIX)) return mix(mediaId)?.let { mixItem(mediaId, it) }
        val id = ItemId.parse(mediaId) ?: return null
        return library.item(id)?.let { toItem(it) }
    }

    suspend fun search(query: String): List<MediaItem> =
        library.search(query, Page(0, 40)).items.filterIsInstance<Track>().map { MediaItems.track(it) }

    suspend fun expand(mediaIds: List<String>): Pair<List<MediaItem>, Int>? {
        val single = mediaIds.singleOrNull() ?: return null
        if (single.startsWith(MIX_PREFIX)) return mix(single)?.tracks?.takeIf { it.isNotEmpty() }?.let { MediaItems.tracks(it) to 0 }
        val id = ItemId.parse(single) ?: return null
        return when (id.kind) {
            Kind.TRACK -> {
                val track = library.item(id) as? Track ?: return null
                val album = track.album?.id
                val siblings = album?.let { runCatching { library.tracks(it) }.getOrNull() }.orEmpty()
                if (siblings.isNotEmpty()) MediaItems.tracks(siblings) to siblings.indexOfFirst { it.id == id }.coerceAtLeast(0)
                else listOf(MediaItems.track(track)) to 0
            }
            else -> library.tracks(id).takeIf { it.isNotEmpty() }?.let { MediaItems.tracks(it) to 0 }
        }
    }

    private suspend fun loadMixes(): List<Pair<String, Mix>> =
        mixes().map { (key, mix) -> (MIX_PREFIX + key) to mix }.also { list -> list.forEach { (key, mix) -> mixCache[key] = mix } }

    private suspend fun mix(key: String): Mix? = mixCache[key] ?: loadMixes().firstOrNull { it.first == key }?.second

    private fun mixItem(key: String, mix: Mix): MediaItem = MediaItem.Builder()
        .setMediaId(key)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(mix.title)
                .setSubtitle(mix.subtitle)
                .setArtworkUri((mix.artwork ?: mix.tracks.firstOrNull()?.artwork)?.let(artworkUri))
                .setIsBrowsable(true)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .build(),
        )
        .build()

    private fun toItem(item: Item): MediaItem = when (item) {
        is Track -> MediaItems.track(item)
        is Collection -> browsable(item)
    }

    private fun browsable(c: Collection): MediaItem {
        val type = when (c.id.kind) {
            Kind.ALBUM -> MediaMetadata.MEDIA_TYPE_ALBUM
            Kind.ARTIST -> MediaMetadata.MEDIA_TYPE_ARTIST
            Kind.PLAYLIST -> MediaMetadata.MEDIA_TYPE_PLAYLIST
            Kind.GENRE -> MediaMetadata.MEDIA_TYPE_GENRE
            else -> MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        }
        val playable = c.id.kind == Kind.ALBUM || c.id.kind == Kind.PLAYLIST
        return MediaItem.Builder()
            .setMediaId(c.id.toString())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(c.title)
                    .setSubtitle(c.subtitle)
                    .setArtworkUri(c.artwork?.let(artworkUri))
                    .setIsBrowsable(true)
                    .setIsPlayable(playable)
                    .setMediaType(type)
                    .setExtras(Bundle())
                    .build(),
            )
            .build()
    }

    private fun folder(id: String, title: String, type: Int): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false).setMediaType(type).build(),
        )
        .build()

    companion object {
        const val ROOT = "root"
        const val DOWNLOADED = "downloaded"
        const val DEVICE = "device"
        const val MIXES = "mixes"
        private const val MIX_PREFIX = "mix:"
        private val AUTO_ROOTS = setOf(Folders.PLAYLISTS, Folders.ALBUMS, Folders.ARTISTS, Folders.LIKED, Folders.RECENT)
    }
}
