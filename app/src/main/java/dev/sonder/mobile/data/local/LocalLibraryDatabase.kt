package dev.sonder.mobile.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        LocalRootEntity::class,
        LocalAlbumEntity::class,
        LocalTrackEntity::class,
        LocalTrackFtsEntity::class,
        LocalPlaylistEntity::class,
        LocalPlaylistTrackEntity::class,
        LocalPlayHistoryEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class LocalLibraryDatabase : RoomDatabase() {
    abstract fun rootDao(): LocalRootDao
    abstract fun albumDao(): LocalAlbumDao
    abstract fun trackDao(): LocalTrackDao
    abstract fun playlistDao(): LocalPlaylistDao
    abstract fun playHistoryDao(): LocalPlayHistoryDao

    companion object {
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_tracks ADD COLUMN rgTrackGain REAL")
                db.execSQL("ALTER TABLE local_tracks ADD COLUMN rgTrackPeak REAL")
                db.execSQL("ALTER TABLE local_tracks ADD COLUMN rgAlbumGain REAL")
                db.execSQL("ALTER TABLE local_tracks ADD COLUMN rgAlbumPeak REAL")
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_playlists` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_playlist_tracks` (
                        `playlistId` INTEGER NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`playlistId`, `trackId`),
                        FOREIGN KEY(`playlistId`) REFERENCES `local_playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`trackId`) REFERENCES `local_tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_local_playlist_tracks_playlistId` ON `local_playlist_tracks` (`playlistId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_local_playlist_tracks_trackId` ON `local_playlist_tracks` (`trackId`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_play_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `trackId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT,
                        `album` TEXT NOT NULL,
                        `artHash` TEXT,
                        `durationMs` INTEGER NOT NULL,
                        `playedAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_local_play_history_trackId` ON `local_play_history` (`trackId`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_local_play_history_playedAt` ON `local_play_history` (`playedAt`)",
                )
            }
        }

        @Volatile
        private var instance: LocalLibraryDatabase? = null

        fun getInstance(context: Context): LocalLibraryDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalLibraryDatabase::class.java,
                    "sonder_local_library.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
            }
        }
    }
}
