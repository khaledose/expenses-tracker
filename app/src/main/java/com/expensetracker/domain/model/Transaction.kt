package com.expensetracker.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/**
 * Canonical persisted transaction. Amounts are always minor units (piastres for
 * EGP); money is never represented as a floating point value.
 */
data class Transaction(
    val id: UUID,
    /** Null after the encrypted raw SMS has been removed by retention policy. */
    val rawSmsId: Long?,
    val bankId: String,
    val occurredAt: Instant,
    val occurredOn: LocalDate,
    val occurredTime: LocalTime,
    val timePrecision: TimePrecision,
    val receivedAt: Instant,
    val amountMinor: Long,
    val currency: String,
    val direction: Direction,
    val merchant: String?,
    val merchantNormalized: String?,
    val category: Category,
    val channel: Channel,
    val instrumentType: InstrumentType,
    val instrumentLast4: String?,
    val reference: String?,
    val parseStatus: ParseStatus,
    val confidence: Double,
    val parserMode: ParserMode,
    val parserVersion: String,
    val llmProvider: String?,
    val llmModel: String?,
    val promptVersion: String?,
    val serverId: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

/**
 * A parsed transaction that is not yet linked to a `raw_sms` row. The
 * repository inserts the raw SMS first and stamps the generated id onto the
 * persisted [Transaction].
 */
data class TransactionDraft(
    val id: UUID = UUID.randomUUID(),
    val bankId: String,
    val occurredAt: Instant,
    val occurredOn: LocalDate,
    val occurredTime: LocalTime,
    val timePrecision: TimePrecision,
    val receivedAt: Instant,
    val amountMinor: Long,
    val currency: String,
    val direction: Direction,
    val merchant: String? = null,
    val merchantNormalized: String? = null,
    val category: Category = Category.OTHER,
    val channel: Channel,
    val instrumentType: InstrumentType,
    val instrumentLast4: String? = null,
    val reference: String? = null,
    val parseStatus: ParseStatus,
    val confidence: Double,
    val parserMode: ParserMode,
    val parserVersion: String,
    val llmProvider: String? = null,
    val llmModel: String? = null,
    val promptVersion: String? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    fun withRawSmsId(rawSmsId: Long): Transaction = Transaction(
        id = id,
        rawSmsId = rawSmsId,
        bankId = bankId,
        occurredAt = occurredAt,
        occurredOn = occurredOn,
        occurredTime = occurredTime,
        timePrecision = timePrecision,
        receivedAt = receivedAt,
        amountMinor = amountMinor,
        currency = currency,
        direction = direction,
        merchant = merchant,
        merchantNormalized = merchantNormalized,
        category = category,
        channel = channel,
        instrumentType = instrumentType,
        instrumentLast4 = instrumentLast4,
        reference = reference,
        parseStatus = parseStatus,
        confidence = confidence,
        parserMode = parserMode,
        parserVersion = parserVersion,
        llmProvider = llmProvider,
        llmModel = llmModel,
        promptVersion = promptVersion,
        serverId = null,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
