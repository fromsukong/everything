package com.fromsukong.everything.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entry: OutboxEntity): Long

    @Query("SELECT * FROM outbox WHERE idempotency_key = :key LIMIT 1")
    suspend fun findByIdempotencyKey(key: String): OutboxEntity?

    @Query(
        """
        UPDATE outbox
        SET kind = :kind,
            payload_json = :payloadJson,
            retry_count = 0,
            last_error = NULL,
            not_before_ms = :notBeforeMs,
            dead = 0
        WHERE id = :id
        """,
    )
    suspend fun replaceRow(
        id: Long,
        kind: String,
        payloadJson: String,
        notBeforeMs: Long,
    )

    @Transaction
    suspend fun upsertByIdempotencyKey(entry: OutboxEntity) {
        val existing = findByIdempotencyKey(entry.idempotencyKey)
        if (existing != null) {
            replaceRow(
                id = existing.id,
                kind = entry.kind,
                payloadJson = entry.payloadJson,
                notBeforeMs = entry.notBeforeMs,
            )
        } else {
            insertIgnore(entry)
        }
    }

    @Query(
        """
        SELECT * FROM outbox
        WHERE dead = 0 AND not_before_ms <= :nowMs
        ORDER BY created_at_ms ASC, id ASC
        LIMIT :limit
        """,
    )
    suspend fun listPending(nowMs: Long = System.currentTimeMillis(), limit: Int = 50): List<OutboxEntity>

    @Query("SELECT * FROM outbox ORDER BY created_at_ms ASC, id ASC")
    suspend fun listAll(): List<OutboxEntity>

    @Query("SELECT * FROM outbox WHERE dead = 0 ORDER BY created_at_ms ASC, id ASC")
    fun observePendingRows(): Flow<List<OutboxEntity>>

    @Query("SELECT COUNT(*) FROM outbox WHERE dead = 0")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox WHERE dead = 1")
    fun observeDeadCount(): Flow<Int>

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM outbox WHERE idempotency_key = :key")
    suspend fun deleteByIdempotencyKey(key: String)

    @Query("DELETE FROM outbox WHERE idempotency_key IN (:keys)")
    suspend fun deleteByIdempotencyKeys(keys: List<String>)

    @Query("UPDATE outbox SET not_before_ms = 0 WHERE idempotency_key = :key")
    suspend fun markReadyNow(key: String)

    @Query("UPDATE outbox SET retry_count = retry_count + 1, last_error = :error WHERE id = :id")
    suspend fun recordFailure(id: Long, error: String)

    @Query("UPDATE outbox SET last_error = :error WHERE id = :id")
    suspend fun recordLastError(id: Long, error: String)

    @Query("UPDATE outbox SET dead = 1, retry_count = retry_count + 1, last_error = :error WHERE id = :id")
    suspend fun markDead(id: Long, error: String)

    @Query("UPDATE outbox SET not_before_ms = :notBeforeMs, last_error = :error WHERE id = :id")
    suspend fun deferRow(id: Long, notBeforeMs: Long, error: String)

    @Query("UPDATE outbox SET not_before_ms = 0 WHERE kind IN ('money_notification', 'money_statement')")
    suspend fun wakeMoneyRows()

    @Query("UPDATE outbox SET dead = 0, retry_count = 0, last_error = NULL, not_before_ms = 0 WHERE dead = 1")
    suspend fun retryDead()

    @Query("DELETE FROM outbox WHERE dead = 1 AND kind NOT IN ('money_notification', 'money_statement')")
    suspend fun discardDead()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(snapshot: SnapshotEntity)

    @Query("SELECT * FROM snapshots WHERE key = :key LIMIT 1")
    suspend fun getSnapshot(key: String): SnapshotEntity?

    @Query("SELECT * FROM snapshots WHERE key = :key LIMIT 1")
    fun observeSnapshot(key: String): Flow<SnapshotEntity?>
}
