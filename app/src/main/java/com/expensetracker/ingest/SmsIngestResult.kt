package com.expensetracker.ingest

/**
 * Outcome of handing one [SmsPayload] to [SmsIngestor].
 *
 * Every successful storage outcome carries the raw row id. [Scheduled] means a
 * brand-new row was written; [Pending] means a duplicate delivery found an
 * existing raw row that still has no transaction and should be processed
 * again. [AlreadyProcessed] must not enqueue work.
 */
sealed interface SmsIngestResult {

    data class Scheduled(val rawSmsId: Long) : SmsIngestResult

    data class Pending(val rawSmsId: Long) : SmsIngestResult

    data object AlreadyProcessed : SmsIngestResult

    data object UnknownSender : SmsIngestResult

    data class Rejected(val reason: SmsRejectionReason) : SmsIngestResult
}

/**
 * The raw row id that still needs processing, or null when work must not be
 * scheduled. `AlreadyProcessed`, unknown senders, and prefiltered messages
 * never enqueue a worker.
 */
val SmsIngestResult.rawSmsIdToSchedule: Long?
    get() = when (this) {
        is SmsIngestResult.Scheduled -> rawSmsId
        is SmsIngestResult.Pending -> rawSmsId
        SmsIngestResult.AlreadyProcessed,
        SmsIngestResult.UnknownSender,
        is SmsIngestResult.Rejected,
        -> null
    }
