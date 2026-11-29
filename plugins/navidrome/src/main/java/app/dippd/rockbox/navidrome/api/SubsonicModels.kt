package app.dippd.rockbox.navidrome.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SubsonicEnvelope(@SerialName("subsonic-response") val response: SubsonicResponse)

@Serializable
data class SubsonicResponse(
    val status: String,
    val version: String? = null,
        val type: String? = null,
    val serverVersion: String? = null,
    val openSubsonic: Boolean = false,
    val error: SubsonicError? = null,
    val artists: ArtistsIndex? = null,
    val artist: ArtistWithAlbums? = null,
    val album: AlbumWithSongs? = null,
    val song: Song? = null,
    val searchResult3: SearchResult3? = null,
    val playlist: Playlist? = null,
    val playlists: PlaylistList? = null,
    val albumList2: AlbumList? = null,
    val randomSongs: SongList? = null,
    val songsByGenre: SongList? = null,
    val topSongs: SongList? = null,
    val similarSongs2: SongList? = null,
    val starred2: Starred? = null,
    val genres: GenreList? = null,
    val artistInfo2: ArtistInfo? = null,
    val albumInfo: AlbumInfo? = null,
    val musicFolders: MusicFolderList? = null,
    val nowPlaying: NowPlayingList? = null,
    val lyricsList: LyricsList? = null,
    val lyrics: PlainLyrics? = null,
    val playQueue: PlayQueue? = null,
    val shares: ShareList? = null,
    val scanStatus: ScanStatus? = null,
    val user: SubsonicUser? = null,
    val users: UserList? = null,
)

@Serializable
data class SubsonicError(val code: Int, val message: String = "")

@Serializable
data class ArtistsIndex(val index: List<ArtistIndexEntry> = emptyList())

@Serializable
data class ArtistIndexEntry(val name: String, val artist: List<Artist> = emptyList())

@Serializable
data class Artist(
    val id: String,
    val name: String,
    val albumCount: Int? = null,
    val coverArt: String? = null,
    val artistImageUrl: String? = null,
    val starred: String? = null,
    val userRating: Int? = null,
)

@Serializable
data class ArtistWithAlbums(
    val id: String,
    val name: String,
    val coverArt: String? = null,
    val artistImageUrl: String? = null,
    val starred: String? = null,
    val album: List<Album> = emptyList(),
)

@Serializable
data class ArtistInfo(
    val biography: String? = null,
    val musicBrainzId: String? = null,
    val lastFmUrl: String? = null,
    val smallImageUrl: String? = null,
    val mediumImageUrl: String? = null,
    val largeImageUrl: String? = null,
    val similarArtist: List<Artist> = emptyList(),
)

@Serializable
data class Album(
    val id: String,
    val name: String,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int? = null,
    val duration: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val starred: String? = null,
    val playCount: Long? = null,
    val created: String? = null,
    val played: String? = null,
    val userRating: Int? = null,
)

@Serializable
data class AlbumWithSongs(
    val id: String,
    val name: String,
    val artist: String? = null,
    val artistId: String? = null,
    val coverArt: String? = null,
    val year: Int? = null,
    val genre: String? = null,
    val starred: String? = null,
    val duration: Int? = null,
    val songCount: Int? = null,
    val song: List<Song> = emptyList(),
) {
    fun asAlbum() = Album(id, name, artist, artistId, coverArt, songCount, duration, year, genre, starred)
}

@Serializable
data class AlbumList(val album: List<Album> = emptyList())

@Serializable
data class AlbumInfo(val notes: String? = null, val lastFmUrl: String? = null, val largeImageUrl: String? = null)

@Serializable
data class ReplayGain(
    val trackGain: Float? = null,
    val albumGain: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
    val baseGain: Float? = null,
)

@Serializable
data class ArtistRef(val id: String? = null, val name: String)

@Serializable
data class GenreRef(val name: String)

@Serializable
data class Song(
    val id: String,
    val title: String,
    val album: String? = null,
    val albumId: String? = null,
    val artist: String? = null,
    val artistId: String? = null,
    val track: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val coverArt: String? = null,
        val duration: Int? = null,
    val suffix: String? = null,
    val contentType: String? = null,
    val bitRate: Int? = null,
    val size: Long? = null,
        val starred: String? = null,
        val userRating: Int? = null,
    val playCount: Long? = null,
    val played: String? = null,
    val created: String? = null,
    val bpm: Int? = null,
    val comment: String? = null,
    val replayGain: ReplayGain? = null,
    val artists: List<ArtistRef> = emptyList(),
    val displayArtist: String? = null,
    val albumArtists: List<ArtistRef> = emptyList(),
    val displayAlbumArtist: String? = null,
    val genres: List<GenreRef> = emptyList(),
    val musicBrainzId: String? = null,
)

@Serializable
data class SongList(val song: List<Song> = emptyList())

@Serializable
data class Starred(
    val artist: List<Artist> = emptyList(),
    val album: List<Album> = emptyList(),
    val song: List<Song> = emptyList(),
)

@Serializable
data class Genre(@SerialName("value") val name: String, val songCount: Int = 0, val albumCount: Int = 0)

@Serializable
data class GenreList(val genre: List<Genre> = emptyList())

@Serializable
data class MusicFolder(val id: String, val name: String? = null)

@Serializable
data class MusicFolderList(val musicFolder: List<MusicFolder> = emptyList())

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val comment: String? = null,
    val owner: String? = null,
    val public: Boolean = false,
    val songCount: Int? = null,
    val duration: Int? = null,
    val created: String? = null,
    val changed: String? = null,
    val coverArt: String? = null,
        val readonly: Boolean = false,
    val entry: List<Song> = emptyList(),
)

@Serializable
data class PlaylistList(val playlist: List<Playlist> = emptyList())

typealias PlaylistWithSongs = Playlist

@Serializable
data class SearchResult3(
    val artist: List<Artist> = emptyList(),
    val album: List<Album> = emptyList(),
    val song: List<Song> = emptyList(),
)

@Serializable
data class NowPlayingEntry(
    val id: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val coverArt: String? = null,
    val duration: Int? = null,
    val username: String,
    val minutesAgo: Int = 0,
    val playerName: String? = null,
)

@Serializable
data class NowPlayingList(val entry: List<NowPlayingEntry> = emptyList())

@Serializable
data class LyricsList(val structuredLyrics: List<StructuredLyrics> = emptyList())

@Serializable
data class StructuredLyrics(
    val lang: String? = null,
    val synced: Boolean = false,
    val line: List<LyricLine> = emptyList(),
    val displayArtist: String? = null,
    val displayTitle: String? = null,
        val offset: Long = 0,
)

@Serializable
data class LyricLine(
        val start: Long? = null,
    val value: String = "",
)

@Serializable
data class PlainLyrics(val artist: String? = null, val title: String? = null, val value: String? = null)

@Serializable
data class PlayQueue(
    val current: String? = null,
        val position: Long = 0,
    val changedBy: String? = null,
    val changed: String? = null,
    val entry: List<Song> = emptyList(),
)

@Serializable
data class Share(
    val id: String,
    val url: String,
    val description: String? = null,
    val username: String? = null,
    val created: String? = null,
    val expires: String? = null,
    val visitCount: Int = 0,
    val entry: List<Song> = emptyList(),
)

@Serializable
data class ShareList(val share: List<Share> = emptyList())

@Serializable
data class ScanStatus(val scanning: Boolean = false, val count: Long? = null)

@Serializable
data class SubsonicUser(
    val username: String,
    val email: String? = null,
    val adminRole: Boolean = false,
    val streamRole: Boolean = true,
    val downloadRole: Boolean = false,
    val playlistRole: Boolean = true,
    val shareRole: Boolean = false,
    val scrobblingEnabled: Boolean = true,
)

@Serializable
data class UserList(val user: List<SubsonicUser> = emptyList())
