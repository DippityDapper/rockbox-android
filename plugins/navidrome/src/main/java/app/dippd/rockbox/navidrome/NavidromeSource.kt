package app.dippd.rockbox.navidrome

import android.content.Context
import android.net.ConnectivityManager
import app.dippd.rockbox.navidrome.api.Artist
import app.dippd.rockbox.navidrome.api.HistoryResult
import app.dippd.rockbox.navidrome.api.NavidromeHistory
import app.dippd.rockbox.navidrome.api.NowPlayingEntry
import app.dippd.rockbox.navidrome.api.ScrobbleOut
import app.dippd.rockbox.navidrome.api.Song
import app.dippd.rockbox.navidrome.api.Share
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
import app.dippd.rockbox.sdk.PlayHistory
import app.dippd.rockbox.sdk.PlayRecord
import app.dippd.rockbox.sdk.PlaylistEdit
import app.dippd.rockbox.sdk.PluginContext
import app.dippd.rockbox.sdk.Quality
import app.dippd.rockbox.sdk.Shelf
import app.dippd.rockbox.sdk.SignInRequiredException
import app.dippd.rockbox.sdk.StreamContext
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.Track
import app.dippd.rockbox.sdk.okhttp.okHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class NavidromeSource(private val ctx: PluginContext) : LibrarySource {
    override val id = SOURCE
    override val name = "Navidrome"

    class Client(val url: String, val credentials: SubsonicCredentials, val repo: SubsonicRepository, private val newIds: () -> Boolean = { false }) {
        val urls = SubsonicUrls { url }
        val serverKey: String = Integer.toHexString(url.hashCode())
        val profile: String = LibrarySnapshot.profile(url, credentials.username)

        private val artistsLock = Mutex()
        private var artists: Pair<Long, List<Artist>>? = null

        fun signed(raw: String): String {
            val url = raw.toHttpUrl()
            return SubsonicAuthInterceptor.withAuth(if (newIds()) NavidromeIds.upgrade(url) else url, credentials).toString()
        }

        suspend fun artists(fresh: Boolean): List<Artist> = artistsLock.withLock {
            val now = System.currentTimeMillis()
            artists?.takeIf { !fresh && now - it.first < ARTISTS_MAX_AGE_MS }?.second
                ?: repo.artists().flatMap { it.artist }.also { artists = now to it }
        }
    }

    private val clients = ConcurrentHashMap<String, Client>()
    private val snapshots = ConcurrentHashMap<String, LibrarySnapshot>()
    private val swept = AtomicBoolean(false)

    fun forget(connection: String) {
        clients.remove(connection)
        snapshots.remove(connection)
        ctx.scope.launch(Dispatchers.IO) {
            runCatching { LibrarySnapshot.deleteFiles(ctx.filesDir, connection, currentProfile(connection)) }
        }
    }

    suspend fun removed(connection: String) {
        clients.remove(connection)
        snapshots.remove(connection)
        withContext(Dispatchers.IO) { runCatching { LibrarySnapshot.deleteFiles(ctx.filesDir, connection) } }
    }

    private fun currentProfile(connection: String): String? {
        val c = ctx.connections.get(connection) ?: return null
        val url = (c.config["url"] as? JsonPrimitive)?.content ?: return null
        val user = ctx.connections.secrets(connection)["username"] ?: (c.config["username"] as? JsonPrimitive)?.content ?: return null
        return LibrarySnapshot.profile(url, user)
    }

    fun client(connection: String): Client {
        clients[connection]?.let { return it }
        val c = ctx.connections.get(connection) ?: throw NotFoundException("This server was removed.")
        val url = (c.config["url"] as? JsonPrimitive)?.content
            ?: throw SignInRequiredException(connection, "Sign in to ${c.name} again in Settings › Servers.")
        val secrets = ctx.connections.secrets(connection)
        val salt = secrets["salt"]
        val token = secrets["token"]
        if (salt == null || token == null) throw SignInRequiredException(connection, "Signed out of ${c.name}. Sign in again in Settings › Servers.")
        val creds = SubsonicCredentials(secrets["username"] ?: (c.config["username"] as? JsonPrimitive)?.content ?: "", salt, token)
        val http = ctx.okHttp.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                if (usesNewIds(connection)) chain.proceed(request.newBuilder().url(NavidromeIds.upgrade(request.url)).build()) else chain.proceed(request)
            }
            .addInterceptor(SubsonicAuthInterceptor { creds })
            .build()
        val api = createService(url, http, SubsonicApi::class.java)
        return Client(url, creds, SubsonicRepository { api }) { usesNewIds(connection) }.also { clients[connection] = it }
    }

    private val newIds = ConcurrentHashMap<String, Boolean>()
    private val idChecks = ConcurrentHashMap<String, Long>()
    private val rekeyLock = Mutex()

    override fun currentKey(connection: String, kind: Kind?, key: String): String =
        if (usesNewIds(connection)) NavidromeIds.canonicalKey(kind, key) else key

    fun usesNewIds(connection: String): Boolean = newIds.getOrPut(connection) { ctx.settings.string(NEW_IDS + connection) == "1" }

    suspend fun checkIds(connection: String): Boolean {
        idChecks[connection] = System.currentTimeMillis()
        val response = repo(connection).ping()
        if (NavidromeIds.usesCanonicalIds(response.type, response.serverVersion)) markNewIds(connection)
        return usesNewIds(connection)
    }

    private suspend fun markNewIds(connection: String) = rekeyLock.withLock {
        newIds[connection] = true
        ctx.settings.putString(NEW_IDS + connection, "1")
        if (ctx.settings.string(REKEYED + connection) == "1") return@withLock
        clients.remove(connection)
        snapshots.remove(connection)
        withContext(Dispatchers.IO) { runCatching { LibrarySnapshot.deleteFiles(ctx.filesDir, connection, currentProfile(connection)) } }
        ctx.library.rekey(connection) { kind, key -> NavidromeIds.canonicalKey(kind, key) }
        ctx.settings.putString(REKEYED + connection, "1")
        historyChanged.update { it + 1 }
    }

    private suspend fun recheckIds(connection: String): Boolean {
        if (usesNewIds(connection)) return false
        if (System.currentTimeMillis() - (idChecks[connection] ?: 0L) < RECHECK_MS) return false
        return try {
            checkIds(connection)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private fun repo(connection: String) = client(connection).repo

    private fun signInExpired(connection: String): SignInRequiredException {
        val name = ctx.connections.get(connection)?.name ?: "your server"
        return SignInRequiredException(connection, "Sign-in to $name expired. Sign in again in Settings › Servers.")
    }

    private suspend fun <T> call(connection: String, block: suspend () -> T): T = try {
        block()
    } catch (e: SubsonicException) {
        if (e.code == SubsonicException.NOT_FOUND && recheckIds(connection)) {
            try {
                block()
            } catch (again: SubsonicException) {
                throw translate(connection, again)
            }
        } else {
            throw translate(connection, e)
        }
    }

    private fun translate(connection: String, e: SubsonicException): Exception = when {
        e.code == SubsonicException.NOT_FOUND -> NotFoundException(e.message)
        e.rejectsSignIn -> signInExpired(connection)
        else -> e
    }

    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    override fun capabilities(connection: String) = setOf(
        Capability.BROWSE, Capability.SEARCH, Capability.STREAM, Capability.DOWNLOAD, Capability.LIKE,
        Capability.RATE, Capability.PLAYLISTS, Capability.STATS, Capability.LYRICS,
    )

    override suspend fun ping(connection: String): Boolean {
        call(connection) { repo(connection).ping() }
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

    override suspend fun home(connection: String): List<Shelf> = call(connection) {
        val repo = repo(connection)
        val outcomes = coroutineScope {
            HOME_SHELVES.map { (type, title) ->
                async {
                    try {
                        val albums = repo.albumList(type, 20).map { it.toCollection(connection) }
                        Result.success(Shelf(type, title, albums, id(Kind.FOLDER, connection, type)))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
            }.awaitAll()
        }
        homeShelves(outcomes)
    }

    override suspend fun browse(id: ItemId, page: Page): PageOf<Item> = call(id.connection) {
        val c = id.connection
        val client = client(c)
        val repo = client.repo
        when (id.kind) {
            Kind.FOLDER -> when (id.key) {
                Folders.PLAYLISTS -> PageOf(repo.playlists().map { it.toCollection(c) })
                Folders.ARTISTS -> slice(client.artists(fresh = page.offset == 0).map { it.toCollection(c) }, page)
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
            Kind.ARTIST -> {
                val artist = repo.artist(id.key)
                val top = withTimeoutOrNull(EXTRA_TIMEOUT_MS) { optional { repo.topSongs(artist.name, 10) } }.orEmpty()
                PageOf(top.map { it.toTrack(c) } + artist.album.map { it.toCollection(c) })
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

    override suspend fun item(id: ItemId): Item? = call(id.connection) {
        val c = id.connection
        val repo = repo(c)
        when (id.kind) {
            Kind.TRACK -> repo.song(id.key).toTrack(c)
            Kind.ALBUM -> repo.album(id.key).let { it.asAlbum().toCollection(c).copy(count = it.song.size) }
            Kind.ARTIST -> coroutineScope {
                val artist = async { repo.artist(id.key) }
                val info = async { withTimeoutOrNull(EXTRA_TIMEOUT_MS) { optional { repo.artistInfo(id.key) } } }
                val base = artist.await().toCollection(c)
                val bio = info.await()?.biography?.replace(Regex("<[^>]*>"), "")?.trim()?.takeIf { it.isNotEmpty() }
                base.copy(extras = JsonObject(base.extras + listOfNotNull(bio?.let { "biography" to JsonPrimitive(it) }).toMap()))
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

    override suspend fun search(connection: String, query: String, page: Page): PageOf<Item> = call(connection) {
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

    override suspend fun setLiked(id: ItemId, liked: Boolean) = call(id.connection) {
        val repo = repo(id.connection)
        val songs = if (id.kind == Kind.TRACK) listOf(id.key) else emptyList()
        val albums = if (id.kind == Kind.ALBUM) listOf(id.key) else emptyList()
        val artists = if (id.kind == Kind.ARTIST) listOf(id.key) else emptyList()
        if (liked) repo.star(songs, albums, artists) else repo.unstar(songs, albums, artists)
    }

    override suspend fun rate(id: ItemId, stars: Int) = call(id.connection) { repo(id.connection).setRating(id.key, stars) }

    override suspend fun createPlaylist(connection: String, name: String, tracks: List<ItemId>): Collection? = call(connection) {
        repo(connection).createPlaylist(name, tracks.map { it.key })?.toCollection(connection)
    }

    override suspend fun editPlaylist(id: ItemId, edit: PlaylistEdit) = call(id.connection) {
        val repo = repo(id.connection)
        when (edit) {
            is PlaylistEdit.Add -> repo.addToPlaylist(id.key, edit.tracks.map { it.key })
            is PlaylistEdit.Remove -> repo.removeFromPlaylist(id.key, edit.positions)
            is PlaylistEdit.Replace -> {
                val current = repo.playlist(id.key).entry.size
                repo.replacePlaylistSongs(id.key, current, edit.tracks.map { it.key })
            }
            is PlaylistEdit.Rename -> repo.updatePlaylist(id.key, name = edit.name, comment = edit.comment, public = edit.public)
        }
    }

    override suspend fun deletePlaylist(id: ItemId) = call(id.connection) { repo(id.connection).deletePlaylist(id.key) }

    suspend fun createShare(connection: String, keys: List<String>, description: String): Share? =
        call(connection) { repo(connection).createShare(keys, description) }

    suspend fun song(connection: String, key: String): Track = call(connection) { repo(connection).song(key).toTrack(connection) }

    suspend fun nowPlaying(connection: String): List<NowPlayingEntry> = call(connection) { repo(connection).nowPlaying() }

    private fun snapshotFor(connection: String): LibrarySnapshot {
        val client = client(connection)
        return snapshots.getOrPut(connection) {
            LibrarySnapshot(ctx.filesDir, client.repo, connection, client.profile, metered = { isMetered() })
        }
    }

    override suspend fun statsSnapshot(connection: String): List<Track> {
        sweepOnce(connection)
        return librarySongs(connection).map { track(connection, it) }
    }

    private suspend fun librarySongs(connection: String): List<Song> =
        snapshotFor(connection).get(notBefore = signedInAt(connection))?.songs.orEmpty()

    private suspend fun signedInAt(connection: String): Long {
        val secrets = ctx.connections.secrets(connection)
        secrets[SIGNED_IN_AT]?.let { return it.toLongOrNull() ?: 0L }
        val seed = secrets[SESSION_AT] ?: return 0L
        ctx.connections.setSecrets(connection, secrets + (SIGNED_IN_AT to seed))
        return seed.toLongOrNull() ?: 0L
    }

    private fun track(connection: String, song: Song): Track {
        val t = song.toTrack(connection)
        return if (usesNewIds(connection)) NavidromeIds.upgrade(t) else t
    }

    private val historyAvailable = ConcurrentHashMap<String, Boolean>()
    val historyChanged = MutableStateFlow(0)

    private fun baseUrl(connection: String): String? = (ctx.connections.get(connection)?.config?.get("url") as? JsonPrimitive)?.content

    fun hasHistorySession(connection: String): Boolean = ctx.connections.secrets(connection)[SESSION] != null

    suspend fun historyAvailable(connection: String): Boolean? {
        historyAvailable[connection]?.let { return it }
        val url = baseUrl(connection) ?: return false
        return NavidromeHistory(ctx.okHttp).available(url)?.also { historyAvailable[connection] = it }
    }

    override suspend fun playHistory(connection: String, fromMs: Long, toMs: Long): PlayHistory {
        val url = baseUrl(connection) ?: return PlayHistory.Unsupported
        val session = ctx.connections.secrets(connection)[SESSION]
            ?: return if (historyAvailable(connection) == true) PlayHistory.NeedsSignIn else PlayHistory.Unsupported
        return when (val r = NavidromeHistory(ctx.okHttp).fetch(url, session, fromMs / 1000, toMs / 1000)) {
            is HistoryResult.Ok -> {
                historyAvailable[connection] = true
                if (r.session != session && sessionStale(connection)) saveSession(connection, r.session)
                PlayHistory.Plays(playsFor(connection, r.scrobbles))
            }
            HistoryResult.Rejected -> {
                historyAvailable[connection] = true
                saveSession(connection, null)
                PlayHistory.NeedsSignIn
            }
            HistoryResult.Missing -> {
                historyAvailable[connection] = false
                PlayHistory.Unsupported
            }
        }
    }

    suspend fun keepHistorySession(connection: String) {
        val url = baseUrl(connection) ?: return
        val session = ctx.connections.secrets(connection)[SESSION] ?: return
        val now = System.currentTimeMillis() / 1000
        when (val r = NavidromeHistory(ctx.okHttp).fetch(url, session, now, now)) {
            is HistoryResult.Ok -> if (r.session != session && sessionStale(connection)) saveSession(connection, r.session)
            HistoryResult.Rejected -> saveSession(connection, null)
            HistoryResult.Missing -> historyAvailable[connection] = false
        }
    }

    private fun sessionStale(connection: String): Boolean {
        val at = ctx.connections.secrets(connection)[SESSION_AT]?.toLongOrNull() ?: 0L
        return System.currentTimeMillis() - at > SESSION_REFRESH_MS
    }

    private suspend fun saveSession(connection: String, session: String?) {
        val current = ctx.connections.secrets(connection)
        if (current.isEmpty()) return
        val next = if (session == null) current - SESSION - SESSION_AT else current + sessionSecrets(session)
        if (next != current) ctx.connections.setSecrets(connection, next)
        historyChanged.update { it + 1 }
    }

    private suspend fun playsFor(connection: String, scrobbles: List<ScrobbleOut>): List<PlayRecord> {
        if (scrobbles.isEmpty()) return emptyList()
        val known = librarySongs(connection).map { track(connection, it) }.associateBy { it.id.key }
        val missing = scrobbles.map { it.mediaFileId }.distinct().filter { it !in known }.take(MISSING_LOOKUPS)
        val fetched = HashMap<String, Track>()
        for (id in missing) {
            try {
                fetched[id] = repo(connection).song(id).toTrack(connection)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
        }
        val tracks = HashMap<String, Track>()
        return scrobbles.mapNotNull { s ->
            val track = tracks[s.mediaFileId] ?: (known[s.mediaFileId] ?: fetched[s.mediaFileId])?.also { tracks[s.mediaFileId] = it }
            track?.let { PlayRecord(it, s.submissionTime * 1000, true) }
        }
    }

    private fun sweepOnce(current: String) {
        val ids = ctx.connections.all.value.map { it.id }
        if (current !in ids || !swept.compareAndSet(false, true)) return
        ctx.scope.launch(Dispatchers.IO) { runCatching { LibrarySnapshot.deleteOrphans(ctx.filesDir, ids) } }
    }

    private fun isMetered(): Boolean = try {
        (ctx.android.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered == true
    } catch (e: Exception) {
        false
    }

    companion object {
        const val SESSION = "session"
        private const val NEW_IDS = "ids.new."
        private const val REKEYED = "ids.rekeyed."
        private const val RECHECK_MS = 60_000L
        const val SESSION_AT = "session_at"
        const val SIGNED_IN_AT = "signed_in_at"
        private const val SESSION_REFRESH_MS = 6 * 3_600_000L

        fun sessionSecrets(session: String): Map<String, String> = mapOf(SESSION to session, SESSION_AT to System.currentTimeMillis().toString())

        fun signedInNow(): Pair<String, String> = SIGNED_IN_AT to System.currentTimeMillis().toString()
        private const val MISSING_LOOKUPS = 50
        private const val ARTISTS_MAX_AGE_MS = 10 * 60_000L
        private const val EXTRA_TIMEOUT_MS = 3_000L

        private val HOME_SHELVES = listOf(
            Folders.RECENT to "Jump back in",
            Folders.NEWEST to "Recently added",
            Folders.FREQUENT to "Most played",
            Folders.RANDOM to "Something different",
        )

        internal fun homeShelves(outcomes: List<Result<Shelf>>): List<Shelf> {
            val failures = outcomes.mapNotNull { it.exceptionOrNull() }
            failures.firstOrNull { it is SubsonicException && it.rejectsSignIn }?.let { throw it }
            if (outcomes.isNotEmpty() && failures.size == outcomes.size) throw failures.first()
            return outcomes.mapNotNull { it.getOrNull() }.filter { it.items.isNotEmpty() }
        }
    }
}
