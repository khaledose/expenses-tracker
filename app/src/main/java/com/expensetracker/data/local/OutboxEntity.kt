package com.expensetracker.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.expensetracker.domain.model.OutboxState
import java.time.Instant

/**
 * Durable sync queue. One row per transaction; the unique transactionId index
 * makes enqueueing idempotent.
 */
@Entity(
    tableName = "outbox",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["transactionId"], unique = true),
        Index(value = ["state"]),
        Index(value = ["nextAttemptAt"]),
    ],
)
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val transactionId: String,
    val state: OutboxState,
    val attemptCount: Int = 0,
    val lastError: String? = null,
    val nextAttemptAt: Instant? = null,
    val createdAt: Instant,
)
