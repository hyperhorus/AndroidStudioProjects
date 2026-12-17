package com.mimusicamusica94.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [FavoriteEntity::class, PlaylistEntity::class, PlaylistTrackCrossRef::class],
    version = 1,
    exportSchema = false
)
abstract class `MusicDatabase.kt` : RoomDatabase() {
    abstract fun musicDao(): `MusicDao.kt`

    companion object {
        @Volatile
        private var INSTANCE: `MusicDatabase.kt`? = null

        fun getDatabase(context: Context): `MusicDatabase.kt` {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    `MusicDatabase.kt`::class.java,
                    "music_app_database"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}