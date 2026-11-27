package com.expensetracker.ui.transactions

import com.expensetracker.data.repository.TransactionEditorOptions
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.parse.CurrencyCodes
import com.expensetracker.domain.parse.MoneyParser
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Raw create-form text. Keeping one string per field lets the form round-trip
 * partial typing and report per-field errors without exceptions crossing the
 * UI boundary. Money stays text until [TransactionCreateParser] converts it to
 * minor units; no `Double` is ever involved.
 */
data class TransactionCreateDraft(
    val amount: String = "",
    val currency: String = "EGP",
    val direction: Direction = Direction.DEBIT,
    val date: String = "",
    val time: String = "",
    val merchant: String = "",
    val categoryId: String? = null,
    val profileId: String? = null,
    val reference: String = "",
    val notes: String = "",
) {
    companion object {
        /**
         * Opening state for the Add transaction form: today/now in bank-local
         * time, no merchant/category yet, and Cash preselected when it exists.
         */
        fun initial(
            today: LocalDate = LocalDate.now(TransactionFilter.BANK_LOCAL_ZONE),
            time: LocalTime = LocalTime.now(TransactionFilter.BANK_LOCAL_ZONE)
                .withSecond(0)
                .withNano(0),
            cashProfileId: String? = null,
        ): TransactionCreateDraft = TransactionCreateDraft(
            date = today.toString(),
            time = time.format(TransactionCreateParser.TIME_FORMAT),
            profileId = cashProfileId,
        )
    }
}

/** Per-field create validation messages; null means valid. */
data class TransactionCreateErrors(
    val amount: String? = null,
    val currency: String? = null,
    val date: String? = null,
    val time: String? = null,
    val merchant: String? = null,
    val category: String? = null,
    val profile: String? = null,
    val reference: String? = null,
    val notes: String? = null,
) {
    val hasErrors: Boolean
        get() = amount != null || currency != null || date != null || time != null ||
            merchant != null || category != null || profile != null ||
            reference != null || notes != null
}

sealed interface TransactionCreateParseResult {
    data class Valid(val manual: ManualTransaction) : TransactionCreateParseResult

    data class Invalid(val errors: TransactionCreateErrors) : TransactionCreateParseResult
}

/**
 * Pure validation/conversion for manual entry.
 *
 * Required: a positive minor-unit amount, a known ISO currency, a real
 * category row, and a plausible date/time. Merchant is optional. The profile
 * may be Unassigned, but an unknown profile id is rejected. Merchant,
 * reference, and notes are length-limited instead of silently truncated.
 */
object TransactionCreateParser {

    val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")

    /** Dates before this are almost certainly typos; the app never seeds them. */
    private val EARLIEST_DATE: LocalDate = LocalDate.of(2000, 1, 1)

    fun parse(
        draft: TransactionCreateDraft,
        options: TransactionEditorOptions,
        today: LocalDate = LocalDate.now(TransactionFilter.BANK_LOCAL_ZONE),
    ): TransactionCreateParseResult {
        val currency = draft.currency.trim().uppercase(Locale.ROOT)
        val currencyError = if (CurrencyCodes.isKnown(currency)) {
            null
        } else {
            "Use a 3-letter ISO currency code such as EGP."
        }

        val normalizedAmount = draft.amount.trim().toBigDecimalOrNull()
        val amountMinor = normalizedAmount?.let { MoneyParser.toMinor(it, currency) }
        val amountError = when {
            normalizedAmount == null -> "Enter a positive amount, for example 87.21."
            amountMinor == null -> "Enter a positive amount with at most " +
                "${CurrencyCodes.exponent(currency)} decimal places."
            else -> null
        }

        val date = runCatching { LocalDate.parse(draft.date.trim()) }.getOrNull()
        val dateError = when {
            date == null -> "Choose a date."
            date.isBefore(EARLIEST_DATE) -> "Choose a date after 1 January 2000."
            date.isAfter(today.plusDays(1)) -> "Choose a date that is not in the future."
            else -> null
        }

        val time = runCatching {
            LocalTime.parse(draft.time.trim(), TIME_FORMAT)
        }.getOrNull()
        val timeError = if (time == null) "Choose a time." else null

        val merchant = draft.merchant.trim().replace(WHITESPACE, " ").takeIf { it.isNotEmpty() }
        val merchantError = if (merchant != null && merchant.length > ManualTransaction.MERCHANT_MAX_LENGTH) {
            "Keep the merchant under ${ManualTransaction.MERCHANT_MAX_LENGTH} characters."
        } else {
            null
        }

        val notes = draft.notes.trim().replace(WHITESPACE, " ").takeIf { it.isNotEmpty() }
        val notesError = if (notes != null && notes.length > ManualTransaction.NOTES_MAX_LENGTH) {
            "Keep notes under ${ManualTransaction.NOTES_MAX_LENGTH} characters."
        } else {
            null
        }

        val reference = draft.reference.trim().replace(WHITESPACE, " ").takeIf { it.isNotEmpty() }
        val referenceError = if (reference != null &&
            reference.length > ManualTransaction.REFERENCE_MAX_LENGTH
        ) {
            "Keep the reference under ${ManualTransaction.REFERENCE_MAX_LENGTH} characters."
        } else {
            null
        }

        val category = resolveCategory(draft.categoryId, options.categories)
        val categoryError = if (category == null) "Choose a category." else null

        val profile = resolveProfile(draft.profileId, options.profiles)
        val profileError = if (draft.profileId != null && profile == null) {
            "Choose a profile."
        } else {
            null
        }

        val errors = TransactionCreateErrors(
            amount = amountError,
            currency = currencyError,
            date = dateError,
            time = timeError,
            merchant = merchantError,
            category = categoryError,
            profile = profileError,
            reference = referenceError,
            notes = notesError,
        )
        if (errors.hasErrors || amountMinor == null || date == null || time == null ||
            category == null
        ) {
            return TransactionCreateParseResult.Invalid(errors)
        }

        return TransactionCreateParseResult.Valid(
            ManualTransaction(
                amountMinor = amountMinor,
                currency = currency,
                direction = draft.direction,
                occurredOn = date,
                occurredTime = time.withNano(0),
                merchant = merchant,
                category = category.enumValue,
                categoryId = category.record.id,
                profileId = profile?.id,
                notes = notes,
                instrumentType = profile?.type.toInstrumentType(),
                reference = reference,
            ),
        )
    }

    /** The category row plus the parser enum it maps to. */
    internal data class ResolvedCategory(
        val record: CategoryRecord,
        val enumValue: Category,
    )

    private fun resolveCategory(
        categoryId: String?,
        categories: List<CategoryRecord>,
    ): ResolvedCategory? {
        val record = categories.firstOrNull { it.id == categoryId && !it.isDeleted } ?: return null
        val enumValue = record.systemKey
            ?.let { key -> runCatching { Category.valueOf(key) }.getOrNull() }
            ?: Category.OTHER
        return ResolvedCategory(record, enumValue)
    }

    private fun resolveProfile(profileId: String?, profiles: List<Profile>): Profile? {
        if (profileId == null) return null
        return profiles.firstOrNull { it.id == profileId && !it.isDeleted }
    }

    private fun ProfileType?.toInstrumentType(): InstrumentType = when (this) {
        ProfileType.CREDIT -> InstrumentType.CREDIT_CARD
        ProfileType.DEBIT, ProfileType.PREPAID -> InstrumentType.DEBIT_CARD
        ProfileType.CASH, ProfileType.WALLET, ProfileType.UNSPECIFIED, null ->
            InstrumentType.ACCOUNT
    }

    /**
     * Lenient time parse used by the picker display; validation still goes
     * through [parse], which reports an inline error for bad text.
     */
    internal fun parseTimeOrNull(raw: String): LocalTime? = try {
        LocalTime.parse(raw.trim(), TIME_FORMAT)
    } catch (_: DateTimeParseException) {
        null
    }

    private val WHITESPACE = Regex("\\s+")
}
