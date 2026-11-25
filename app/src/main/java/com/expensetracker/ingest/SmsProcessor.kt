package com.expensetracker.ingest

import com.expensetracker.data.config.BankConfigRepository
import com.expensetracker.data.repository.RawTransactionPersistResult
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.parse.ParseFailure
import com.expensetracker.domain.parse.ParseFailureCode
import com.expensetracker.domain.parse.ParseInput
import com.expensetracker.domain.parse.ParserPipeline
import com.expensetracker.domain.parse.llm.LlmParser
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Testable processing use case behind [ProcessSmsWorker].
 *
 * Rules remain authoritative: a missing or failing LLM simply produces a
 * rule-only result. Parse failure is a normal terminal outcome (the raw row is
 * kept for reparse); database failures are deliberately allowed to propagate
 * so the worker can return `Result.retry()`.
 */
interface SmsProcessor {
    suspend fun process(rawSmsId: Long): SmsProcessResult
}

@Singleton
class DefaultSmsProcessor @Inject constructor(
    private val repository: TransactionRepository,
    private val bankConfigRepository: BankConfigRepository,
    private val settingsRepository: SettingsRepository,
    private val llmParserProvider: LlmParserProvider,
    private val syncScheduler: SyncScheduler,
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

        val directory = bankConfigRepository.directory()
        val bank = raw.bankId?.let(directory::bankById)
            ?: directory.bankForSender(raw.sender)
            ?: return SmsProcessResult.ParseFailed(
                rawSmsId = rawSmsId,
                failure = ParseFailure(ParseFailureCode.UNKNOWN_SENDER),
            )

        val settings: ParserSettings = settingsRepository.settings.first()
        val parser: LlmParser? = llmParserProvider.parserFor(settings)
        val pipeline = ParserPipeline(parser)

        val parsed = pipeline.parse(
            input = ParseInput(
                sender = raw.sender,
                body = raw.body,
                receivedAt = raw.receivedAt,
                bank = bank,
            ),
            now = Instant.now(),
        )
        val draft = parsed.draft
            ?: return SmsProcessResult.ParseFailed(rawSmsId, parsed.failure)

        return when (val persisted = repository.persistTransactionForRaw(rawSmsId, draft)) {
            is RawTransactionPersistResult.Inserted -> {
                syncScheduler.scheduleNow()
                SmsProcessResult.Persisted(rawSmsId, persisted.transactionId)
            }

            is RawTransactionPersistResult.AlreadyExists ->
                SmsProcessResult.AlreadyProcessed(rawSmsId, persisted.transactionId)

            RawTransactionPersistResult.RawSmsMissing ->
                SmsProcessResult.RawSmsMissing(rawSmsId)
        }
    }
}
