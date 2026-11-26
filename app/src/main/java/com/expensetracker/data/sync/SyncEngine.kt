package com.expensetracker.data.sync

import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxItem
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.Transaction
import java.time.Instant
import java.util.UUID

/** Terminal state of one engine run. */
sealed interface SyncRunResult {
    /** The outbox was drained (or is empty). */
    data object Completed : SyncRunResult

    /** More due rows remain after the per-run batch limit; run again promptly. */
    data object HasMore : SyncRunResult

    /** A retryable batch-level failure (network, 5xx, 408/429, malformed body). */
    data object Transient : SyncRunResult

    /** The server rejected the token; rows stay pending for a manual/periodic retry. */
    data object AuthFailure : SyncRunResult

    /** No base URL or no token; no request was attempted. */
    data object NotConfigured : SyncRunResult
}

/**
 * Single-flight outbox drain. Implementations must be safe to call from the
 * one-time worker, the periodic worker, and the connectivity callback.
 */
interface SyncEngine {
    suspend fun syncOnce(): SyncRunResult
}

/**
 * The subset of repository operations the engine needs. Keeping it narrow lets
 * unit tests substitute an in-memory store (including impossible states such
 * as an outbox row whose entity vanished).
 *
 * Every mutation is keyed by the full [OutboxItem] so a profile edit cannot
 * accidentally transition a transaction row with the same string id.
 */
interface SyncStore {
    suspend fun pendingOutbox(
        now: Instant,
        limit: Int,
        entityType: OutboxEntityType,
    ): List<OutboxItem>

    /** Parent lookup used to decide whether a transaction may be sent. */
    suspend fun outboxFor(entityType: OutboxEntityType, entityId: String): OutboxItem?

    /**
     * Bootstrap seam: insert PENDING rows for live parents that predate the
     * multi-entity queue (seeded categories and the Cash profile). Must be
     * idempotent and must not reset an existing row.
     */
    suspend fun ensureParentRowsExist(now: Instant) = Unit

    /** Number of due PENDING rows across all entity kinds. */
    suspend fun duePendingCount(now: Instant): Int = 0

    suspend fun findTransaction(id: UUID): Transaction?

    suspend fun findProfile(id: String): Profile?

    suspend fun findCategory(id: String): CategoryRecord?

    suspend fun markSynced(item: OutboxItem, serverId: String?, now: Instant): Boolean

    suspend fun markBlocked(item: OutboxItem, error: String?): Boolean

    suspend fun markRetry(
        item: OutboxItem,
        error: String?,
        nextAttemptAt: Instant?,
    ): Boolean
}
