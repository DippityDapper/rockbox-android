package app.dippd.music.data.db

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import app.dippd.music.data.AppJson
import app.dippd.rockbox.sdk.Track
import kotlinx.coroutines.flow.Flow

@Database(
    entities = [
        PlayEventEntity::class,
        DownloadEntity::class,
        KeepRuleEntity::class,
        LocalPlaylistEntity::class,
        LocalPlaylistTrackEntity::class,
        LocalLikeEntity::class,
        PlayDeliveryEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun plays(): PlayDao
    abstract fun downloads(): DownloadDao
    abstract fun keepRules(): KeepRuleDao
    abstract fun localPlaylists(): LocalPlaylistDao
    abstract fun likes(): LocalLikeDao
    abstract fun deliveries(): PlayDeliveryDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "music.db")
                .addMigrations(Migration1To2)
                .build()
    }
}

fun Track.toJson(): String = AppJson.encodeToString(Track.serializer(), this)

fun trackFromJson(json: String): Track? =
    json.takeIf { it.isNotEmpty() }?.let { runCatching { AppJson.decodeFromString(Track.serializer(), it) }.getOrNull() }

@Entity(tableName = "plays", indices = [Index("playedAt"), Index("trackId")])
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val connectionId: String,
    val trackId: String,
    val title: String,
    val artist: String?,
    val artistId: String?,
    val album: String?,
    val albumId: String?,
    val artwork: String?,
    val genre: String?,
    val durationSec: Int?,
    val playedAt: Long,
    val listenedMs: Long = 0,
    val counted: Boolean = false,
    @ColumnInfo(defaultValue = "") val trackJson: String = "",
) {
    fun track(): Track? = trackFromJson(trackJson)
}

data class CountRow(val key: String, val name: String?, val artwork: String?, val plays: Int, val listenedMs: Long)

data class TrackCountRow(val trackJson: String, val plays: Int)

data class PlayTotalRow(val trackJson: String, val plays: Int, val lastPlayed: Long)

@Dao
interface PlayDao {
    @Insert
    suspend fun insert(play: PlayEventEntity): Long

    @Query("UPDATE plays SET listenedMs = :listenedMs, counted = :counted WHERE id = :id")
    suspend fun updateProgress(id: Long, listenedMs: Long, counted: Boolean)

    @Query("SELECT * FROM plays WHERE id = :id")
    suspend fun get(id: Long): PlayEventEntity?

    @Query("SELECT * FROM plays WHERE id IN (SELECT MAX(id) FROM plays GROUP BY trackId)")
    suspend fun latestPerTrack(): List<PlayEventEntity>

    @Query(
        "SELECT p.trackJson AS trackJson, s.plays AS plays, s.lastPlayed AS lastPlayed FROM plays p JOIN " +
            "(SELECT trackId, SUM(counted) AS plays, MAX(playedAt) AS lastPlayed, MAX(id) AS lastId FROM plays GROUP BY trackId) s " +
            "ON p.id = s.lastId WHERE p.trackJson != ''",
    )
    suspend fun perTrack(): List<PlayTotalRow>

    @Query(
        "UPDATE plays SET trackJson = :json, title = :title, artist = :artist, artistId = :artistId, album = :album, " +
            "albumId = :albumId, artwork = :artwork, genre = :genre, durationSec = :durationSec WHERE trackId = :trackId",
    )
    suspend fun updateDetails(
        trackId: String,
        json: String,
        title: String,
        artist: String?,
        artistId: String?,
        album: String?,
        albumId: String?,
        artwork: String?,
        genre: String?,
        durationSec: Int?,
    ): Int

    @Query("SELECT * FROM plays ORDER BY playedAt DESC LIMIT :limit")
    fun recent(limit: Int = 100): Flow<List<PlayEventEntity>>

    @Query("SELECT * FROM plays ORDER BY playedAt DESC LIMIT :limit")
    suspend fun recentNow(limit: Int = 100): List<PlayEventEntity>

    @Query(
        "SELECT trackJson, COUNT(*) AS plays FROM plays WHERE counted = 1 AND playedAt >= :since AND trackJson != '' " +
            "GROUP BY trackId ORDER BY plays DESC LIMIT :limit",
    )
    suspend fun topTracks(since: Long, limit: Int = 50): List<TrackCountRow>

    @Query(
        "SELECT trackId AS `key`, title AS name, artwork, COUNT(*) AS plays, SUM(listenedMs) AS listenedMs FROM plays " +
            "WHERE counted = 1 AND playedAt >= :since GROUP BY trackId ORDER BY plays DESC LIMIT :limit",
    )
    suspend fun topSongs(since: Long, limit: Int = 20): List<CountRow>

    @Query(
        "SELECT COALESCE(artistId, artist) AS `key`, artist AS name, artwork, COUNT(*) AS plays, SUM(listenedMs) AS listenedMs FROM plays " +
            "WHERE counted = 1 AND playedAt >= :since AND artist IS NOT NULL GROUP BY `key` ORDER BY plays DESC LIMIT :limit",
    )
    suspend fun topArtists(since: Long, limit: Int = 20): List<CountRow>

    @Query(
        "SELECT albumId AS `key`, album AS name, artwork, COUNT(*) AS plays, SUM(listenedMs) AS listenedMs FROM plays " +
            "WHERE counted = 1 AND playedAt >= :since AND albumId IS NOT NULL GROUP BY albumId ORDER BY plays DESC LIMIT :limit",
    )
    suspend fun topAlbums(since: Long, limit: Int = 20): List<CountRow>

    @Query(
        "SELECT genre AS `key`, genre AS name, NULL AS artwork, COUNT(*) AS plays, SUM(listenedMs) AS listenedMs FROM plays " +
            "WHERE counted = 1 AND playedAt >= :since AND genre IS NOT NULL AND genre != '' GROUP BY genre ORDER BY plays DESC LIMIT :limit",
    )
    suspend fun topGenres(since: Long, limit: Int = 10): List<CountRow>

    @Query("SELECT COUNT(*) FROM plays WHERE counted = 1 AND playedAt >= :since")
    suspend fun countSince(since: Long): Int

    @Query("SELECT COALESCE(SUM(listenedMs), 0) FROM plays WHERE playedAt >= :since")
    suspend fun listenedSince(since: Long): Long

    @Query(
        "SELECT CAST(((playedAt + :offsetMs) / 3600000) % 24 AS TEXT) AS `key`, NULL AS name, NULL AS artwork, COUNT(*) AS plays, SUM(listenedMs) AS listenedMs " +
            "FROM plays WHERE counted = 1 AND playedAt >= :since GROUP BY `key`",
    )
    suspend fun byHour(since: Long, offsetMs: Long): List<CountRow>

    @Query("SELECT * FROM plays WHERE counted = 1 AND playedAt >= :from AND playedAt < :to ORDER BY playedAt")
    suspend fun countedBetween(from: Long, to: Long): List<PlayEventEntity>

    @Query("SELECT * FROM plays WHERE connectionId = :connectionId")
    suspend fun forConnection(connectionId: String): List<PlayEventEntity>

    @Update
    suspend fun updateAll(rows: List<PlayEventEntity>)

    @Query("SELECT MIN(playedAt) FROM plays")
    suspend fun firstPlay(): Long?

    @Query("DELETE FROM plays")
    suspend fun clear()
}

object DownloadState {
    const val QUEUED = "queued"
    const val RUNNING = "running"
    const val DONE = "done"
    const val FAILED = "failed"
}

@Entity(tableName = "downloads", indices = [Index("state"), Index("connectionId")])
data class DownloadEntity(
    @PrimaryKey val trackId: String,
    val connectionId: String,
    val trackJson: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val albumId: String?,
    val artistId: String?,
    val artwork: String?,
    val state: String = DownloadState.QUEUED,
    val path: String? = null,
    val coverPath: String? = null,
    val bytes: Long = 0,
    val bitrate: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
    val error: String? = null,
    val reason: String = "manual",
) {
    fun track(): Track? = trackFromJson(trackJson)

    companion object {
        fun of(track: Track, bitrate: Int, reason: String) = DownloadEntity(
            trackId = track.id.toString(),
            connectionId = track.id.connection,
            trackJson = track.toJson(),
            title = track.title,
            artist = track.artistLine.ifBlank { null },
            album = track.album?.name,
            albumId = track.album?.id?.toString(),
            artistId = track.artists.firstOrNull()?.id?.toString(),
            artwork = track.artwork?.toString(),
            bitrate = bitrate,
            reason = reason,
        )
    }
}

@Dao
interface DownloadDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(items: List<DownloadEntity>): List<Long>

    @Upsert
    suspend fun upsert(item: DownloadEntity)

    @Query("SELECT * FROM downloads ORDER BY addedAt DESC")
    fun all(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE state = 'done' ORDER BY artist, album, title")
    fun done(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE state = 'done'")
    suspend fun doneNow(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE trackId = :trackId")
    suspend fun get(trackId: String): DownloadEntity?

    @Query("SELECT * FROM downloads")
    suspend fun allNow(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE connectionId = :connectionId")
    suspend fun forConnection(connectionId: String): List<DownloadEntity>

    @Query(
        "UPDATE downloads SET trackJson = :json, title = :title, artist = :artist, album = :album, albumId = :albumId, " +
            "artistId = :artistId, artwork = :artwork WHERE trackId = :trackId",
    )
    suspend fun updateDetails(
        trackId: String,
        json: String,
        title: String,
        artist: String?,
        album: String?,
        albumId: String?,
        artistId: String?,
        artwork: String?,
    ): Int

    @Query("SELECT * FROM downloads WHERE state IN ('queued', 'running') ORDER BY addedAt LIMIT 1")
    suspend fun nextQueued(): DownloadEntity?

    @Query("SELECT COUNT(*) FROM downloads WHERE state IN ('queued', 'running')")
    fun pendingCount(): Flow<Int>

    @Query("UPDATE downloads SET state = :state, error = :error WHERE trackId = :trackId")
    suspend fun setState(trackId: String, state: String, error: String? = null)

    @Query("UPDATE downloads SET state = 'done', path = :path, coverPath = :coverPath, bytes = :bytes, error = NULL WHERE trackId = :trackId")
    suspend fun markDone(trackId: String, path: String, coverPath: String?, bytes: Long)

    @Query("UPDATE downloads SET state = 'queued', error = NULL WHERE state IN ('failed', 'running')")
    suspend fun retryAll()

    @Query("UPDATE downloads SET state = 'queued', error = NULL WHERE state = 'failed' AND trackId IN (:trackIds)")
    suspend fun requeueFailed(trackIds: List<String>)

    @Query("DELETE FROM downloads WHERE trackId IN (:trackIds)")
    suspend fun delete(trackIds: List<String>)

    @Query("SELECT * FROM downloads WHERE reason = :reason")
    suspend fun byReason(reason: String): List<DownloadEntity>

    @Query("SELECT COALESCE(SUM(bytes), 0) FROM downloads WHERE state = 'done'")
    fun totalBytes(): Flow<Long>
}

@Entity(tableName = "keep_rules")
data class KeepRuleEntity(
    @PrimaryKey val id: String,
    val connectionId: String,
    val collectionId: String,
    val name: String,
    val limit: Int = 500,
    val lastSyncAt: Long = 0,
)

@Dao
interface KeepRuleDao {
    @Upsert
    suspend fun upsert(rule: KeepRuleEntity)

    @Query("SELECT * FROM keep_rules ORDER BY name")
    fun all(): Flow<List<KeepRuleEntity>>

    @Query("SELECT * FROM keep_rules")
    suspend fun everything(): List<KeepRuleEntity>

    @Query("SELECT * FROM keep_rules WHERE collectionId = :collectionId")
    suspend fun forCollection(collectionId: String): KeepRuleEntity?

    @Query("DELETE FROM keep_rules WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE keep_rules SET lastSyncAt = :at WHERE id = :id")
    suspend fun synced(id: String, at: Long)
}

@Entity(tableName = "local_playlists")
data class LocalPlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "local_playlist_tracks", primaryKeys = ["playlistId", "position"], indices = [Index("playlistId")])
data class LocalPlaylistTrackEntity(
    val playlistId: String,
    val position: Int,
    val trackId: String,
    val trackJson: String,
)

data class LocalPlaylistSummary(val id: String, val name: String, val count: Int, val firstTrackJson: String?)

@Dao
interface LocalPlaylistDao {
    @Upsert
    suspend fun upsert(playlist: LocalPlaylistEntity)

    @Query(
        "SELECT p.id AS id, p.name AS name, COUNT(t.trackId) AS count, " +
            "(SELECT trackJson FROM local_playlist_tracks WHERE playlistId = p.id ORDER BY position LIMIT 1) AS firstTrackJson " +
            "FROM local_playlists p LEFT JOIN local_playlist_tracks t ON t.playlistId = p.id GROUP BY p.id ORDER BY p.name",
    )
    fun summaries(): Flow<List<LocalPlaylistSummary>>

    @Query(
        "SELECT p.id AS id, p.name AS name, COUNT(t.trackId) AS count, " +
            "(SELECT trackJson FROM local_playlist_tracks WHERE playlistId = p.id ORDER BY position LIMIT 1) AS firstTrackJson " +
            "FROM local_playlists p LEFT JOIN local_playlist_tracks t ON t.playlistId = p.id GROUP BY p.id ORDER BY p.name",
    )
    suspend fun summariesNow(): List<LocalPlaylistSummary>

    @Query("SELECT * FROM local_playlists WHERE id = :id")
    suspend fun get(id: String): LocalPlaylistEntity?

    @Query("SELECT * FROM local_playlist_tracks WHERE playlistId = :id ORDER BY position")
    suspend fun tracks(id: String): List<LocalPlaylistTrackEntity>

    @Query("SELECT * FROM local_playlist_tracks")
    suspend fun allTracksNow(): List<LocalPlaylistTrackEntity>

    @Query("UPDATE local_playlist_tracks SET trackJson = :json WHERE trackId = :trackId")
    suspend fun updateTrackJson(trackId: String, json: String): Int

    @Query("DELETE FROM local_playlist_tracks WHERE playlistId = :id")
    suspend fun clearTracks(id: String)

    @Insert
    suspend fun insertTracks(tracks: List<LocalPlaylistTrackEntity>)

    @Update
    suspend fun updateTracks(tracks: List<LocalPlaylistTrackEntity>)

    @Query("DELETE FROM local_playlists WHERE id = :id")
    suspend fun delete(id: String)
}

@Entity(tableName = "local_likes")
data class LocalLikeEntity(
    @PrimaryKey val trackId: String,
    val trackJson: String,
    val likedAt: Long = System.currentTimeMillis(),
)

@Dao
interface LocalLikeDao {
    @Upsert
    suspend fun upsert(like: LocalLikeEntity)

    @Query("DELETE FROM local_likes WHERE trackId = :trackId")
    suspend fun delete(trackId: String)

    @Query("SELECT * FROM local_likes ORDER BY likedAt DESC")
    fun all(): Flow<List<LocalLikeEntity>>

    @Query("SELECT * FROM local_likes ORDER BY likedAt DESC")
    suspend fun allNow(): List<LocalLikeEntity>

    @Query("UPDATE local_likes SET trackJson = :json WHERE trackId = :trackId")
    suspend fun updateTrackJson(trackId: String, json: String): Int

    @Query("SELECT trackId FROM local_likes")
    fun ids(): Flow<List<String>>
}

@Entity(tableName = "play_deliveries", primaryKeys = ["playId", "listenerId"])
data class PlayDeliveryEntity(
    val playId: Long,
    val listenerId: String,
    val createdAt: Long = System.currentTimeMillis(),
    val attempts: Int = 0,
)

@Dao
interface PlayDeliveryDao {
    @Upsert
    suspend fun upsert(delivery: PlayDeliveryEntity)

    @Query("SELECT * FROM play_deliveries ORDER BY createdAt LIMIT :limit")
    suspend fun pending(limit: Int = 100): List<PlayDeliveryEntity>

    @Query("SELECT * FROM play_deliveries WHERE listenerId IN (:listenerIds) ORDER BY createdAt LIMIT :limit")
    suspend fun pendingFor(listenerIds: List<String>, limit: Int = 200): List<PlayDeliveryEntity>

    @Query("DELETE FROM play_deliveries WHERE playId = :playId AND listenerId = :listenerId")
    suspend fun delete(playId: Long, listenerId: String)
}
