package com.expensetracker.ingest

import com.expensetracker.data.config.BankConfigRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What one inbox scan did. All counts are derived from [SmsIngestResult], so
 * an imported message follows exactly the same allowlist, prefilter, and
 * deduplication rules as a live broadcast.
 */
data class InboxImportResult(
    val scanned: Int = 0,
    val queued: Int = 0,
    val alreadyQueued: Int = 0,
    val alreadyProcessed: Int = 0,
    val rejected: Int = 0,
    val unknownSender: Int = 0,
    val truncated: Boolean = false,
) {
    /** Raw rows that still need [ProcessSmsWorker]. */
    val waitingForParsing: Int get() = queued + alreadyQueued
}

interface SmsInboxImporter {
    suspend fun import(limit: Int = SmsInboxReader.DEFAULT_LIMIT): InboxImportResult
}

/**
 * Imports existing inbox messages through the same raw-first pipeline as live
 * SMS. It intentionally does not parse inline: every candidate gets an
 * encrypted raw row and a unique worker, so a long import cannot lose a
 * message or block the UI thread.
 *
 * Re-running an import is safe. Duplicate fingerprints are reported by
 * [SmsIngestor] and existing unsynced raw rows are enqueued again with
 * `ExistingWorkPolicy.KEEP`.
 */
@Singleton
class DefaultSmsInboxImporter @Inject constructor(
    private val reader: SmsInboxReader,
    private val bankConfigRepository: BankConfigRepository,
    private val ingestor: SmsIngestor,
    private val workScheduler: SmsWorkScheduler,
) : SmsInboxImporter {

    override suspend fun import(limit: Int): InboxImportResult {
        val allowedSenders = bankConfigRepository.directory().senders
        val read = reader.read(allowedSenders, limit)

        var queued = 0
        var alreadyQueued = 0
        var alreadyProcessed = 0
        var rejected = 0
        var unknownSender = 0

        read.messages.forEach { message ->
            val result = ingestor.ingest(
                SmsPayload(
                    sender = message.sender,
                    body = message.body,
                    receivedAt = message.receivedAt,
                    subscriptionId = message.subscriptionId,
                ),
            )
            when (result) {
                is SmsIngestResult.Scheduled -> queued += 1
                is SmsIngestResult.Pending -> alreadyQueued += 1

                SmsIngestResult.AlreadyProcessed -> alreadyProcessed += 1
                SmsIngestResult.UnknownSender -> unknownSender += 1
                is SmsIngestResult.Rejected -> rejected += 1
            }
            result.rawSmsIdToSchedule?.let(workScheduler::enqueue)
        }

        return InboxImportResult(
            scanned = read.messages.size,
            queued = queued,
            alreadyQueued = alreadyQueued,
            alreadyProcessed = alreadyProcessed,
            rejected = rejected,
            unknownSender = unknownSender,
            truncated = read.truncated,
        )
    }
}
