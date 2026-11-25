package com.expensetracker.ingest

import com.expensetracker.data.config.BankConfigRepository
import com.expensetracker.data.repository.RawSmsInsertResult
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.domain.model.SmsFingerprint
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Raw-first ingestion use case for one reassembled SMS.
 *
 * The allowlist and candidate filter run before any database write. The body is
 * then stored (SQLCipher encrypts the database) and its fingerprint is the
 * deduplication key. Parsing happens later in [ProcessSmsWorker], so a slow
 * model can never lose a message.
 */
@Singleton
class SmsIngestor @Inject constructor(
    private val repository: TransactionRepository,
    private val bankConfigRepository: BankConfigRepository,
) {

    suspend fun ingest(payload: SmsPayload): SmsIngestResult {
        val bank = bankConfigRepository.directory().bankForSender(payload.sender)
            ?: return SmsIngestResult.UnknownSender

        val candidate = SmsCandidateFilter.classify(payload.body)
        if (candidate is SmsCandidate.Rejected) {
            return SmsIngestResult.Rejected(candidate.reason)
        }

        val draft = RawSmsDraft(
            fingerprint = SmsFingerprint.compute(
                sender = payload.sender,
                receivedAt = payload.receivedAt,
                body = payload.body,
            ),
            sender = payload.sender,
            body = payload.body,
            receivedAt = payload.receivedAt,
            subscriptionId = payload.subscriptionId,
            bankId = bank.id,
        )

        return when (val inserted = repository.insertRawSms(draft)) {
            is RawSmsInsertResult.Inserted -> SmsIngestResult.Scheduled(inserted.rawSmsId)
            is RawSmsInsertResult.Existing -> {
                if (repository.findTransactionForRawSms(inserted.rawSmsId) != null) {
                    SmsIngestResult.AlreadyProcessed
                } else {
                    SmsIngestResult.Pending(inserted.rawSmsId)
                }
            }
        }
    }
}
