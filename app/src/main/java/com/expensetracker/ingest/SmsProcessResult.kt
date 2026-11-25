package com.expensetracker.ingest

import com.expensetracker.domain.parse.ParseFailure
import java.util.UUID

/** Outcome of processing one stored raw SMS row. */
sealed interface SmsProcessResult {

    data class Persisted(
        val rawSmsId: Long,
        val transactionId: UUID,
    ) : SmsProcessResult

    data class AlreadyProcessed(
        val rawSmsId: Long,
        val transactionId: UUID,
    ) : SmsProcessResult

    /** The raw row disappeared (for example retention purged it). No-op. */
    data class RawSmsMissing(val rawSmsId: Long) : SmsProcessResult

    /**
     * The parser could not produce a transaction. The encrypted raw row stays
     * for a future reparse, and the worker must report success so WorkManager
     * does not loop forever.
     */
    data class ParseFailed(
        val rawSmsId: Long,
        val failure: ParseFailure?,
    ) : SmsProcessResult
}
