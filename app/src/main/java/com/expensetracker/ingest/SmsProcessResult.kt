package com.expensetracker.ingest

import com.expensetracker.domain.model.ReviewReason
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

    /**
     * The message is durable in the review queue and no transaction exists.
     * [reviewItemId] is stable until the user approves or rejects it.
     */
    data class QueuedForReview(
        val rawSmsId: Long,
        val reviewItemId: String,
        val reason: ReviewReason,
    ) : SmsProcessResult

    /**
     * The message matches a rejected tombstone. It was skipped before parsing
     * and its raw row was removed.
     */
    data class SkippedRejected(val rawSmsId: Long) : SmsProcessResult
}
