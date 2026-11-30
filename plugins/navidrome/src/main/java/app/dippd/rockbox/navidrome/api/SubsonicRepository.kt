package app.dippd.rockbox.navidrome.api

import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

class SubsonicRepository(private val api: () -> SubsonicApi) {
    suspend fun ping(): SubsonicResponse = api().ping().unwrap()

    suspend fun musicFolders(): List<MusicFolder> = api().getMusicFolders().unwrap().musicFolders?.musicFolder.orEmpty()

    suspend fun artists(): List<ArtistIndexEntry> = api().getArtists().unwrap().artists?.index.orEmpty()

    suspend fun artist(id: String): ArtistWithAlbums =
        api().getArtist(id).unwrap().artist ?: throw SubsonicException(SubsonicException.NOT_FOUND, "Artist not found")

    suspend fun artistInfo(id: String): ArtistInfo? = api().getArtistInfo2(id).unwrap().artistInfo2

    suspend fun topSongs(artistName: String, count: Int = 20): List<Song> =
        api().getTopSongs(artistName, count).unwrap().topSongs?.song.orEmpty()

    suspend fun similarSongs(id: String, count: Int = 50): List<Song> =
        api().getSimilarSongs2(id, count).unwrap().similarSongs2?.song.orEmpty()

    suspend fun album(id: String): AlbumWithSongs =
        api().getAlbum(id).unwrap().album ?: throw SubsonicException(SubsonicException.NOT_FOUND, "Album not found")

    suspend fun albumInfo(id: String): AlbumInfo? = api().getAlbumInfo2(id).unwrap().albumInfo

    suspend fun albumList(
        type: String,
        size: Int = 30,
        offset: Int = 0,
        fromYear: Int? = null,
        toYear: Int? = null,
        genre: String? = null,
    ): List<Album> = api().getAlbumList2(type, size, offset, fromYear, toYear, genre).unwrap().albumList2?.album.orEmpty()

    suspend fun song(id: String): Song =
        api().getSong(id).unwrap().song ?: throw SubsonicException(SubsonicException.NOT_FOUND, "Song not found")

    suspend fun randomSongs(size: Int = 50, genre: String? = null, fromYear: Int? = null, toYear: Int? = null): List<Song> =
        api().getRandomSongs(size, genre, fromYear, toYear).unwrap().randomSongs?.song.orEmpty()

    suspend fun songsByGenre(genre: String, count: Int = 100, offset: Int = 0): List<Song> =
        api().getSongsByGenre(genre, count, offset).unwrap().songsByGenre?.song.orEmpty()

    suspend fun genres(): List<Genre> = api().getGenres().unwrap().genres?.genre.orEmpty()

    suspend fun starred(): Starred = api().getStarred2().unwrap().starred2 ?: Starred()

    suspend fun search(query: String, songCount: Int = 30, songOffset: Int = 0, artistCount: Int = 10, albumCount: Int = 10): SearchResult3 =
        api().search3(query, artistCount, albumCount, songCount, songOffset).unwrap().searchResult3 ?: SearchResult3()

    suspend fun playlists(): List<Playlist> = api().getPlaylists().unwrap().playlists?.playlist.orEmpty()

    suspend fun playlist(id: String): Playlist =
        api().getPlaylist(id).unwrap().playlist ?: throw SubsonicException(SubsonicException.NOT_FOUND, "Playlist not found")

    suspend fun createPlaylist(name: String, songIds: List<String> = emptyList()): Playlist? {
        val chunks = QueryChunks.songIds(songIds)
        val created = api().createPlaylist(name, chunks.firstOrNull().orEmpty()).unwrap().playlist
        if (chunks.size <= 1) return created
        val made = created ?: playlists().filter { it.name == name }.maxByOrNull { it.created.orEmpty() } ?: return null
        for (chunk in chunks.drop(1)) api().updatePlaylist(made.id, add = chunk).unwrap()
        return made.copy(songCount = songIds.size, entry = emptyList())
    }

    suspend fun updatePlaylist(
        id: String,
        name: String? = null,
        comment: String? = null,
        public: Boolean? = null,
        add: List<String> = emptyList(),
        removeIndexes: List<Int> = emptyList(),
    ) {
        api().updatePlaylist(id, name, comment, public, add, removeIndexes).unwrap()
    }

    suspend fun deletePlaylist(id: String) {
        api().deletePlaylist(id).unwrap()
    }

    suspend fun addToPlaylist(id: String, songIds: List<String>) {
        for (chunk in QueryChunks.songIds(songIds)) api().updatePlaylist(id, add = chunk).unwrap()
    }

    suspend fun removeFromPlaylist(id: String, indexes: List<Int>) {
        for (chunk in QueryChunks.removals(indexes)) api().updatePlaylist(id, removeIndexes = chunk).unwrap()
    }

    suspend fun replacePlaylistSongs(id: String, currentCount: Int, songIds: List<String>) {
        addToPlaylist(id, songIds)
        removeFromPlaylist(id, (0 until currentCount).toList())
    }

    suspend fun star(songIds: List<String> = emptyList(), albumIds: List<String> = emptyList(), artistIds: List<String> = emptyList()) {
        api().star(songIds, albumIds, artistIds).unwrap()
    }

    suspend fun unstar(songIds: List<String> = emptyList(), albumIds: List<String> = emptyList(), artistIds: List<String> = emptyList()) {
        api().unstar(songIds, albumIds, artistIds).unwrap()
    }

    suspend fun setRating(id: String, rating: Int) {
        api().setRating(id, rating.coerceIn(0, 5)).unwrap()
    }

    suspend fun scrobble(id: String, submission: Boolean, timeMs: Long? = null) {
        api().scrobble(id, submission, timeMs).unwrap()
    }

    suspend fun nowPlaying(): List<NowPlayingEntry> = api().getNowPlaying().unwrap().nowPlaying?.entry.orEmpty()

    suspend fun lyrics(song: Song): StructuredLyrics? {
        val structured = noLyricsUnlessFailed { api().getLyricsBySongId(song.id).unwrap().lyricsList?.structuredLyrics.orEmpty() }
            .orEmpty()
            .filter { set -> set.line.any { it.value.isNotBlank() } }
        structured.firstOrNull { it.synced }?.let { return it }
        structured.firstOrNull()?.let { return it }
        val plain = noLyricsUnlessFailed { api().getLyrics(song.artist, song.title).unwrap().lyrics?.value }
        if (plain.isNullOrBlank()) return null
        return StructuredLyrics(synced = false, line = plain.lines().map { LyricLine(null, it) })
    }

    suspend fun playQueue(): PlayQueue? = api().getPlayQueue().unwrap().playQueue

    suspend fun savePlayQueue(ids: List<String>, current: String?, positionMs: Long?) {
        api().savePlayQueue(ids, current, positionMs).unwrap()
    }

    suspend fun shares(): List<Share> = api().getShares().unwrap().shares?.share.orEmpty()

    suspend fun createShare(ids: List<String>, description: String? = null, expiresMs: Long? = null): Share? =
        api().createShare(ids, description, expiresMs).unwrap().shares?.share?.firstOrNull()

    suspend fun deleteShare(id: String) {
        api().deleteShare(id).unwrap()
    }

    suspend fun scanStatus(): ScanStatus? = api().getScanStatus().unwrap().scanStatus

    suspend fun startScan(): ScanStatus? = api().startScan().unwrap().scanStatus

    suspend fun user(username: String): SubsonicUser? = api().getUser(username).unwrap().user

    companion object {
        private val NO_LYRICS_CODES = setOf(0, 30, SubsonicException.NOT_FOUND)

        fun SubsonicEnvelope.unwrap(): SubsonicResponse {
            val r = response
            if (r.status != "ok") {
                val error = r.error ?: SubsonicError(0, "the server answered status=${r.status}")
                throw SubsonicException(error.code, error.message.ifBlank { "Server error ${error.code}" })
            }
            return r
        }
    }

    private inline fun <T> noLyricsUnlessFailed(block: () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: SubsonicException) {
        if (e.code in NO_LYRICS_CODES) null else throw IOException(e.message, e)
    } catch (e: HttpException) {
        if (e.code() == 404) null else throw IOException("Server error (${e.code()})", e)
    } catch (e: Exception) {
        throw IOException(e.message, e)
    }
}
