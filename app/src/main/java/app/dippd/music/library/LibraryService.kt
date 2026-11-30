package app.dippd.music.library

import app.dippd.music.connections.ConnectionStore
import app.dippd.rockbox.sdk.Artwork
import app.dippd.rockbox.sdk.Capability
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Connection
import app.dippd.rockbox.sdk.HostLibrary
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.LibrarySource
import app.dippd.rockbox.sdk.Page
import app.dippd.rockbox.sdk.PageOf
import app.dippd.rockbox.sdk.PlaylistEdit
import app.dippd.rockbox.sdk.Quality
import app.dippd.rockbox.sdk.Shelf
import app.dippd.rockbox.sdk.SignInRequiredException
import app.dippd.rockbox.sdk.StreamContext
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

class NoSourceException(message: String) : Exception(message)

class LibraryService(
    private val connections: ConnectionStore,
    private val pluginSources: () -> Map<String, LibrarySource>,
    val local: LocalSource,
) : HostLibrary {
    lateinit var collections: LocalCollections
    lateinit var migrations: IdMigration
    var onRekeyed: () -> Unit = {}

    override val activeConnection: StateFlow<Connection?> get() = connections.active

    private val _changes = MutableSharedFlow<ItemId>(extraBufferCapacity = 32)
    val changes: SharedFlow<ItemId> = _changes.asSharedFlow()

    private val _starred = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val starred: StateFlow<Map<String, Boolean>> = _starred.asStateFlow()

    private val _ratings = MutableStateFlow<Map<String, Int>>(emptyMap())
    val ratings: StateFlow<Map<String, Int>> = _ratings.asStateFlow()

    val playlistsVersion = MutableStateFlow(0)

    private val _signInNeeded = MutableStateFlow<Set<String>>(emptySet())
    val signInNeeded: StateFlow<Set<String>> = _signInNeeded.asStateFlow()

    fun signedIn(connectionId: String) = _signInNeeded.update { it - connectionId }

    fun current(track: Track): Track {
        val source = pluginSources()[track.id.source] ?: return track
        val connection = track.id.connection
        return try {
            Rekey(connection) { kind, key -> source.currentKey(connection, kind, key) }.track(track)
        } catch (e: Exception) {
            track
        }
    }

    override suspend fun rekey(connection: String, key: (Kind?, String) -> String) {
        migrations.run(connection, key)
        _starred.value = emptyMap()
        _ratings.value = emptyMap()
        playlistsVersion.update { it + 1 }
        onRekeyed()
    }

    private suspend fun <T> watch(connectionId: String, block: suspend () -> T): T {
        val result = try {
            block()
        } catch (e: SignInRequiredException) {
            _signInNeeded.update { it + e.connectionId }
            throw e
        }
        if (connectionId in _signInNeeded.value) signedIn(connectionId)
        return result
    }

    private val entriesCache = ConcurrentHashMap<String, Pair<Long, List<ItemId>>>()

    fun sourceFor(sourceId: String): LibrarySource? = when (sourceId) {
        LocalSource.SOURCE -> local
        LocalCollections.SOURCE -> collections
        else -> pluginSources()[sourceId]
    }

    fun sourceFor(id: ItemId): LibrarySource = sourceFor(id.source) ?: throw NoSourceException("The plugin for “${id.source}” isn't installed or is turned off.")

    fun activeSource(): Pair<LibrarySource, Connection>? {
        val c = connections.active.value ?: return null
        val source = sourceFor(c.type) ?: return null
        return source to c
    }

    fun capabilities(): Set<Capability> = activeSource()?.let { (s, c) -> s.capabilities(c.id) }.orEmpty()

    fun capabilitiesFor(id: ItemId): Set<Capability> = sourceFor(id.source)?.capabilities(id.connection).orEmpty()

    fun isStarred(id: ItemId, fromSource: Boolean?): Boolean = _starred.value[id.toString()] ?: (fromSource == true)

    fun ratingOf(id: ItemId, fromSource: Int?): Int = _ratings.value[id.toString()] ?: fromSource ?: 0

    suspend fun ping(): Boolean {
        val (source, c) = activeSource() ?: return true
        return watch(c.id) { source.ping(c.id) }
    }

    suspend fun roots(): List<Collection> {
        val (source, c) = activeSource() ?: return emptyList()
        return watch(c.id) { source.roots(c.id) }
    }

    suspend fun home(): List<Shelf> {
        val (source, c) = activeSource() ?: return emptyList()
        return watch(c.id) { source.home(c.id) }
    }

    override suspend fun browse(id: ItemId, page: Page): PageOf<Item> = watch(id.connection) { sourceFor(id).browse(id, page) }

    override suspend fun item(id: ItemId): Item? = watch(id.connection) { sourceFor(id).item(id) }

    override suspend fun search(query: String, page: Page): PageOf<Item> {
        val active = activeSource()
        return active?.let { (s, c) -> watch(c.id) { s.search(c.id, query, page) } } ?: local.search(LocalSource.DEVICE, query, page)
    }

    suspend fun searchLocal(query: String): List<Item> = local.search(LocalSource.DEVICE, query, Page(0, 200)).items

    override suspend fun tracks(id: ItemId, limit: Int): List<Track> {
        if (id.kind == Kind.TRACK) return listOfNotNull(item(id) as? Track)
        val out = mutableListOf<Track>()
        var offset = 0
        while (out.size < limit) {
            val page = browse(id, Page(offset, if (id.kind == Kind.FOLDER) 50 else 500))
            for (item in page.items) {
                if (out.size >= limit) break
                when (item) {
                    is Track -> out += item
                    is Collection -> if (item.id.kind == Kind.ALBUM || item.id.kind == Kind.PLAYLIST) {
                        out += runCatching { browse(item.id, Page(0, 500)).items.filterIsInstance<Track>() }.getOrDefault(emptyList())
                    }
                }
            }
            if (!page.hasMore || page.items.isEmpty()) break
            offset += page.items.size
        }
        return out.distinctBy { it.id }.take(limit)
    }

    override fun changed(id: ItemId) {
        entriesCache.remove(id.toString())
        if (id.kind == Kind.PLAYLIST || id.kind == Kind.FOLDER) playlistsVersion.update { it + 1 }
        _changes.tryEmit(id)
    }

    suspend fun stream(id: ItemId, context: StreamContext): StreamRequest = watch(id.connection) { sourceFor(id).stream(id, context) }

    suspend fun download(id: ItemId, quality: Quality): StreamRequest = sourceFor(id).download(id, quality)

    suspend fun artwork(art: Artwork, sizePx: Int): StreamRequest? = sourceFor(art.source)?.artwork(art, sizePx)

    suspend fun setLiked(track: Track, liked: Boolean) {
        val source = sourceFor(track.id)
        if (Capability.LIKE in source.capabilities(track.id.connection)) source.setLiked(track.id, liked) else collections.like(track, liked)
        _starred.update { it + (track.id.toString() to liked) }
        changed(collections.roots(LocalCollections.LOCAL)[1].id)
        changed(app.dippd.rockbox.sdk.ItemId(Kind.FOLDER, track.id.source, track.id.connection, app.dippd.rockbox.sdk.Folders.LIKED))
    }

    suspend fun setCollectionLiked(id: ItemId, liked: Boolean) {
        sourceFor(id).setLiked(id, liked)
        _starred.update { it + (id.toString() to liked) }
    }

    suspend fun rate(id: ItemId, stars: Int) {
        sourceFor(id).rate(id, stars)
        _ratings.update { it + (id.toString() to stars) }
    }

    suspend fun playlistTargets(): List<Collection> {
        val remote = activeSource()?.let { (s, c) ->
            if (Capability.PLAYLISTS in s.capabilities(c.id)) {
                runCatching { s.browse(ItemId(Kind.FOLDER, s.id, c.id, app.dippd.rockbox.sdk.Folders.PLAYLISTS), Page(0, 500)).items.filterIsInstance<Collection>() }
                    .getOrDefault(emptyList())
                    .filter { !it.readOnly }
            } else {
                emptyList()
            }
        }.orEmpty()
        return remote + collections.playlists()
    }

    suspend fun createPlaylist(name: String, tracks: List<Track>, onServer: Boolean = true): Collection? {
        val active = activeSource()
        val created = if (onServer && active != null && Capability.PLAYLISTS in active.first.capabilities(active.second.id) &&
            tracks.all { it.id.source == active.first.id && it.id.connection == active.second.id }
        ) {
            active.first.createPlaylist(active.second.id, name, tracks.map { it.id })
        } else {
            collections.createPlaylist(LocalCollections.LOCAL, name, tracks.map { it.id })
        }
        playlistsVersion.update { it + 1 }
        return created
    }

    suspend fun playlistEntries(playlist: ItemId): List<ItemId> {
        val key = playlist.toString()
        entriesCache[key]?.let { (at, list) -> if (System.currentTimeMillis() - at < ENTRIES_TTL_MS) return list }
        val out = mutableListOf<ItemId>()
        var offset = 0
        while (out.size < MAX_PLAYLIST_ENTRIES) {
            val page = browse(playlist, Page(offset, 500))
            out += page.items.filterIsInstance<Track>().map { it.id }
            if (!page.hasMore || page.items.isEmpty()) break
            offset += page.items.size
        }
        entriesCache[key] = System.currentTimeMillis() to out.toList()
        return out
    }

    suspend fun allTracksOf(id: ItemId, max: Int = MAX_PLAYLIST_ENTRIES): PageOf<Item> {
        val first = browse(id, Page(0, PAGE))
        if (!first.hasMore || first.items.isEmpty()) return first
        val items = first.items.toMutableList()
        var hasMore = true
        while (hasMore && items.size < max) {
            val page = browse(id, Page(items.size, PAGE))
            items += page.items
            hasMore = page.hasMore && page.items.isNotEmpty()
        }
        return PageOf(items, hasMore)
    }

    suspend fun addToPlaylist(playlist: ItemId, tracks: List<Track>) {
        if (playlist.source == LocalCollections.SOURCE) {
            collections.addTracks(playlist, tracks)
        } else {
            val foreign = tracks.filter { it.id.source != playlist.source || it.id.connection != playlist.connection }
            if (foreign.isNotEmpty()) throw IllegalArgumentException("Songs from another library can only go in playlists on this phone.")
            sourceFor(playlist).editPlaylist(playlist, PlaylistEdit.Add(tracks.map { it.id }))
        }
        changed(playlist)
    }

    suspend fun editPlaylist(playlist: ItemId, edit: PlaylistEdit) {
        sourceFor(playlist).editPlaylist(playlist, edit)
        changed(playlist)
    }

    suspend fun deletePlaylist(playlist: ItemId) {
        sourceFor(playlist).deletePlaylist(playlist)
        changed(playlist)
    }

    override suspend fun snapshot(): List<Track> {
        val (source, c) = activeSource() ?: return local.tracks()
        return source.statsSnapshot(c.id).ifEmpty { local.tracks() }
    }

    companion object {
        private const val MAX_PLAYLIST_ENTRIES = 20_000
        private const val PAGE = 500
        private const val ENTRIES_TTL_MS = 10 * 60_000L
    }
}
