package app.dippd.music.data.db

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.dippd.music.data.migration.Legacy

object Migration1To2 : Migration(1, 2) {
    val CREATE = listOf(
        "CREATE TABLE IF NOT EXISTS `plays_v2` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `connectionId` TEXT NOT NULL, `trackId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT, `artistId` TEXT, `album` TEXT, `albumId` TEXT, `artwork` TEXT, `genre` TEXT, `durationSec` INTEGER, `playedAt` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, `counted` INTEGER NOT NULL, `trackJson` TEXT NOT NULL DEFAULT '')",
        "CREATE TABLE IF NOT EXISTS `downloads_v2` (`trackId` TEXT NOT NULL, `connectionId` TEXT NOT NULL, `trackJson` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT, `album` TEXT, `albumId` TEXT, `artistId` TEXT, `artwork` TEXT, `state` TEXT NOT NULL, `path` TEXT, `coverPath` TEXT, `bytes` INTEGER NOT NULL, `bitrate` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, `error` TEXT, `reason` TEXT NOT NULL, PRIMARY KEY(`trackId`))",
        "CREATE TABLE IF NOT EXISTS `keep_rules` (`id` TEXT NOT NULL, `connectionId` TEXT NOT NULL, `collectionId` TEXT NOT NULL, `name` TEXT NOT NULL, `limit` INTEGER NOT NULL, `lastSyncAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `local_playlists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `local_playlist_tracks` (`playlistId` TEXT NOT NULL, `position` INTEGER NOT NULL, `trackId` TEXT NOT NULL, `trackJson` TEXT NOT NULL, PRIMARY KEY(`playlistId`, `position`))",
        "CREATE TABLE IF NOT EXISTS `local_likes` (`trackId` TEXT NOT NULL, `trackJson` TEXT NOT NULL, `likedAt` INTEGER NOT NULL, PRIMARY KEY(`trackId`))",
        "CREATE TABLE IF NOT EXISTS `play_deliveries` (`playId` INTEGER NOT NULL, `listenerId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `attempts` INTEGER NOT NULL, PRIMARY KEY(`playId`, `listenerId`))",
    )

    val INDICES = listOf(
        "CREATE INDEX IF NOT EXISTS `index_plays_playedAt` ON `plays` (`playedAt`)",
        "CREATE INDEX IF NOT EXISTS `index_plays_trackId` ON `plays` (`trackId`)",
        "CREATE INDEX IF NOT EXISTS `index_downloads_state` ON `downloads` (`state`)",
        "CREATE INDEX IF NOT EXISTS `index_downloads_connectionId` ON `downloads` (`connectionId`)",
        "CREATE INDEX IF NOT EXISTS `index_local_playlist_tracks_playlistId` ON `local_playlist_tracks` (`playlistId`)",
    )

    const val SCROBBLE_LISTENER = "navidrome.scrobble"

    override fun migrate(db: SupportSQLiteDatabase) {
        CREATE.forEach { db.execSQL(it) }
        copyPlays(db)
        copyDownloads(db)
        copyRules(db)
        db.execSQL("DROP TABLE `plays`")
        db.execSQL("DROP TABLE `downloads`")
        db.execSQL("DROP TABLE `sync_rules`")
        db.execSQL("ALTER TABLE `plays_v2` RENAME TO `plays`")
        db.execSQL("ALTER TABLE `downloads_v2` RENAME TO `downloads`")
        INDICES.forEach { db.execSQL(it) }
    }

    private fun copyPlays(db: SupportSQLiteDatabase) {
        db.query(
            "SELECT id, profileId, songId, title, artist, artistId, album, albumId, coverArt, genre, durationSec, playedAt, listenedMs, counted, pendingScrobble, songJson FROM plays",
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val connection = c.getString(1)
                val songId = c.getString(2)
                val song = Legacy.parse(c.getString(15) ?: "")
                val track = song?.let { Legacy.toTrack(it, connection) }
                val values = ContentValues().apply {
                    put("id", id)
                    put("connectionId", connection)
                    put("trackId", Legacy.trackId(connection, songId).toString())
                    put("title", c.getString(3))
                    put("artist", c.getString(4))
                    put("artistId", c.getString(5)?.let { Legacy.artistId(connection, it).toString() })
                    put("album", c.getString(6))
                    put("albumId", c.getString(7)?.let { Legacy.albumId(connection, it).toString() })
                    put("artwork", c.getString(8)?.let { Legacy.artwork(connection, it).toString() })
                    put("genre", c.getString(9))
                    if (c.isNull(10)) putNull("durationSec") else put("durationSec", c.getInt(10))
                    put("playedAt", c.getLong(11))
                    put("listenedMs", c.getLong(12))
                    put("counted", c.getInt(13))
                    put("trackJson", track?.toJson() ?: "")
                }
                db.insert("plays_v2", SQLiteDatabase.CONFLICT_REPLACE, values)
                if (c.getInt(14) == 1) {
                    db.insert(
                        "play_deliveries",
                        SQLiteDatabase.CONFLICT_REPLACE,
                        ContentValues().apply {
                            put("playId", id)
                            put("listenerId", SCROBBLE_LISTENER)
                            put("createdAt", c.getLong(11))
                            put("attempts", 0)
                        },
                    )
                }
            }
        }
    }

    private fun copyDownloads(db: SupportSQLiteDatabase) {
        db.query(
            "SELECT profileId, songId, songJson, title, artist, album, albumId, artistId, coverArt, state, path, coverPath, bytes, bitrate, addedAt, error, reason FROM downloads",
        ).use { c ->
            while (c.moveToNext()) {
                val connection = c.getString(0)
                val song = Legacy.parse(c.getString(2) ?: "") ?: continue
                val track = Legacy.toTrack(song, connection)
                val values = ContentValues().apply {
                    put("trackId", track.id.toString())
                    put("connectionId", connection)
                    put("trackJson", track.toJson())
                    put("title", c.getString(3))
                    put("artist", c.getString(4))
                    put("album", c.getString(5))
                    put("albumId", c.getString(6)?.let { Legacy.albumId(connection, it).toString() })
                    put("artistId", c.getString(7)?.let { Legacy.artistId(connection, it).toString() })
                    put("artwork", c.getString(8)?.let { Legacy.artwork(connection, it).toString() })
                    put("state", c.getString(9))
                    put("path", c.getString(10))
                    put("coverPath", c.getString(11))
                    put("bytes", c.getLong(12))
                    put("bitrate", c.getInt(13))
                    put("addedAt", c.getLong(14))
                    put("error", c.getString(15))
                    put("reason", c.getString(16))
                }
                db.insert("downloads_v2", SQLiteDatabase.CONFLICT_REPLACE, values)
            }
        }
    }

    private fun copyRules(db: SupportSQLiteDatabase) {
        db.query("SELECT id, profileId, type, refId, name, `limit`, lastSyncAt FROM sync_rules").use { c ->
            while (c.moveToNext()) {
                val connection = c.getString(1)
                val collection = Legacy.ruleCollection(connection, c.getString(2), c.getString(3)) ?: continue
                db.execSQL(
                    "INSERT OR REPLACE INTO `keep_rules` (`id`, `connectionId`, `collectionId`, `name`, `limit`, `lastSyncAt`) VALUES (?, ?, ?, ?, ?, ?)",
                    arrayOf<Any?>(c.getString(0), connection, collection.toString(), c.getString(4), c.getInt(5), c.getLong(6)),
                )
            }
        }
    }
}
