package com.fromsukong.everything.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [OutboxEntity::class, SnapshotEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class EverythingDatabase : RoomDatabase() {
    abstract fun outboxDao(): OutboxDao

    companion object {
        const val SNAPSHOT_TODAY_KEY = "today"
        private const val DATABASE_NAME = "everything.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE outbox ADD COLUMN not_before_ms INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE outbox ADD COLUMN dead INTEGER NOT NULL DEFAULT 0")
            }
        }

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
                    )
                        .addMigrations(MIGRATION_1_2)
                        .build()
                    instance = created
                    created
                }
            }
        }
    }
}
