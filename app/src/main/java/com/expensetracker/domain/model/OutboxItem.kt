package com.expensetracker.domain.model

import java.time.Instant

/**
 * The entity kind an outbox row tracks. One row per `(entityType, entityId)`,
 * so a profile edit and a transaction edit can never collide.
 *
 * The sync engine always drains in [SYNC_ORDER]: a transaction can reference a
 * profile/category, but never the other way round.
 */
enum class OutboxEntityType {
    CATEGORY,
    PROFILE,
    TRANSACTION,
    ;

    companion object {
        /** Parents first so a transaction never references an unsynced parent. */
        val SYNC_ORDER: List<OutboxEntityType> = listOf(CATEGORY, PROFILE, TRANSACTION)
    }
}

/** An entity waiting to be uploaded to the sync API. */
data class OutboxItem(
    val id: Long,
    val entityType: OutboxEntityType,
    val entityId: String,
    val state: OutboxState,
    val attemptCount: Int,
    val lastError: String?,
    val nextAttemptAt: Instant?,
    val createdAt: Instant,
)
