package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import java.time.Instant

/**
 * Durable sync queue. One row per entity (`entityType` + `entityId`); the
 * unique index makes enqueueing idempotent.
 *
 * There is deliberately no foreign key: a single table cannot reference three
 * parents, and profiles/categories are soft-deleted, never removed. The sync
 * engine defends against a missing transaction/profile/category by blocking
 * that row instead of looping on it.
 */
@Entity(
    tableName = "outbox",
    indices = [
        Index(value = ["entityType", "entityId"], unique = true),
        Index(value = ["state"]),
        Index(value = ["nextAttemptAt"]),
    ],
)
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val entityType: OutboxEntityType,
    val entityId: String,
    val state: OutboxState,
    val attemptCount: Int = 0,
    val lastError: String? = null,
    val nextAttemptAt: Instant? = null,
    val createdAt: Instant,
)
