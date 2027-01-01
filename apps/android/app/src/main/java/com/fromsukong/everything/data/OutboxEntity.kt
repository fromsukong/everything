package com.fromsukong.everything.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "outbox",
    indices = [Index(value = ["idempotency_key"], unique = true)],
)
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "idempotency_key")
    val idempotencyKey: String,
    val kind: String,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,
    @ColumnInfo(name = "last_error")
    val lastError: String? = null,
    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long,
    @ColumnInfo(name = "not_before_ms", defaultValue = "0")
    val notBeforeMs: Long = 0L,
    @ColumnInfo(name = "dead", defaultValue = "0")
    val dead: Boolean = false,
)

/**
 * Optional read-only snapshot of the latest server response for offline viewing.
 * Server remains strictly authoritative for all state and writes.
 */
@Entity(tableName = "snapshots")
data class SnapshotEntity(
    @PrimaryKey
    val key: String,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    @ColumnInfo(name = "fetched_at_ms")
    val fetchedAtMs: Long,
)
