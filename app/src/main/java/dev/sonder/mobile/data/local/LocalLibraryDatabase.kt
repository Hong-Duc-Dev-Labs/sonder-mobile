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
    ],
    version = 2,
    exportSchema = false,
)
abstract class LocalLibraryDatabase : RoomDatabase() {
    abstract fun rootDao(): LocalRootDao
    abstract fun albumDao(): LocalAlbumDao
    abstract fun trackDao(): LocalTrackDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_tracks ADD COLUMN rgTrackGain REAL")
                db.execSQL("ALTER TABLE local_tracks ADD COLUMN rgTrackPeak REAL")
                db.execSQL("ALTER TABLE local_tracks ADD COLUMN rgAlbumGain REAL")
                db.execSQL("ALTER TABLE local_tracks ADD COLUMN rgAlbumPeak REAL")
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
                ).addMigrations(MIGRATION_1_2).build().also { instance = it }
            }
        }
    }
}
