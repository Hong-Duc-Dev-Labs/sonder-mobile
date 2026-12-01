package dev.sonder.mobile.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LocalRootEntity::class,
        LocalAlbumEntity::class,
        LocalTrackEntity::class,
        LocalTrackFtsEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class LocalLibraryDatabase : RoomDatabase() {
    abstract fun rootDao(): LocalRootDao
    abstract fun albumDao(): LocalAlbumDao
    abstract fun trackDao(): LocalTrackDao

    companion object {
        @Volatile
        private var instance: LocalLibraryDatabase? = null

        fun getInstance(context: Context): LocalLibraryDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalLibraryDatabase::class.java,
                    "sonder_local_library.db",
                ).build().also { instance = it }
            }
        }
    }
}
