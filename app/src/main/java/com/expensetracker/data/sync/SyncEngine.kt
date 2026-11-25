package com.expensetracker.data.sync

import com.expensetracker.domain.model.OutboxItem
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
 * as an outbox row whose transaction vanished).
 */
interface SyncStore {
    suspend fun pendingOutbox(now: Instant, limit: Int): List<OutboxItem>

    suspend fun findTransaction(id: UUID): Transaction?

    suspend fun markSynced(transactionId: UUID, serverId: String?, now: Instant): Boolean

    suspend fun markBlocked(transactionId: UUID, error: String?): Boolean

    suspend fun markRetry(transactionId: UUID, error: String?, nextAttemptAt: Instant?): Boolean
}
