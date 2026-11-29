package app.dippd.music.offline

import app.dippd.music.AppContainer
import app.dippd.rockbox.sdk.Collection
import app.dippd.rockbox.sdk.Folders
import app.dippd.rockbox.sdk.Item
import app.dippd.rockbox.sdk.ItemId
import app.dippd.rockbox.sdk.Kind
import app.dippd.rockbox.sdk.Track

object OfflineViews {
    suspend fun downloadedTracks(container: AppContainer): List<Track> = container.db.downloads().doneNow().mapNotNull { it.track() }

    private fun List<Track>.inAlbumOrder() = sortedWith(compareBy({ it.discNo ?: 1 }, { it.trackNo ?: Int.MAX_VALUE }, { it.title }))

    suspend fun item(container: AppContainer, id: ItemId): Item? {
        val all = downloadedTracks(container)
        return when (id.kind) {
            Kind.ALBUM -> all.filter { it.album?.id == id }.takeIf { it.isNotEmpty() }?.let { tracks ->
                val first = tracks.first()
                Collection(id, first.album?.name ?: "", first.artistLine, first.artwork, tracks.size, first.year, durationMs = tracks.sumOf { it.durationMs ?: 0 })
            }
            Kind.ARTIST -> all.filter { t -> t.artists.any { it.id == id } }.takeIf { it.isNotEmpty() }?.let { tracks ->
                Collection(id, tracks.first().artists.first { it.id == id }.name, artwork = tracks.first().artwork, count = tracks.size)
            }
            Kind.PLAYLIST -> container.db.keepRules().forCollection(id.toString())?.let { rule ->
                val tracks = container.db.downloads().byReason(rule.id).filter { it.path != null }.mapNotNull { it.track() }
                Collection(id, rule.name, "Kept on this phone", tracks.firstOrNull()?.artwork, tracks.size, durationMs = tracks.sumOf { it.durationMs ?: 0 }, readOnly = true)
            }
            Kind.FOLDER -> if (id.key == Folders.LIKED) Collection(id, "Liked songs") else null
            else -> null
        }
    }

    suspend fun browse(container: AppContainer, id: ItemId): List<Item> {
        val all = downloadedTracks(container)
        return when (id.kind) {
            Kind.ALBUM -> all.filter { it.album?.id == id }.inAlbumOrder()
            Kind.ARTIST -> {
                val tracks = all.filter { t -> t.artists.any { it.id == id } }
                val albums = tracks.filter { it.album?.id != null }.groupBy { it.album!!.id!! }.map { (albumId, list) ->
                    Collection(albumId, list.first().album?.name ?: "", list.first().artistLine, list.first().artwork, list.size, list.first().year)
                }
                tracks + albums
            }
            Kind.PLAYLIST -> container.db.keepRules().forCollection(id.toString())?.let { rule ->
                container.db.downloads().byReason(rule.id).filter { it.path != null }.sortedBy { it.addedAt }.mapNotNull { it.track() }
            }.orEmpty()
            Kind.FOLDER -> if (id.key == Folders.LIKED) all.filter { it.stats.liked == true || container.library.starred.value[it.id.toString()] == true } else emptyList()
            else -> emptyList()
        }
    }
}
