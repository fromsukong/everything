package com.fromsukong.everything.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entry: OutboxEntity): Long

    @Query("SELECT * FROM outbox ORDER BY created_at_ms ASC, id ASC LIMIT :limit")
    suspend fun listPending(limit: Int = 50): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox")
    fun observePendingCount(): Flow<Int>

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE outbox SET retry_count = retry_count + 1, last_error = :error WHERE id = :id")
    suspend fun recordFailure(id: Long, error: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(snapshot: SnapshotEntity)

    @Query("SELECT * FROM snapshots WHERE key = :key LIMIT 1")
    suspend fun getSnapshot(key: String): SnapshotEntity?

    @Query("SELECT * FROM snapshots WHERE key = :key LIMIT 1")
    fun observeSnapshot(key: String): Flow<SnapshotEntity?>
}
