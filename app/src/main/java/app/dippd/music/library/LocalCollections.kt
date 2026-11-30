package app.dippd.music.library

import app.dippd.music.data.db.AppDatabase
import app.dippd.music.data.db.LocalLikeEntity
import app.dippd.music.data.db.LocalPlaylistEntity
import app.dippd.music.data.db.LocalPlaylistTrackEntity
import app.dippd.music.data.db.toJson
import app.dippd.music.data.db.trackFromJson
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
import app.dippd.rockbox.sdk.PlaylistEdit
import app.dippd.rockbox.sdk.StreamContext
import app.dippd.rockbox.sdk.StreamRequest
import app.dippd.rockbox.sdk.Track
import java.util.UUID

class LocalCollections(private val db: AppDatabase, private val resolve: suspend (ItemId) -> Track?) : LibrarySource {
    var current: (Track) -> Track = { it }

    override val id = SOURCE
    override val name = "Rockbox"

    override fun capabilities(connection: String) = setOf(Capability.BROWSE, Capability.PLAYLISTS, Capability.LIKE)

    override suspend fun roots(connection: String): List<Collection> = listOf(
        Collection(ItemId(Kind.FOLDER, SOURCE, LOCAL, Folders.PLAYLISTS), "Playlists on this phone"),
        Collection(ItemId(Kind.FOLDER, SOURCE, LOCAL, Folders.LIKED), "Liked on this phone"),
    )

    suspend fun playlists(): List<Collection> = db.localPlaylists().summariesNow().map { s ->
        Collection(
            id = ItemId(Kind.PLAYLIST, SOURCE, LOCAL, s.id),
            title = s.name,
            subtitle = "On this phone",
            artwork = s.firstTrackJson?.let { trackFromJson(it) }?.artwork,
            count = s.count,
        )
    }

    suspend fun likedTracks(): List<Track> = db.likes().allNow().mapNotNull { trackFromJson(it.trackJson) }

    override suspend fun browse(id: ItemId, page: Page): PageOf<Item> {
        val items: List<Item> = when {
            id.kind == Kind.FOLDER && id.key == Folders.PLAYLISTS -> playlists()
            id.kind == Kind.FOLDER && id.key == Folders.LIKED -> likedTracks()
            id.kind == Kind.PLAYLIST -> db.localPlaylists().tracks(id.key).mapNotNull { trackFromJson(it.trackJson) }
            else -> emptyList()
        }
        return items.page(page)
    }

    override suspend fun item(id: ItemId): Item? = when (id.kind) {
        Kind.PLAYLIST -> {
            val p = db.localPlaylists().get(id.key)
            p?.let {
                val tracks = db.localPlaylists().tracks(id.key).mapNotNull { t -> trackFromJson(t.trackJson) }
                Collection(id, it.name, "On this phone", tracks.firstOrNull()?.artwork, tracks.size, durationMs = tracks.sumOf { t -> t.durationMs ?: 0 })
            }
        }
        Kind.FOLDER -> roots(LOCAL).firstOrNull { it.id == id }
        else -> null
    }

    override suspend fun search(connection: String, query: String, page: Page): PageOf<Item> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return PageOf(emptyList())
        return playlists().filter { it.title.lowercase().contains(q) }.page(page)
    }

    override suspend fun stream(id: ItemId, context: StreamContext): StreamRequest = error("Local collections have no audio of their own")

    override suspend fun artwork(art: Artwork, sizePx: Int): StreamRequest? = null

    suspend fun like(original: Track, liked: Boolean) {
        val track = current(original)
        if (liked) db.likes().upsert(LocalLikeEntity(track.id.toString(), track.toJson())) else db.likes().delete(track.id.toString())
    }

    override suspend fun createPlaylist(connection: String, name: String, tracks: List<ItemId>): Collection {
        val id = UUID.randomUUID().toString()
        db.localPlaylists().upsert(LocalPlaylistEntity(id, name))
        writeTracks(id, tracks.mapNotNull { resolve(it) })
        return Collection(ItemId(Kind.PLAYLIST, SOURCE, LOCAL, id), name, "On this phone", count = tracks.size)
    }

    suspend fun addTracks(playlist: ItemId, tracks: List<Track>) {
        val current = db.localPlaylists().tracks(playlist.key).mapNotNull { trackFromJson(it.trackJson) }
        writeTracks(playlist.key, current + tracks)
    }

    override suspend fun editPlaylist(id: ItemId, edit: PlaylistEdit) {
        val dao = db.localPlaylists()
        val current = dao.tracks(id.key).mapNotNull { trackFromJson(it.trackJson) }
        when (edit) {
            is PlaylistEdit.Add -> writeTracks(id.key, current + edit.tracks.mapNotNull { resolve(it) })
            is PlaylistEdit.Remove -> writeTracks(id.key, current.filterIndexed { i, _ -> i !in edit.positions })
            is PlaylistEdit.Replace -> {
                val byId = current.associateBy { it.id }
                writeTracks(id.key, edit.tracks.mapNotNull { byId[it] ?: resolve(it) })
            }
            is PlaylistEdit.Rename -> dao.get(id.key)?.let { dao.upsert(it.copy(name = edit.name, updatedAt = System.currentTimeMillis())) }
        }
    }

    override suspend fun deletePlaylist(id: ItemId) {
        db.localPlaylists().clearTracks(id.key)
        db.localPlaylists().delete(id.key)
    }

    private suspend fun writeTracks(playlistId: String, tracks: List<Track>) {
        val dao = db.localPlaylists()
        dao.clearTracks(playlistId)
        dao.insertTracks(tracks.map { current(it) }.mapIndexed { i, t -> LocalPlaylistTrackEntity(playlistId, i, t.id.toString(), t.toJson()) })
        dao.get(playlistId)?.let { dao.upsert(it.copy(updatedAt = System.currentTimeMillis())) }
    }

    companion object {
        const val SOURCE = "rockbox"
        const val LOCAL = "local"
        val LIKED: ItemId = ItemId(Kind.FOLDER, SOURCE, LOCAL, Folders.LIKED)
    }
}
