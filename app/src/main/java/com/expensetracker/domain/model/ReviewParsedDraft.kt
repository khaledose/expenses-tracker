package com.expensetracker.domain.model

import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Serialized parser output stored on a review item.
 *
 * The snapshot deliberately excludes the raw SMS body: only parsed fields are
 * kept so the review list, logs, and notifications can never leak message text.
 * It is decoded only by the review detail/approval path.
 */
@Serializable
data class ReviewParsedDraft(
    val bankId: String?,
    val occurredAt: String,
    val occurredOn: String,
    val occurredTime: String,
    val timePrecision: String,
    val receivedAt: String,
    val amountMinor: Long,
    val currency: String,
    val direction: String,
    val merchant: String?,
    val merchantNormalized: String?,
    val category: String,
    val categoryId: String?,
    val channel: String,
    val instrumentType: String,
    val instrumentLast4: String?,
    val reference: String?,
    val parseStatus: String,
    val confidence: Double,
    val parserMode: String,
    val parserVersion: String,
    val llmProvider: String?,
    val llmModel: String?,
    val promptVersion: String?,
    val origin: String,
) {

    fun toTransactionDraft(now: Instant): TransactionDraft = TransactionDraft(
        bankId = bankId,
        profileId = null,
        occurredAt = Instant.parse(occurredAt),
        occurredOn = LocalDate.parse(occurredOn),
        occurredTime = LocalTime.parse(occurredTime),
        timePrecision = TimePrecision.valueOf(timePrecision),
        receivedAt = Instant.parse(receivedAt),
        amountMinor = amountMinor,
        currency = currency,
        direction = Direction.valueOf(direction),
        merchant = merchant,
        merchantNormalized = merchantNormalized,
        category = Category.valueOf(category),
        categoryId = categoryId,
        channel = Channel.valueOf(channel),
        instrumentType = InstrumentType.valueOf(instrumentType),
        instrumentLast4 = instrumentLast4,
        reference = reference,
        parseStatus = ParseStatus.valueOf(parseStatus),
        confidence = confidence,
        parserMode = ParserMode.valueOf(parserMode),
        parserVersion = parserVersion,
        llmProvider = llmProvider,
        llmModel = llmModel,
        promptVersion = promptVersion,
        origin = TransactionOrigin.valueOf(origin),
        notes = null,
        createdAt = now,
        updatedAt = now,
    )

    companion object {

        private val json: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun from(draft: TransactionDraft): ReviewParsedDraft = ReviewParsedDraft(
            bankId = draft.bankId,
            occurredAt = draft.occurredAt.toString(),
            occurredOn = draft.occurredOn.toString(),
            occurredTime = draft.occurredTime.toString(),
            timePrecision = draft.timePrecision.name,
            receivedAt = draft.receivedAt.toString(),
            amountMinor = draft.amountMinor,
            currency = draft.currency,
            direction = draft.direction.name,
            merchant = draft.merchant,
            merchantNormalized = draft.merchantNormalized,
            category = draft.category.name,
            categoryId = draft.categoryId,
            channel = draft.channel.name,
            instrumentType = draft.instrumentType.name,
            instrumentLast4 = draft.instrumentLast4,
            reference = draft.reference,
            parseStatus = draft.parseStatus.name,
            confidence = draft.confidence,
            parserMode = draft.parserMode.name,
            parserVersion = draft.parserVersion,
            llmProvider = draft.llmProvider,
            llmModel = draft.llmModel,
            promptVersion = draft.promptVersion,
            origin = draft.origin.name,
        )

        /** Serializes parsed fields; never includes the raw SMS body. */
        fun encode(draft: TransactionDraft): String = json.encodeToString(from(draft))

        /** Returns null for a parse-failure item or an unreadable legacy value. */
        fun decode(value: String?): ReviewParsedDraft? {
            if (value.isNullOrBlank()) return null
            return runCatching { json.decodeFromString<ReviewParsedDraft>(value) }.getOrNull()
        }
    }
}

/**
 * Rejected-message tombstone identity.
 *
 * Format: SHA-256 over `sender + "\n" + body`, encoded as lowercase hex
 * (64 characters). Sender and body are used exactly as stored, so the hash
 * matches on every delivery regardless of the received timestamp.
 */
object ReviewMessageHash {

    fun compute(sender: String, body: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(sender.toByteArray(Charsets.UTF_8))
        digest.update('\n'.code.toByte())
        digest.update(body.toByteArray(Charsets.UTF_8))
        return digest.digest().joinToString(separator = "") { byte ->
            "%02x".format(byte.toInt() and 0xFF)
        }
    }
}
