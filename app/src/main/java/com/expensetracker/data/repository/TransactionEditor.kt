package com.expensetracker.data.repository

import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionEdit
import java.time.Instant
import java.util.UUID

/**
 * Write seam for user-authored rows and corrections.
 *
 * A manual create inserts the canonical transaction and its PENDING outbox row
 * in one database transaction. An edit re-queues the outbox row so the
 * corrected values are uploaded even when the original row had already synced.
 */
interface TransactionEditor {

    /** Returns the persisted manual row so post-save hooks can run immediately. */
    suspend fun createManualTransaction(
        manual: ManualTransaction,
        now: Instant = Instant.now(),
    ): Transaction

    /** Returns false when no transaction exists for [id]. */
    suspend fun updateTransaction(
        id: UUID,
        edit: TransactionEdit,
        now: Instant = Instant.now(),
    ): Boolean
}
