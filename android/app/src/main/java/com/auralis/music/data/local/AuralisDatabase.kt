package com.auralis.music.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.auralis.music.data.local.converter.AuralisConverters
import com.auralis.music.data.local.dao.*
import com.auralis.music.data.local.entity.*

@Database(
    entities = [
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        SavedArtistEntity::class,
        SavedAlbumEntity::class,
        HistoryEntity::class,
        PlayCountEntity::class,
        SearchHistoryEntity::class,
        LyricsEntity::class,
        NegativeLyricsEntity::class,
        PlaybackEventEntity::class
    ],
    version = 12,
    exportSchema = false
)
@TypeConverters(AuralisConverters::class)
abstract class AuralisDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun libraryDao(): LibraryDao
    abstract fun historyDao(): HistoryDao
    abstract fun playCountDao(): PlayCountDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun lyricsDao(): LyricsDao
    abstract fun negativeLyricsDao(): NegativeLyricsDao
    abstract fun playbackEventDao(): PlaybackEventDao

    companion object {
        private const val DATABASE_NAME = "auralis_music.db"

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lyrics_cache ADD COLUMN durationMs INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE lyrics_cache ADD COLUMN leadingSilenceMs INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `playback_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `playTimeMs` INTEGER NOT NULL,
                        FOREIGN KEY(`trackId`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_events_trackId` ON `playback_events` (`trackId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_events_timestamp` ON `playback_events` (`timestamp`)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE lyrics_cache ADD COLUMN creditsJson TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE lyrics_cache ADD COLUMN spotifyTrackId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE lyrics_cache ADD COLUMN fetchedAtMs INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Each credited artist (and its YouTube channel), so Stats credits collabs per artist.
                db.execSQL("ALTER TABLE tracks ADD COLUMN artistsJson TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val playlists = linkedMapOf<String, MutableList<com.auralis.music.domain.model.Track>>()
                db.query("""
                    SELECT p.playlistId, t.id, t.title, t.artist, t.album, t.duration
                    FROM playlist_tracks p JOIN tracks t ON t.id = p.trackId
                    ORDER BY p.playlistId, p.position
                """.trimIndent()).use { cursor ->
                    while (cursor.moveToNext()) {
                        playlists.getOrPut(cursor.getString(0)) { mutableListOf() }.add(
                            com.auralis.music.domain.model.Track(
                                id = cursor.getString(1), title = cursor.getString(2),
                                artist = cursor.getString(3), album = cursor.getString(4),
                                duration = cursor.getLong(5)
                            )
                        )
                    }
                }
                for ((playlistId, tracks) in playlists) {
                    val unique = com.auralis.music.data.repository.uniquePlaylistRecordings(tracks)
                    if (tracks.size == unique.size) continue
                    db.execSQL("DELETE FROM playlist_tracks WHERE playlistId = ?", arrayOf(playlistId))
                    unique.forEachIndexed { position, track ->
                        db.execSQL(
                            "INSERT INTO playlist_tracks (playlistId, trackId, position) VALUES (?, ?, ?)",
                            arrayOf(playlistId, track.id, position)
                        )
                    }
                }
            }
        }

        @Volatile
        private var instance: AuralisDatabase? = null

        fun getInstance(context: Context): AuralisDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AuralisDatabase::class.java,
                    DATABASE_NAME
                )
                .addMigrations(MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
                .fallbackToDestructiveMigration()
                .addCallback(object : RoomDatabase.Callback() {
                    // A fresh or wiped database has none of the account's listens; let them restore.
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        com.auralis.music.data.sync.StatsCloudSync.forgetRestores(context)
                    }

                    override fun onDestructiveMigration(db: SupportSQLiteDatabase) {
                        com.auralis.music.data.sync.StatsCloudSync.forgetRestores(context)
                    }
                })
                .build()
                .also { instance = it }
            }
        }
    }
}
