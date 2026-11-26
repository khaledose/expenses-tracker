package com.expensetracker.ui.transactions

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.parse.CurrencyCodes
import com.expensetracker.domain.parse.MoneyParser
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Raw text from the edit dialog, one string per user-editable field. Keeping
 * the draft as strings lets the dialog round-trip partial typing and lets
 * [TransactionEditParser] report per-field errors without exceptions crossing
 * the UI boundary.
 */
data class TransactionEditDraft(
    val amount: String,
    val currency: String,
    val direction: Direction,
    val date: String,
    val time: String,
    val merchant: String,
    val category: Category,
    val instrumentType: InstrumentType,
    val instrumentLast4: String,
    val reference: String,
) {
    companion object {
        fun from(transaction: Transaction): TransactionEditDraft = TransactionEditDraft(
            amount = TransactionEditParser.formatAmountMinor(
                transaction.amountMinor,
                transaction.currency,
            ),
            currency = transaction.currency,
            direction = transaction.direction,
            date = transaction.occurredOn.toString(),
            time = transaction.occurredTime.format(TransactionEditParser.TIME_FORMAT),
            merchant = transaction.merchant.orEmpty(),
            category = transaction.category,
            instrumentType = transaction.instrumentType,
            instrumentLast4 = transaction.instrumentLast4.orEmpty(),
            reference = transaction.reference.orEmpty(),
        )
    }
}

/** Per-field validation messages; null means the field is valid. */
data class TransactionEditErrors(
    val amount: String? = null,
    val currency: String? = null,
    val date: String? = null,
    val time: String? = null,
    val instrumentLast4: String? = null,
) {
    val hasErrors: Boolean
        get() = amount != null || currency != null || date != null ||
            time != null || instrumentLast4 != null
}

sealed interface TransactionEditParseResult {
    data class Valid(val edit: TransactionEdit) : TransactionEditParseResult

    data class Invalid(val errors: TransactionEditErrors) : TransactionEditParseResult
}

/** Pure conversion between the dialog draft and the persisted edit model. */
object TransactionEditParser {

    val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")

    private val LAST4 = Regex("""\d{4}""")

    fun parse(draft: TransactionEditDraft): TransactionEditParseResult {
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
        val dateError = if (date == null) "Use yyyy-mm-dd, for example 2026-11-25." else null

        val time = runCatching {
            LocalTime.parse(draft.time.trim(), TIME_FORMAT)
        }.getOrNull()
        val timeError = if (time == null) "Use HH:mm, for example 11:02." else null

        val last4 = draft.instrumentLast4.trim().takeIf { it.isNotEmpty() }
        val last4Error = if (last4 != null && !LAST4.matches(last4)) {
            "Enter exactly 4 digits, or leave it blank."
        } else {
            null
        }

        val errors = TransactionEditErrors(
            amount = amountError,
            currency = currencyError,
            date = dateError,
            time = timeError,
            instrumentLast4 = last4Error,
        )
        if (errors.hasErrors || amountMinor == null || date == null || time == null) {
            return TransactionEditParseResult.Invalid(errors)
        }

        return TransactionEditParseResult.Valid(
            TransactionEdit(
                amountMinor = amountMinor,
                currency = currency,
                direction = draft.direction,
                occurredOn = date,
                occurredTime = time,
                merchant = draft.merchant.trim().takeIf { it.isNotEmpty() },
                category = draft.category,
                instrumentType = draft.instrumentType,
                instrumentLast4 = last4,
                reference = draft.reference.trim().takeIf { it.isNotEmpty() },
            ),
        )
    }

    /** Major-unit text without grouping separators, stable for round-tripping. */
    fun formatAmountMinor(amountMinor: Long, currency: String): String {
        val exponent = CurrencyCodes.exponent(currency)
        return BigDecimal.valueOf(amountMinor)
            .movePointLeft(exponent)
            .setScale(exponent)
            .toPlainString()
    }
}
