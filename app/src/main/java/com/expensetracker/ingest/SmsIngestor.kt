package com.expensetracker.ingest

import androidx.room.withTransaction
import com.expensetracker.data.config.BankResolver
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.RawSmsInsertResult
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.domain.model.SmsFingerprint
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Raw-first ingestion use case for one reassembled SMS.
 *
 * The candidate filter runs before any database write or bank creation, so OTP,
 * marketing, and balance-only texts can never create a bank. A known sender is
 * stored immediately. An unknown sender is only stored when auto-create is on
 * and the message passes [GenericFinancialGate]; the bank and its sender id are
 * created in the same database transaction as the raw row.
 *
 * Parsing happens later in [ProcessSmsWorker], so a slow model can never lose a
 * message.
 */
@Singleton
class SmsIngestor @Inject constructor(
    private val database: ExpensesDatabase,
    private val repository: TransactionRepository,
    private val bankResolver: BankResolver,
    private val bankRepository: BankRepository,
    private val settingsRepository: SettingsRepository,
) {

    suspend fun ingest(payload: SmsPayload): SmsIngestResult {
        val candidate = SmsCandidateFilter.classify(payload.body)
        if (candidate is SmsCandidate.Rejected) {
            return SmsIngestResult.Rejected(candidate.reason)
        }

        val resolved = bankResolver.resolveBySender(payload.sender)
        if (resolved != null) {
            return store(payload, resolved.id)
        }

        if (!settingsRepository.settings.first().autoCreateEnabled) {
            return SmsIngestResult.UnknownSender
        }
        if (!GenericFinancialGate.passes(payload.body, payload.receivedAt)) {
            return SmsIngestResult.UnknownSender
        }

        // The bank, its sender binding, and the raw row commit together so a
        // crash cannot leave a bank without the message that created it.
        val inserted = database.withTransaction {
            val bank = bankRepository.ensureAutoCreatedBank(payload.sender)
            repository.insertRawSms(draft(payload, bank.id))
        }
        return toResult(inserted)
    }

    private suspend fun store(payload: SmsPayload, bankId: String): SmsIngestResult {
        val inserted = repository.insertRawSms(draft(payload, bankId))
        return toResult(inserted)
    }

    private suspend fun toResult(inserted: RawSmsInsertResult): SmsIngestResult =
        when (inserted) {
            is RawSmsInsertResult.Inserted -> SmsIngestResult.Scheduled(inserted.rawSmsId)
            is RawSmsInsertResult.Existing -> {
                if (repository.findTransactionForRawSms(inserted.rawSmsId) != null) {
                    SmsIngestResult.AlreadyProcessed
                } else {
                    SmsIngestResult.Pending(inserted.rawSmsId)
                }
            }
        }

    private fun draft(payload: SmsPayload, bankId: String): RawSmsDraft = RawSmsDraft(
        fingerprint = SmsFingerprint.compute(
            sender = payload.sender,
            receivedAt = payload.receivedAt,
            body = payload.body,
        ),
        sender = payload.sender,
        body = payload.body,
        receivedAt = payload.receivedAt,
        subscriptionId = payload.subscriptionId,
        bankId = bankId,
    )
}
