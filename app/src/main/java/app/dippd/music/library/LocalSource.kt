package app.dippd.music.library

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.Capability
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.LibrarySource
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.PageOf
import app.dippd.rockbox.sdk.Ref
import app.dippd.rockbox.sdk.StreamContext
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LocalSource(private val context: Context) : LibrarySource {
    override val id = SOURCE
    override val name = "On this phone"

    private val mutex = Mutex()
    private var cache: List<Track>? = null
    private var cachedAt = 0L

    override fun capabilities(connection: String) = setOf(Capability.BROWSE, Capability.SEARCH, Capability.STREAM)

    override suspend fun roots(connection: String): List<Collection> = listOf(
        folder(Folders.SONGS, "Songs"),
        folder(Folders.ALBUMS, "Albums"),
        folder(Folders.ARTISTS, "Artists"),
    )

    suspend fun tracks(refresh: Boolean = false): List<Track> = mutex.withLock {
        val now = System.currentTimeMillis()
        val current = cache
        if (current != null && !refresh && now - cachedAt < CACHE_MS) return current
        val loaded = query()
        cache = loaded
        cachedAt = now
        loaded
    }

    fun invalidate() {
        cache = null
    }

    override suspend fun browse(id: ItemId, page: Page): PageOf<Item> {
        val all = tracks()
        val items: List<Item> = when (id.kind) {
            Kind.FOLDER -> when (id.key) {
                Folders.SONGS -> all
                Folders.ALBUMS -> albums(all)
                Folders.ARTISTS -> artists(all)
                else -> emptyList()
            }
            Kind.ALBUM -> all.filter { it.album?.id == id }.sortedWith(compareBy({ it.discNo ?: 1 }, { it.trackNo ?: Int.MAX_VALUE }, { it.title }))
            Kind.ARTIST -> {
                val tracks = all.filter { t -> t.artists.any { it.id == id } }
                albums(tracks) + tracks
            }
            else -> emptyList()
        }
        return items.page(page)
    }

    override suspend fun item(id: ItemId): Item? {
        val all = tracks()
        return when (id.kind) {
            Kind.TRACK -> all.firstOrNull { it.id == id }
            Kind.ALBUM -> albums(all).firstOrNull { it.id == id }
            Kind.ARTIST -> artists(all).firstOrNull { it.id == id }
            Kind.FOLDER -> roots(DEVICE).firstOrNull { it.id == id }
            else -> null
        }
    }

    override suspend fun search(connection: String, query: String, page: Page): PageOf<Item> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return PageOf(emptyList())
        val all = tracks()
        val tracks = all.filter { t -> t.title.lowercase().contains(q) || t.artistLine.lowercase().contains(q) || t.album?.name?.lowercase()?.contains(q) == true }
        val albums = albums(all).filter { it.title.lowercase().contains(q) }
        val artists = artists(all).filter { it.title.lowercase().contains(q) }
        return (artists + albums + tracks).page(page)
    }

    override suspend fun stream(id: ItemId, context: StreamContext): StreamRequest =
        StreamRequest.Local(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id.key.toLong()).toString())

    override suspend fun artwork(art: Artwork, sizePx: Int): StreamRequest? =
        StreamRequest.Local(ContentUris.withAppendedId(ALBUM_ART, art.key.toLong()).toString())

    private fun folder(key: String, title: String) = Collection(ItemId(Kind.FOLDER, SOURCE, DEVICE, key), title)

    private fun albums(tracks: List<Track>): List<Collection> =
        tracks.filter { it.album?.id != null }.groupBy { it.album!!.id!! }.map { (albumId, list) ->
            Collection(
                id = albumId,
                title = list[0].album?.name ?: "Unknown album",
                subtitle = list[0].artistLine.ifBlank { null },
                artwork = list[0].artwork,
                count = list.size,
                year = list[0].year,
                durationMs = list.sumOf { it.durationMs ?: 0 },
            )
        }.sortedBy { it.title.lowercase() }

    private fun artists(tracks: List<Track>): List<Collection> =
        tracks.flatMap { t -> t.artists.map { it to t } }.filter { it.first.id != null }.groupBy { it.first.id!! }.map { (artistId, list) ->
            Collection(id = artistId, title = list[0].first.name, artwork = list[0].second.artwork, count = list.size)
        }.sortedBy { it.title.lowercase() }

    private suspend fun query(): List<Track> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Track>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ARTIST_ID,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.ARTIST} COLLATE NOCASE, ${MediaStore.Audio.Media.ALBUM} COLLATE NOCASE, ${MediaStore.Audio.Media.TRACK}",
            )?.use { c ->
                while (c.moveToNext()) {
                    val mediaId = c.getLong(0)
                    val artist = c.getString(2)?.takeIf { it != MediaStore.UNKNOWN_STRING }
                    val artistId = c.getLong(3)
                    val album = c.getString(4)
                    val albumId = c.getLong(5)
                    val trackField = if (c.isNull(7)) null else c.getInt(7)
                    out += Track(
                        id = ItemId(Kind.TRACK, SOURCE, DEVICE, mediaId.toString()),
                        title = c.getString(1) ?: "Unknown",
                        artists = listOfNotNull(artist?.let { Ref(ItemId(Kind.ARTIST, SOURCE, DEVICE, artistId.toString()), it) }),
                        album = album?.let { Ref(ItemId(Kind.ALBUM, SOURCE, DEVICE, albumId.toString()), it) },
                        durationMs = c.getLong(6),
                        trackNo = trackField?.let { if (it >= 1000) it % 1000 else it },
                        discNo = trackField?.let { if (it >= 1000) it / 1000 else null },
                        year = if (c.isNull(8)) null else c.getInt(8).takeIf { it > 0 },
                        artwork = Artwork(SOURCE, DEVICE, albumId.toString()),
                        stats = app.dippd.rockbox.sdk.TrackStats(added = c.getLong(9) * 1000),
                    )
                }
            }
        }
        out
    }

    companion object {
        const val SOURCE = "local"
        const val DEVICE = "device"
        private const val CACHE_MS = 60_000L
        private val ALBUM_ART: Uri = Uri.parse("content://media/external/audio/albumart")

        fun contentUri(track: Track): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, track.id.key.toLong())
    }
}

fun <T> List<T>.page(page: Page): PageOf<T> {
    val from = page.offset.coerceIn(0, size)
    val to = (page.offset + page.size).coerceIn(from, size)
    return PageOf(subList(from, to), to < size)
}
