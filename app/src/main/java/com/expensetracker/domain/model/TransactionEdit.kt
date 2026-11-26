package com.expensetracker.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale

/**
 * The fields a user may correct after a parse. Bank identity is deliberately
 * absent: it comes from the allowlisted SMS sender, not from parsing. Profile,
 * user-facing category, and notes are included so the correction form can
 * reassign and annotate a row without losing its raw-SMS provenance.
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
    /** User-facing category row. The editor always supplies the current one. */
    val categoryId: String? = null,
    /** Null is the first-class Unassigned profile. */
    val profileId: String? = null,
    /**
     * True when a profile picker supplied [profileId] (including an explicit
     * Unassigned choice). Older callers leave it false so an edit that does not
     * mention a profile cannot silently unassign the row.
     */
    val profileChanged: Boolean = false,
    val notes: String? = null,
) {
    fun applyTo(existing: Transaction, now: Instant = Instant.now()): Transaction {
        val time = occurredTime.withNano(0)
        val cleanMerchant = merchant?.let(::normalizeText)
        val cleanReference = reference?.let(::normalizeText)
        val cleanNotes = notes?.let(::normalizeText)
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
            categoryId = categoryId ?: existing.categoryId,
            profileId = if (profileChanged || profileId != null) {
                profileId
            } else {
                existing.profileId
            },
            notes = cleanNotes,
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
