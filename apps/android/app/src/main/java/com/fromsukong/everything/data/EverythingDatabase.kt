package com.fromsukong.everything.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [OutboxEntity::class, SnapshotEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class EverythingDatabase : RoomDatabase() {
    abstract fun outboxDao(): OutboxDao

    companion object {
        const val SNAPSHOT_TODAY_KEY = "today"
        private const val DATABASE_NAME = "everything.db"

        @Volatile
        private var instance: EverythingDatabase? = null

        fun getInstance(context: Context): EverythingDatabase {
            val current = instance
            if (current != null) return current
            return synchronized(this) {
                val existing = instance
                if (existing != null) {
                    existing
                } else {
                    val created = Room.databaseBuilder(
                        context.applicationContext,
                        EverythingDatabase::class.java,
                        DATABASE_NAME,
                    ).build()
                    instance = created
                    created
                }
            }
        }
    }
}
