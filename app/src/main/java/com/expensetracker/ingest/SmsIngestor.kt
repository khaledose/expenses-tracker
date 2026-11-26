package com.expensetracker.ingest

import androidx.room.withTransaction
import com.expensetracker.data.config.BankResolver
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.RawSmsInsertResult
import com.expensetracker.data.repository.SenderRoute
import com.expensetracker.data.repository.SenderRouteResolver
import com.expensetracker.data.repository.SenderRouteSource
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
 * marketing, and balance-only texts can never create a bank. The sender then
 * resolves through [SenderRouteResolver] in the fixed two-level order:
 *
 * 1. a wallet override stores the raw row against the wallet group's internal
 *    bank (created atomically when the group has none),
 * 2. a global sender stores the raw row against the bank that owns the group,
 * 3. otherwise the asset fallback keeps legacy/bank-template senders working,
 *    and finally an unknown sender is only stored when auto-create is on and
 *    the message passes [GenericFinancialGate]. The bank, its sender id, and
 *    its BANK group are created in the same database transaction as the raw row.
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
    private val senderRouteResolver: SenderRouteResolver,
    private val settingsRepository: SettingsRepository,
) {

    suspend fun ingest(payload: SmsPayload): SmsIngestResult {
        val candidate = SmsCandidateFilter.classify(payload.body)
        if (candidate is SmsCandidate.Rejected) {
            return SmsIngestResult.Rejected(candidate.reason)
        }

        val route = senderRouteResolver.resolve(payload.sender)
        when (route.source) {
            SenderRouteSource.WALLET_OVERRIDE -> {
                overrideBankId(route, payload.sender)?.let { bankId ->
                    return store(payload, bankId)
                }
            }

            SenderRouteSource.GROUP_SENDER -> {
                route.bank?.let { return store(payload, it.id) }
            }

            SenderRouteSource.UNKNOWN -> Unit
        }

        // Seeded bank templates and legacy databases may not carry the sender
        // row yet; the asset lookup keeps those known senders working without
        // opening the unknown-sender gate.
        bankResolver.resolveBySender(payload.sender)?.let { resolved ->
            return store(payload, resolved.id)
        }

        if (!settingsRepository.settings.first().autoCreateEnabled) {
            return SmsIngestResult.UnknownSender
        }
        if (!GenericFinancialGate.passes(payload.body, payload.receivedAt)) {
            return SmsIngestResult.UnknownSender
        }

        // The bank, its sender binding, its BANK group, and the raw row commit
        // together so a crash cannot leave a bank without the message that
        // created it.
        val inserted = database.withTransaction {
            val bank = bankRepository.ensureAutoCreatedBank(payload.sender)
            repository.insertRawSms(draft(payload, bank.id))
        }
        return toResult(inserted)
    }

    /**
     * Returns the bank id a forced wallet's raw row belongs to. The wallet's
     * group gets an internal parser bank when it has none; a conflicting global
     * binding falls back to the bank the route already resolved instead of
     * dropping a known override message.
     */
    private suspend fun overrideBankId(route: SenderRoute, sender: String): String? {
        val group = route.group ?: return route.bank?.id
        return bankRepository.ensureInternalBankForGroup(group.id, sender)?.id
            ?: route.bank?.id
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
