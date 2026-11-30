package app.dippd.rockbox.sdk

import kotlinx.serialization.Serializable

class NotFoundException(message: String) : Exception(message)

enum class Capability { BROWSE, SEARCH, STREAM, DOWNLOAD, LIKE, RATE, PLAYLISTS, STATS, LYRICS }

@Serializable
data class Page(val offset: Int = 0, val size: Int = 100)

@Serializable
data class PageOf<T>(val items: List<T>, val hasMore: Boolean = false)

@Serializable
data class Shelf(
    val id: String,
    val title: String,
    val items: List<Item>,
    val more: ItemId? = null,
)

data class Quality(val maxKbps: Int = 0, val format: String? = null)

data class StreamContext(val metered: Boolean, val quality: Quality)

sealed interface StreamRequest {
    data class Http(val url: String, val headers: Map<String, String> = emptyMap(), val cacheKey: String? = null) : StreamRequest
    data class Local(val uri: String) : StreamRequest
}

sealed interface PlaylistEdit {
    data class Add(val tracks: List<ItemId>) : PlaylistEdit
    data class Remove(val positions: List<Int>) : PlaylistEdit
    data class Replace(val tracks: List<ItemId>) : PlaylistEdit
    data class Rename(val name: String, val comment: String? = null, val public: Boolean? = null) : PlaylistEdit
}

object Folders {
    const val PLAYLISTS = "playlists"
    const val ARTISTS = "artists"
    const val ALBUMS = "albums"
    const val SONGS = "songs"
    const val GENRES = "genres"
    const val LIKED = "liked"
    const val NEWEST = "newest"
    const val FREQUENT = "frequent"
    const val RECENT = "recent"
    const val RANDOM = "random"
    const val RANDOM_SONGS = "random-songs"
}

interface LibrarySource {
    val id: String
    val name: String
    fun capabilities(connection: String): Set<Capability>
    suspend fun ping(connection: String): Boolean = true
    suspend fun roots(connection: String): List<Collection>
    suspend fun home(connection: String): List<Shelf> = emptyList()
    suspend fun browse(id: ItemId, page: Page = Page()): PageOf<Item>
    suspend fun item(id: ItemId): Item?
    suspend fun search(connection: String, query: String, page: Page = Page()): PageOf<Item>
    suspend fun stream(id: ItemId, context: StreamContext): StreamRequest
    suspend fun download(id: ItemId, quality: Quality): StreamRequest = stream(id, StreamContext(false, quality))
    suspend fun artwork(art: Artwork, sizePx: Int): StreamRequest?
    suspend fun setLiked(id: ItemId, liked: Boolean) {}
    suspend fun rate(id: ItemId, stars: Int) {}
    suspend fun createPlaylist(connection: String, name: String, tracks: List<ItemId>): Collection? = null
    suspend fun editPlaylist(id: ItemId, edit: PlaylistEdit) {}
    suspend fun deletePlaylist(id: ItemId) {}
    suspend fun statsSnapshot(connection: String): List<Track> = emptyList()
    suspend fun playHistory(connection: String, fromMs: Long, toMs: Long): PlayHistory = PlayHistory.Unsupported
    fun currentKey(connection: String, kind: Kind?, key: String): String = key
}

sealed interface PlayHistory {
    data class Plays(val plays: List<PlayRecord>) : PlayHistory
    data object NeedsSignIn : PlayHistory
    data object Unsupported : PlayHistory
}

interface HostLibrary {
    val activeConnection: kotlinx.coroutines.flow.StateFlow<Connection?>
    suspend fun browse(id: ItemId, page: Page = Page()): PageOf<Item>
    suspend fun item(id: ItemId): Item?
    suspend fun search(query: String, page: Page = Page()): PageOf<Item>
    suspend fun tracks(id: ItemId, limit: Int = 500): List<Track>
    suspend fun snapshot(): List<Track>
    fun changed(id: ItemId)
    suspend fun rekey(connection: String, key: (Kind?, String) -> String) {}
}
