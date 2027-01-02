package com.fromsukong.everything.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "tracked_events",
    indices = [Index(value = ["occurredAtMs"])],
)
data class TrackedEventEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val occurredAtMs: Long,
    val payload: String,
)

@Dao
interface TrackedEventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(event: TrackedEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(events: List<TrackedEventEntity>)

    @Query(
        """
        DELETE FROM tracked_events
        WHERE id IN (
            SELECT id FROM tracked_events
            ORDER BY occurredAtMs ASC, id ASC
            LIMIT MAX(0, (SELECT COUNT(*) FROM tracked_events) - :maxRows)
        )
        """,
    )
    suspend fun trimToMax(maxRows: Int = MAX_ROWS)

    @Transaction
    suspend fun record(event: TrackedEventEntity, maxRows: Int = MAX_ROWS) {
        insertIgnore(event)
        trimToMax(maxRows)
    }

    @Transaction
    suspend fun recordAll(events: List<TrackedEventEntity>, maxRows: Int = MAX_ROWS) {
        if (events.isEmpty()) return
        insertIgnoreAll(events)
        trimToMax(maxRows)
    }

    @Query("SELECT * FROM tracked_events ORDER BY occurredAtMs ASC, id ASC LIMIT :limit")
    suspend fun listOldest(limit: Int): List<TrackedEventEntity>

    @Query("DELETE FROM tracked_events WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("SELECT COUNT(*) FROM tracked_events")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM tracked_events")
    suspend fun count(): Int

    companion object {
        const val MAX_ROWS = 200_000
    }
}
