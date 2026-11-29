package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.SubsonicApi
import app.dippd.rockbox.navidrome.api.SubsonicAuthInterceptor
import app.dippd.rockbox.navidrome.api.SubsonicCredentials
import app.dippd.rockbox.navidrome.api.SubsonicException
import app.dippd.rockbox.navidrome.api.SubsonicRepository
import app.dippd.rockbox.navidrome.api.SubsonicUrls
import app.dippd.rockbox.navidrome.api.createService
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.Capability
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.LibrarySource
import app.dippd.rockbox.sdk.NotFoundException
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.PageOf
import app.dippd.rockbox.sdk.PlaylistEdit
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.Quality
import app.dippd.rockbox.sdk.Shelf
import app.dippd.rockbox.sdk.StreamContext
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.okhttp.okHttp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.concurrent.ConcurrentHashMap

class NavidromeSource(private val ctx: PluginContext) : LibrarySource {
    override val id = SOURCE
    override val name = "Navidrome"

    class Client(val url: String, val credentials: SubsonicCredentials, val repo: SubsonicRepository) {
        val urls = SubsonicUrls { url }
        val serverKey: String = Integer.toHexString(url.hashCode())

        fun signed(raw: String): String = SubsonicAuthInterceptor.withAuth(raw.toHttpUrl(), credentials).toString()
    }

    private val clients = ConcurrentHashMap<String, Client>()
    private val snapshots = ConcurrentHashMap<String, LibrarySnapshot>()

    fun forget(connection: String) {
        clients.remove(connection)
        snapshots.remove(connection)
    }

    fun client(connection: String): Client {
        clients[connection]?.let { return it }
        val c = ctx.connections.get(connection) ?: throw NotFoundException("This server connection is gone")
        val url = (c.config["url"] as? JsonPrimitive)?.content ?: throw IllegalStateException("No server address")
        val secrets = ctx.connections.secrets(connection)
        val creds = SubsonicCredentials(
            secrets["username"] ?: (c.config["username"] as? JsonPrimitive)?.content ?: "",
            secrets["salt"] ?: throw IllegalStateException("Signed out of ${c.name}. Sign in again in Settings › Connections."),
            secrets["token"] ?: throw IllegalStateException("Signed out of ${c.name}. Sign in again in Settings › Connections."),
        )
        val http = ctx.okHttp.newBuilder().addInterceptor(SubsonicAuthInterceptor { creds }).build()
        val api = createService(url, http, SubsonicApi::class.java)
        return Client(url, creds, SubsonicRepository { api }).also { clients[connection] = it }
    }

    private fun repo(connection: String) = client(connection).repo

    private suspend fun <T> call(block: suspend () -> T): T = try {
        block()
    } catch (e: SubsonicException) {
        if (e.code == 70) throw NotFoundException(e.message) else throw e
    }

    override fun capabilities(connection: String) = setOf(
        Capability.BROWSE, Capability.SEARCH, Capability.STREAM, Capability.DOWNLOAD, Capability.LIKE,
        Capability.RATE, Capability.PLAYLISTS, Capability.STATS, Capability.LYRICS,
    )

    override suspend fun ping(connection: String): Boolean {
        repo(connection).ping()
        return true
    }

    private fun folder(connection: String, key: String, title: String) = Collection(id(Kind.FOLDER, connection, key), title)

    override suspend fun roots(connection: String): List<Collection> = listOf(
        folder(connection, Folders.PLAYLISTS, "Playlists"),
        folder(connection, Folders.ARTISTS, "Artists"),
        folder(connection, Folders.ALBUMS, "Albums"),
        folder(connection, Folders.SONGS, "Songs"),
        folder(connection, Folders.GENRES, "Genres"),
        folder(connection, Folders.LIKED, "Liked songs"),
        folder(connection, Folders.RECENT, "Recently played"),
    )

    override suspend fun home(connection: String): List<Shelf> = coroutineScope {
        val repo = repo(connection)
        fun shelf(type: String, title: String) = async {
            runCatching { repo.albumList(type, 20) }.getOrNull()?.let { albums ->
                Shelf(type, title, albums.map { it.toCollection(connection) }, id(Kind.FOLDER, connection, type))
            }
        }
        listOf(
            shelf(Folders.RECENT, "Jump back in"),
            shelf(Folders.NEWEST, "Recently added"),
            shelf(Folders.FREQUENT, "Most played"),
            shelf(Folders.RANDOM, "Something different"),
        ).mapNotNull { it.await() }.filter { it.items.isNotEmpty() }
    }

    override suspend fun browse(id: ItemId, page: Page): PageOf<Item> = call {
        val c = id.connection
        val repo = repo(c)
        when (id.kind) {
            Kind.FOLDER -> when (id.key) {
                Folders.PLAYLISTS -> PageOf(repo.playlists().map { it.toCollection(c) })
                Folders.ARTISTS -> {
                    val all = repo.artists().flatMap { it.artist }.map { it.toCollection(c) }
                    slice(all, page)
                }
                Folders.ALBUMS -> albumPage(repo.albumList("alphabeticalByName", page.size, page.offset).map { it.toCollection(c) }, page)
                Folders.SONGS -> {
                    val songs = repo.search("", songCount = page.size, songOffset = page.offset, artistCount = 0, albumCount = 0).song
                    PageOf(songs.map { it.toTrack(c) }, songs.size >= page.size)
                }
                Folders.GENRES -> PageOf(repo.genres().sortedByDescending { it.songCount }.map { it.toCollection(c) })
                Folders.LIKED -> PageOf(repo.starred().song.map { it.toTrack(c) })
                Folders.RANDOM_SONGS -> PageOf(repo.randomSongs(page.size.coerceAtMost(500)).map { it.toTrack(c) })
                Folders.NEWEST, Folders.FREQUENT, Folders.RECENT, Folders.RANDOM, "highest", "starred" ->
                    albumPage(repo.albumList(id.key, page.size, page.offset).map { it.toCollection(c) }, page)
                else -> PageOf(emptyList())
            }
            Kind.ALBUM -> PageOf(repo.album(id.key).song.map { it.toTrack(c) })
            Kind.ARTIST -> coroutineScope {
                val artist = repo.artist(id.key)
                val top = async { runCatching { repo.topSongs(artist.name, 10) }.getOrDefault(emptyList()) }
                PageOf(top.await().map { it.toTrack(c) } + artist.album.map { it.toCollection(c) })
            }
            Kind.PLAYLIST -> PageOf(repo.playlist(id.key).entry.map { it.toTrack(c) })
            Kind.GENRE -> albumPage(repo.albumList("byGenre", page.size, page.offset, genre = id.key).map { it.toCollection(c) }, page)
            Kind.TRACK -> PageOf(listOf(repo.song(id.key).toTrack(c)))
        }
    }

    private fun albumPage(items: List<Collection>, page: Page) = PageOf<Item>(items, items.size >= page.size)

    private fun slice(all: List<Item>, page: Page): PageOf<Item> {
        val from = page.offset.coerceIn(0, all.size)
        val to = (page.offset + page.size).coerceIn(from, all.size)
        return PageOf(all.subList(from, to), to < all.size)
    }

    override suspend fun item(id: ItemId): Item? = call {
        val c = id.connection
        val repo = repo(c)
        when (id.kind) {
            Kind.TRACK -> repo.song(id.key).toTrack(c)
            Kind.ALBUM -> repo.album(id.key).let { it.asAlbum().toCollection(c).copy(count = it.song.size) }
            Kind.ARTIST -> coroutineScope {
                val artist = async { repo.artist(id.key) }
                val info = async { runCatching { repo.artistInfo(id.key) }.getOrNull() }
                val base = artist.await().toCollection(c)
                val bio = info.await()?.biography?.replace(Regex("<[^>]*>"), "")?.trim()
                base.copy(extras = kotlinx.serialization.json.JsonObject(base.extras + listOfNotNull(bio?.let { "biography" to JsonPrimitive(it) }).toMap()))
            }
            Kind.PLAYLIST -> repo.playlist(id.key).toCollection(c)
            Kind.GENRE -> Collection(id, id.key)
            Kind.FOLDER -> roots(c).firstOrNull { it.id == id } ?: when (id.key) {
                Folders.NEWEST -> Collection(id, "Recently added")
                Folders.FREQUENT -> Collection(id, "Most played")
                Folders.RANDOM -> Collection(id, "Random albums")
                Folders.RANDOM_SONGS -> Collection(id, "Random songs")
                else -> null
            }
        }
    }

    override suspend fun search(connection: String, query: String, page: Page): PageOf<Item> = call {
        val r = repo(connection).search(query, songCount = page.size, songOffset = page.offset, artistCount = if (page.offset == 0) 10 else 0, albumCount = if (page.offset == 0) 10 else 0)
        PageOf(r.artist.map { it.toCollection(connection) } + r.album.map { it.toCollection(connection) } + r.song.map { it.toTrack(connection) }, r.song.size >= page.size)
    }

    override suspend fun stream(id: ItemId, context: StreamContext): StreamRequest {
        val client = client(id.connection)
        val bitrate = context.quality.maxKbps
        val format = context.quality.format.takeIf { bitrate > 0 }
        var url = client.urls.stream(id.key, bitrate, format)
        if (bitrate > 0) url += "&estimateContentLength=true"
        return StreamRequest.Http(client.signed(url), cacheKey = "song:${client.serverKey}:${id.key}:$bitrate:${format.orEmpty()}")
    }

    override suspend fun download(id: ItemId, quality: Quality): StreamRequest {
        val client = client(id.connection)
        val url = if (quality.maxKbps > 0) client.urls.stream(id.key, quality.maxKbps, quality.format) else client.urls.download(id.key)
        return StreamRequest.Http(client.signed(url))
    }

    override suspend fun artwork(art: Artwork, sizePx: Int): StreamRequest? {
        val client = runCatching { client(art.connection) }.getOrNull() ?: return null
        return StreamRequest.Http(client.signed(client.urls.coverArt(art.key, sizePx)))
    }

    override suspend fun setLiked(id: ItemId, liked: Boolean) = call {
        val repo = repo(id.connection)
        val songs = if (id.kind == Kind.TRACK) listOf(id.key) else emptyList()
        val albums = if (id.kind == Kind.ALBUM) listOf(id.key) else emptyList()
        val artists = if (id.kind == Kind.ARTIST) listOf(id.key) else emptyList()
        if (liked) repo.star(songs, albums, artists) else repo.unstar(songs, albums, artists)
    }

    override suspend fun rate(id: ItemId, stars: Int) = call { repo(id.connection).setRating(id.key, stars) }

    override suspend fun createPlaylist(connection: String, name: String, tracks: List<ItemId>): Collection? = call {
        repo(connection).createPlaylist(name, tracks.map { it.key })?.toCollection(connection)
    }

    override suspend fun editPlaylist(id: ItemId, edit: PlaylistEdit) = call {
        val repo = repo(id.connection)
        when (edit) {
            is PlaylistEdit.Add -> repo.updatePlaylist(id.key, add = edit.tracks.map { it.key })
            is PlaylistEdit.Remove -> repo.updatePlaylist(id.key, removeIndexes = edit.positions)
            is PlaylistEdit.Replace -> {
                val current = repo.playlist(id.key).entry.size
                repo.replacePlaylistSongs(id.key, current, edit.tracks.map { it.key })
            }
            is PlaylistEdit.Rename -> repo.updatePlaylist(id.key, name = edit.name, comment = edit.comment, public = edit.public)
        }
    }

    override suspend fun deletePlaylist(id: ItemId) = call { repo(id.connection).deletePlaylist(id.key) }

    override suspend fun statsSnapshot(connection: String): List<Track> {
        val snapshot = snapshots.getOrPut(connection) { LibrarySnapshot(ctx.filesDir, repo(connection), connection) }
        return snapshot.get()?.songs?.map { it.toTrack(connection) }.orEmpty()
    }
}
