package com.expensetracker.domain.parse.llm

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.parse.CurrencyCodes
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

enum class LlmErrorCode {
    NOT_JSON,
    MISSING_FIELD,
    WRONG_TYPE,
    INVALID_AMOUNT,
    INVALID_CURRENCY,
    INVALID_DIRECTION,
    INVALID_CATEGORY,
    INVALID_DATE,
    INVALID_TIME,
    INVALID_LAST4,
    MERCHANT_TOO_LONG,
    REFERENCE_TOO_LONG,
}

/** Typed validation error; never includes raw model output or message text. */
data class LlmValidationError(
    val code: LlmErrorCode,
    val field: String? = null,
)

sealed interface LlmValidationResult {
    data class Valid(val fields: LlmParsedFields) : LlmValidationResult

    data class Invalid(val errors: List<LlmValidationError>) : LlmValidationResult
}

/** Short alias for callers that only need the validator contract. */
typealias LlmValidator = LlmFieldValidator

/**
 * Validates the internal JSON contract. Only `isTransaction` is mandatory;
 * optional fields are validated when present so the merge layer can still use a
 * partial model answer for merchant/category enrichment.
 */
class LlmFieldValidator(
    private val maxMerchantLength: Int = 120,
    private val maxReferenceLength: Int = 80,
) {

    private val isoDate = Regex("""\d{4}-\d{2}-\d{2}""")
    private val clockTime = Regex("""\d{2}:\d{2}""")
    private val isoCurrency = Regex("""[A-Z]{3}""")
    private val last4 = Regex("""\d{4}""")
    private val plainAmount = Regex("""\+?\d+(?:\.\d{1,4})?""")
    private val groupedAmount = Regex("""\d{1,3}(?:,\d{3})+(?:\.\d{1,4})?""")

    fun validate(json: JsonObject): LlmValidationResult {
        val transactionElement = json["isTransaction"]
            ?: return invalid(LlmErrorCode.MISSING_FIELD, "isTransaction")

        if (transactionElement is JsonNull) {
            return invalid(LlmErrorCode.MISSING_FIELD, "isTransaction")
        }
        if (transactionElement !is JsonPrimitive || transactionElement.isString) {
            return invalid(LlmErrorCode.WRONG_TYPE, "isTransaction")
        }
        val isTransaction = transactionElement.booleanOrNull
            ?: return invalid(LlmErrorCode.WRONG_TYPE, "isTransaction")

        // A clear non-transaction needs no other field to be valid.
        if (!isTransaction) {
            return LlmValidationResult.Valid(LlmParsedFields(isTransaction = false))
        }

        val errors = mutableListOf<LlmValidationError>()

        val merchant = readString(json, "merchant", errors)?.let {
            val trimmed = it.trim()
            when {
                trimmed.isEmpty() -> null
                trimmed.length > maxMerchantLength -> {
                    errors += LlmValidationError(LlmErrorCode.MERCHANT_TOO_LONG, "merchant")
                    null
                }

                else -> trimmed
            }
        }

        val amountText = readStringOrNumber(json, "amount", errors)
        val amount = amountText?.let { parseAmount(it) }
        if (amountText != null && amount == null) {
            errors += LlmValidationError(LlmErrorCode.INVALID_AMOUNT, "amount")
        }

        val currencyText = readString(json, "currency", errors)
            ?.trim()
            ?.uppercase(Locale.ROOT)
        val currency = currencyText?.takeIf { isoCurrency.matches(it) && CurrencyCodes.isKnown(it) }
        if (currencyText != null && currency == null) {
            errors += LlmValidationError(LlmErrorCode.INVALID_CURRENCY, "currency")
        }

        val directionText = readString(json, "direction", errors)
            ?.trim()
            ?.uppercase(Locale.ROOT)
        val direction = Direction.entries.firstOrNull { it.name == directionText }
        if (directionText != null && direction == null) {
            errors += LlmValidationError(LlmErrorCode.INVALID_DIRECTION, "direction")
        }

        val categoryText = readString(json, "category", errors)
            ?.trim()
            ?.uppercase(Locale.ROOT)
        val category = Category.entries.firstOrNull { it.name == categoryText }
        if (categoryText != null && category == null) {
            errors += LlmValidationError(LlmErrorCode.INVALID_CATEGORY, "category")
        }

        val dateText = readString(json, "date", errors)?.trim()
        val date = dateText?.takeIf { isoDate.matches(it) }?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }
        if (dateText != null && date == null) {
            errors += LlmValidationError(LlmErrorCode.INVALID_DATE, "date")
        }

        val timeText = readString(json, "time", errors)?.trim()
        val time = timeText?.takeIf { clockTime.matches(it) }?.let {
            runCatching { LocalTime.parse(it) }.getOrNull()
        }
        if (timeText != null && time == null) {
            errors += LlmValidationError(LlmErrorCode.INVALID_TIME, "time")
        }

        val last4Text = readStringOrNumber(json, "instrumentLast4", errors)?.trim()
        val instrumentLast4 = last4Text?.takeIf { last4.matches(it) }
        if (last4Text != null && instrumentLast4 == null) {
            errors += LlmValidationError(LlmErrorCode.INVALID_LAST4, "instrumentLast4")
        }

        val reference = readString(json, "reference", errors)?.let {
            val trimmed = it.trim()
            when {
                trimmed.isEmpty() -> null
                trimmed.length > maxReferenceLength -> {
                    errors += LlmValidationError(LlmErrorCode.REFERENCE_TOO_LONG, "reference")
                    null
                }

                else -> trimmed
            }
        }

        if (errors.isNotEmpty()) return LlmValidationResult.Invalid(errors)

        return LlmValidationResult.Valid(
            LlmParsedFields(
                isTransaction = true,
                merchant = merchant,
                amount = amount,
                currency = currency,
                direction = direction,
                category = category,
                date = date,
                time = time,
                instrumentLast4 = instrumentLast4,
                reference = reference,
            ),
        )
    }

    private fun invalid(code: LlmErrorCode, field: String): LlmValidationResult =
        LlmValidationResult.Invalid(listOf(LlmValidationError(code, field)))

    private fun readString(
        json: JsonObject,
        name: String,
        errors: MutableList<LlmValidationError>,
    ): String? {
        val element = json[name] ?: return null
        if (element is JsonNull) return null
        if (element !is JsonPrimitive || !element.isString) {
            errors += LlmValidationError(LlmErrorCode.WRONG_TYPE, name)
            return null
        }
        return element.content
    }

    private fun readStringOrNumber(
        json: JsonObject,
        name: String,
        errors: MutableList<LlmValidationError>,
    ): String? {
        val element = json[name] ?: return null
        if (element is JsonNull) return null
        if (element !is JsonPrimitive) {
            errors += LlmValidationError(LlmErrorCode.WRONG_TYPE, name)
            return null
        }
        return element.content
    }

    private fun parseAmount(raw: String): BigDecimal? {
        val trimmed = raw.trim()
        val normalized = when {
            plainAmount.matches(trimmed) -> trimmed.removePrefix("+")
            groupedAmount.matches(trimmed) -> trimmed.replace(",", "")
            else -> return null
        }
        val value = runCatching { BigDecimal(normalized) }.getOrNull() ?: return null
        if (value.signum() <= 0) return null
        if (value.stripTrailingZeros().scale() > 3) return null
        return value
    }
}
