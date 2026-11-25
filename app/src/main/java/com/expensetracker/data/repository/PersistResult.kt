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

/** Result of the raw-first insert used by the SMS receiver. */
sealed interface RawSmsInsertResult {

    data class Inserted(val rawSmsId: Long) : RawSmsInsertResult

    /** Same fingerprint delivered again; [rawSmsId] is the original row. */
    data class Existing(val rawSmsId: Long) : RawSmsInsertResult
}

/** Result of persisting a transaction against an already stored raw SMS row. */
sealed interface RawTransactionPersistResult {

    data class Inserted(val transactionId: UUID) : RawTransactionPersistResult

    /** A transaction already exists for this raw row; nothing was written. */
    data class AlreadyExists(val transactionId: UUID) : RawTransactionPersistResult

    /** The raw row was purged between loading and persisting. */
    data object RawSmsMissing : RawTransactionPersistResult
}
