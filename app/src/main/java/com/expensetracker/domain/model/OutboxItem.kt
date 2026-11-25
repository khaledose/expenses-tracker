package com.expensetracker.domain.model

import java.time.Instant
import java.util.UUID

/** A transaction waiting to be uploaded to the sync API. */
data class OutboxItem(
    val id: Long,
    val transactionId: UUID,
    val state: OutboxState,
    val attemptCount: Int,
    val lastError: String?,
    val nextAttemptAt: Instant?,
    val createdAt: Instant,
)
