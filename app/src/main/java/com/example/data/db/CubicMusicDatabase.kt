package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.db.dao.DownloadAndCacheDao
import com.example.data.db.dao.HistoryAndStatsDao
import com.example.data.db.dao.LyricsDao
import com.example.data.db.dao.PlaylistDao
import com.example.data.db.dao.SearchAndSessionDao
import com.example.data.db.dao.SongDao
import com.example.data.db.entities.AccountSessionEntity
import com.example.data.db.entities.DownloadEntryEntity
import com.example.data.db.entities.ListeningEventEntity
import com.example.data.db.entities.LyricsEntity
import com.example.data.db.entities.PlaybackCacheEntity
import com.example.data.db.entities.PlaylistEntity
import com.example.data.db.entities.PlaylistSongCrossRef
import com.example.data.db.entities.SearchHistoryEntity
import com.example.data.db.entities.SongEntity

@Database(
    entities = [
        SongEntity::class,
        PlaylistEntity::class,
        PlaylistSongCrossRef::class,
        ListeningEventEntity::class,
        LyricsEntity::class,
        DownloadEntryEntity::class,
        PlaybackCacheEntity::class,
        SearchHistoryEntity::class,
        AccountSessionEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class CubicMusicDatabase : RoomDatabase() {

    abstract fun songDao(): SongDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun historyAndStatsDao(): HistoryAndStatsDao
    abstract fun lyricsDao(): LyricsDao
    abstract fun downloadAndCacheDao(): DownloadAndCacheDao
    abstract fun searchAndSessionDao(): SearchAndSessionDao

    companion object {
        const val DATABASE_NAME = "cubic_music.db"

        /**
         * Non-destructive migration from initial v1 schema to v2:
         * adds client-memory tracking on songs and account_sessions table for optional YTM sync.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN ytmClientLastWorked TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS account_sessions (
                        sessionId TEXT NOT NULL PRIMARY KEY,
                        accountName TEXT NOT NULL,
                        accountEmail TEXT,
                        authUser TEXT NOT NULL,
                        pageId TEXT,
                        avatarUrl TEXT,
                        isActive INTEGER NOT NULL,
                        isUserLoggedOut INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * Non-destructive migration from v2 to v3:
         * - Adds persisted `cookieHeader` column on `account_sessions`
         * - Deduplicates any existing playlists sharing the same non-null `browseId` while preserving song mappings
         * - Recreates `index_playlists_browseId` as a UNIQUE index
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE account_sessions ADD COLUMN cookieHeader TEXT")

                // Preserve song mappings on duplicate browseId playlists by copying them to the earliest kept playlistId
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO playlist_song_map (playlistId, mediaId, position, addedAtMs)
                    SELECT keeper.keepId, m.mediaId, m.position, m.addedAtMs
                    FROM playlist_song_map m
                    INNER JOIN playlists p ON m.playlistId = p.playlistId
                    INNER JOIN (
                        SELECT browseId, MIN(playlistId) AS keepId
                        FROM playlists
                        WHERE browseId IS NOT NULL
                        GROUP BY browseId
                        HAVING COUNT(*) > 1
                    ) keeper ON p.browseId = keeper.browseId
                    WHERE p.playlistId != keeper.keepId
                    """.trimIndent(),
                )

                // Delete duplicate browseId playlist rows (keeping MIN(playlistId))
                db.execSQL(
                    """
                    DELETE FROM playlists
                    WHERE browseId IS NOT NULL
                      AND playlistId NOT IN (
                          SELECT MIN(playlistId)
                          FROM playlists
                          WHERE browseId IS NOT NULL
                          GROUP BY browseId
                      )
                    """.trimIndent(),
                )

                db.execSQL("DROP INDEX IF EXISTS index_playlists_browseId")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_playlists_browseId ON playlists (browseId)",
                )
            }
        }

        @Volatile
        private var instance: CubicMusicDatabase? = null

        fun getInstance(context: Context): CubicMusicDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CubicMusicDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
