package com.expensetracker.data.repository

import com.expensetracker.domain.model.TransactionEdit
import java.time.Instant
import java.util.UUID

/**
 * Write seam for user corrections. An edit re-queues the outbox row so the
 * corrected values are uploaded even when the original row had already synced.
 */
interface TransactionEditor {

    /** Returns false when no transaction exists for [id]. */
    suspend fun updateTransaction(
        id: UUID,
        edit: TransactionEdit,
        now: Instant = Instant.now(),
    ): Boolean
}
