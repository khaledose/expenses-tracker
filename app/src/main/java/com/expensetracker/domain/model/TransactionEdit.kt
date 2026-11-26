package com.expensetracker.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

/**
 * The fields a user may correct after a parse. Bank identity is deliberately
 * absent: it comes from the allowlisted SMS sender, not from parsing.
 *
 * Applying an edit marks the row PARSED with full confidence because a human
 * has just supplied the values, and refreshes [Transaction.updatedAt]. The raw
 * SMS link and original parser metadata are preserved for provenance.
 */
data class TransactionEdit(
    val amountMinor: Long,
    val currency: String,
    val direction: Direction,
    val occurredOn: LocalDate,
    val occurredTime: LocalTime,
    val merchant: String?,
    val category: Category,
    val instrumentType: InstrumentType,
    val instrumentLast4: String?,
    val reference: String?,
) {
    fun applyTo(existing: Transaction, now: Instant = Instant.now()): Transaction {
        val time = occurredTime.withNano(0)
        val cleanMerchant = merchant?.let(::normalizeText)
        val cleanReference = reference?.let(::normalizeText)
        val cleanLast4 = instrumentLast4?.trim()?.takeIf { it.isNotEmpty() }
        return existing.copy(
            occurredAt = ZonedDateTime.of(
                occurredOn,
                time,
                TransactionFilter.BANK_LOCAL_ZONE,
            ).toInstant(),
            occurredOn = occurredOn,
            occurredTime = time,
            timePrecision = TimePrecision.EXACT,
            amountMinor = amountMinor,
            currency = currency.trim().uppercase(Locale.ROOT),
            direction = direction,
            merchant = cleanMerchant,
            merchantNormalized = cleanMerchant?.uppercase(Locale.ROOT),
            category = category,
            instrumentType = instrumentType,
            instrumentLast4 = cleanLast4,
            reference = cleanReference,
            parseStatus = ParseStatus.PARSED,
            confidence = 1.0,
            updatedAt = now,
        )
    }

    private fun normalizeText(raw: String): String? =
        raw.trim()
            .replace(WHITESPACE, " ")
            .takeIf { it.isNotEmpty() }

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}
