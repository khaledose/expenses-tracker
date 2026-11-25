package com.expensetracker.data.repository

import java.util.UUID

/** Outcome of the atomic raw-SMS + transaction + outbox persist path. */
sealed interface PersistResult {

    data class Inserted(
        val rawSmsId: Long,
        val transactionId: UUID,
    ) : PersistResult

    /** The SMS fingerprint already exists; nothing was written. */
    data object DuplicateRawSms : PersistResult
}
