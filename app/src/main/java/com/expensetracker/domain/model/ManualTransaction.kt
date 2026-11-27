package com.expensetracker.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID

/**
 * A user-authored transaction, validated by the editor before it reaches the
 * repository.
 *
 * Amounts are minor units; the editor never constructs a `Double`. Manual rows
 * deliberately have no bank and no raw SMS link, and they are always fully
 * parsed because a human supplied every value. [category] stays the parser/LLM
 * vocabulary so existing category mapping and spending rules keep working,
 * while [categoryId] points at the user-facing category row.
 */
data class ManualTransaction(
    val amountMinor: Long,
    val currency: String,
    val direction: Direction,
    val occurredOn: LocalDate,
    val occurredTime: LocalTime,
    val merchant: String?,
    val category: Category,
    val categoryId: String,
    /** Null is the first-class Unassigned profile. */
    val profileId: String?,
    val notes: String?,
    val channel: Channel = Channel.CARD,
    val instrumentType: InstrumentType = InstrumentType.ACCOUNT,
    /** Optional user-supplied transfer or receipt reference; blank stays null. */
    val reference: String? = null,
) {

    /**
     * Converts to the canonical unlinked draft. Timestamps are bank-local
     * (Africa/Cairo), and `receivedAt`/`createdAt`/`updatedAt` are the moment
     * the user saved the row.
     */
    fun toDraft(now: Instant = Instant.now()): TransactionDraft {
        val time = occurredTime.withNano(0)
        val cleanMerchant = merchant?.let(::normalizeText)
        val cleanNotes = notes?.let(::normalizeText)
        val cleanReference = reference?.let(::normalizeText)
        return TransactionDraft(
            id = UUID.randomUUID(),
            bankId = null,
            profileId = profileId,
            occurredAt = ZonedDateTime.of(
                occurredOn,
                time,
                TransactionFilter.BANK_LOCAL_ZONE,
            ).toInstant(),
            occurredOn = occurredOn,
            occurredTime = time,
            timePrecision = TimePrecision.EXACT,
            receivedAt = now,
            amountMinor = amountMinor,
            currency = currency.trim().uppercase(Locale.ROOT),
            direction = direction,
            merchant = cleanMerchant,
            merchantNormalized = cleanMerchant?.uppercase(Locale.ROOT),
            category = category,
            categoryId = categoryId,
            channel = channel,
            instrumentType = instrumentType,
            instrumentLast4 = null,
            reference = cleanReference,
            parseStatus = ParseStatus.PARSED,
            confidence = 1.0,
            parserMode = ParserMode.RULES,
            parserVersion = PARSER_VERSION,
            origin = TransactionOrigin.MANUAL,
            notes = cleanNotes,
            createdAt = now,
            updatedAt = now,
        )
    }

    private fun normalizeText(raw: String): String? =
        raw.trim()
            .replace(WHITESPACE, " ")
            .takeIf { it.isNotEmpty() }

    companion object {
        /**
         * Documented manual-entry parser marker. Manual rows are not produced
         * by the SMS rules parser, so they carry their own stable version
         * instead of pretending to be a bank-template parse.
         */
        const val PARSER_VERSION: String = "manual-1.0"

        /** Upper bound for notes; the editor rejects anything longer. */
        const val NOTES_MAX_LENGTH: Int = 500

        /** Upper bound for merchant; long input is rejected, never truncated. */
        const val MERCHANT_MAX_LENGTH: Int = 120

        /** Upper bound for the optional reference; long input is rejected. */
        const val REFERENCE_MAX_LENGTH: Int = 120

        private val WHITESPACE = Regex("\\s+")
    }
}
