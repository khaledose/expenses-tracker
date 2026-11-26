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
    /** Nullable for manual/Cash rows that have no bank. */
    val bankId: String?,
    /** Null while the row is Unassigned or before profile resolution. */
    val profileId: String? = null,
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
    /** Nullable until the merchant mapping is resolved or created. */
    val merchantId: String? = null,
    /** Parser/LLM vocabulary; maps to [categoryId] through `systemKey`. */
    val category: Category,
    /** Nullable until the seeded category row is resolved. */
    val categoryId: String? = null,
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
    val origin: TransactionOrigin = TransactionOrigin.SMS,
    val notes: String? = null,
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
    val bankId: String?,
    val profileId: String? = null,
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
    val merchantId: String? = null,
    val category: Category = Category.OTHER,
    val categoryId: String? = null,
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
    val origin: TransactionOrigin = TransactionOrigin.SMS,
    val notes: String? = null,
    val createdAt: Instant,
    val updatedAt: Instant,
) {
    fun withRawSmsId(rawSmsId: Long): Transaction = Transaction(
        id = id,
        rawSmsId = rawSmsId,
        bankId = bankId,
        profileId = profileId,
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
        merchantId = merchantId,
        category = category,
        categoryId = categoryId,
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
        origin = origin,
        notes = notes,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
