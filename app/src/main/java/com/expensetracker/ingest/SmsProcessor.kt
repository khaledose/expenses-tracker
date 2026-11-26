package com.expensetracker.ingest

import androidx.room.withTransaction
import com.expensetracker.data.config.BankResolver
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.ProfileResolution
import com.expensetracker.data.repository.RawTransactionPersistResult
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.events.ProfileCreatedEvent
import com.expensetracker.domain.events.ProfileEventSink
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TransactionDraft
import com.expensetracker.domain.parse.ParseFailure
import com.expensetracker.domain.parse.ParseFailureCode
import com.expensetracker.domain.parse.ParseInput
import com.expensetracker.domain.parse.ParserPipeline
import com.expensetracker.domain.parse.llm.LlmParser
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Testable processing use case behind [ProcessSmsWorker].
 *
 * Rules remain authoritative: a missing or failing LLM simply produces a
 * rule-only result. Parse failure is a normal terminal outcome (the raw row is
 * kept for reparse); database failures are deliberately allowed to propagate
 * so the worker can return `Result.retry()`.
 *
 * After a successful parse, the parser category is resolved to its seeded row
 * and the instrument last-4 is matched (or created) as a profile. Profile
 * creation and transaction persistence share one database transaction.
 */
interface SmsProcessor {
    suspend fun process(rawSmsId: Long): SmsProcessResult
}

@Singleton
class DefaultSmsProcessor @Inject constructor(
    private val database: ExpensesDatabase,
    private val repository: TransactionRepository,
    private val bankResolver: BankResolver,
    private val settingsRepository: SettingsRepository,
    private val llmParserProvider: LlmParserProvider,
    private val syncScheduler: SyncScheduler,
    private val profileRepository: ProfileRepository,
    private val categoryRepository: CategoryRepository,
    private val profileEventSink: ProfileEventSink,
) : SmsProcessor {

    override suspend fun process(rawSmsId: Long): SmsProcessResult {
        val raw = repository.findRawSms(rawSmsId)
            ?: return SmsProcessResult.RawSmsMissing(rawSmsId)

        repository.findTransactionForRawSms(rawSmsId)?.let { existing ->
            return SmsProcessResult.AlreadyProcessed(
                rawSmsId = rawSmsId,
                transactionId = existing.id,
            )
        }

        val bank = bankResolver.resolveById(raw.bankId, raw.sender)
            ?: return SmsProcessResult.ParseFailed(
                rawSmsId = rawSmsId,
                failure = ParseFailure(ParseFailureCode.UNKNOWN_SENDER),
            )

        val settings: ParserSettings = settingsRepository.settings.first()
        val parser: LlmParser? = llmParserProvider.parserFor(settings)
        val pipeline = ParserPipeline(parser)
        val now = Instant.now()

        val parsed = pipeline.parse(
            input = ParseInput(
                sender = raw.sender,
                body = raw.body,
                receivedAt = raw.receivedAt,
                bank = bank.parseProfile,
            ),
            now = now,
        )
        val draft = parsed.draft
            ?: return SmsProcessResult.ParseFailed(rawSmsId, parsed.failure)

        val categoryId = categoryRepository.resolve(draft.category)?.id

        // Profile creation and transaction persistence share one transaction.
        val (persisted, resolution) = database.withTransaction {
            val profileResolution = resolveProfile(
                bankId = bank.id,
                draft = draft,
                autoCreateEnabled = settings.autoCreateEnabled,
                now = now,
            )
            val stamped = draft.copy(
                profileId = profileResolution.profile?.id,
                categoryId = categoryId,
            )
            repository.persistTransactionForRaw(rawSmsId, stamped, now) to profileResolution
        }

        return when (persisted) {
            is RawTransactionPersistResult.Inserted -> {
                val profile = resolution.profile
                if (resolution.created && profile != null) {
                    // Best effort: a notification sink must never turn a
                    // committed transaction into a worker retry.
                    try {
                        profileEventSink.onProfileCreated(
                            ProfileCreatedEvent(
                                profileId = profile.id,
                                bankId = bank.id,
                                bankName = bank.displayName,
                                profileName = profile.name,
                                autoCreatedBank = bank.autoCreated,
                            ),
                        )
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        // Notification delivery is T08's concern.
                    }
                }
                syncScheduler.scheduleNow()
                SmsProcessResult.Persisted(rawSmsId, persisted.transactionId)
            }

            is RawTransactionPersistResult.AlreadyExists ->
                SmsProcessResult.AlreadyProcessed(rawSmsId, persisted.transactionId)

            RawTransactionPersistResult.RawSmsMissing ->
                SmsProcessResult.RawSmsMissing(rawSmsId)
        }
    }

    /**
     * Auto-create on: match a live card/account or create it. Auto-create off:
     * only an existing live profile is used; anything else stays Unassigned.
     * No last-4 always means Unassigned.
     */
    private suspend fun resolveProfile(
        bankId: String,
        draft: TransactionDraft,
        autoCreateEnabled: Boolean,
        now: Instant,
    ): ProfileResolution {
        val last4 = draft.instrumentLast4 ?: return ProfileResolution(null, created = false)
        val inferredType = draft.instrumentType.toProfileType()
        return if (autoCreateEnabled) {
            profileRepository.findOrCreateDetailed(bankId, inferredType, last4, now)
        } else {
            ProfileResolution(
                profile = profileRepository.findByBankAndLast4(bankId, last4),
                created = false,
            )
        }
    }

    private fun InstrumentType.toProfileType(): ProfileType = when (this) {
        InstrumentType.CREDIT_CARD -> ProfileType.CREDIT
        InstrumentType.DEBIT_CARD -> ProfileType.DEBIT
        InstrumentType.ACCOUNT -> ProfileType.UNSPECIFIED
    }
}
