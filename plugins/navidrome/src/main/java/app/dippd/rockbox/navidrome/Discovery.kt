package app.dippd.rockbox.navidrome

import app.dippd.rockbox.navidrome.api.Song
import app.dippd.rockbox.navidrome.api.SubsonicRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class Discovery(private val subsonic: SubsonicRepository) {
    suspend fun songRadio(seed: Song, size: Int = 60): List<Song> = coroutineScope {
        val similar = async { runCatching { subsonic.similarSongs(seed.id, size) }.getOrDefault(emptyList()) }
        val byArtist = async { seed.artist?.let { runCatching { subsonic.topSongs(it, 15) }.getOrDefault(emptyList()) }.orEmpty() }
        val byGenre = async { seed.genre?.let { runCatching { subsonic.randomSongs(40, genre = it) }.getOrDefault(emptyList()) }.orEmpty() }
        val pool = (similar.await() + byArtist.await().shuffled().take(10) + byGenre.await())
            .distinctBy { it.id }
            .filter { it.id != seed.id }
        val filled = if (pool.size < 15) pool + runCatching { subsonic.randomSongs(30) }.getOrDefault(emptyList()) else pool
        listOf(seed) + spread(filled.distinctBy { it.id }.filter { it.id != seed.id }).take(size - 1)
    }

    suspend fun artistRadio(artistId: String, artistName: String, size: Int = 60): List<Song> = coroutineScope {
        val similar = async { runCatching { subsonic.similarSongs(artistId, size) }.getOrDefault(emptyList()) }
        val top = async { runCatching { subsonic.topSongs(artistName, 20) }.getOrDefault(emptyList()) }
        val genre = top.await().firstNotNullOfOrNull { it.genre }
        val byGenre = genre?.let { runCatching { subsonic.randomSongs(40, genre = it) }.getOrDefault(emptyList()) }.orEmpty()
        spread((top.await().shuffled().take(15) + similar.await() + byGenre).distinctBy { it.id }).take(size)
    }

    private fun spread(songs: List<Song>): List<Song> {
        val pool = songs.shuffled().toMutableList()
        val out = mutableListOf<Song>()
        while (pool.isNotEmpty()) {
            val i = pool.indexOfFirst { it.artist != out.lastOrNull()?.artist }.takeIf { it >= 0 } ?: 0
            out += pool.removeAt(i)
        }
        return out
    }
}
