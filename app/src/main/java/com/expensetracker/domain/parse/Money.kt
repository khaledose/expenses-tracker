package com.expensetracker.domain.parse

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

data class ParsedMoney(
    val amountMinor: Long,
    val currency: String,
)

sealed interface MoneyExtraction {
    data class Found(val money: ParsedMoney) : MoneyExtraction

    data object Missing : MoneyExtraction

    data class MissingCurrency(val rawAmount: String?) : MoneyExtraction

    data class InvalidAmount(val currency: String?) : MoneyExtraction
}

/** ISO 4217 helpers. Minor units always follow the currency exponent. */
object CurrencyCodes {

    fun normalize(token: String): String? = SmsNormalizer.normalizeCurrencyAlias(token)

    fun isKnown(code: String): Boolean = exponentOrNull(code) != null

    fun exponent(code: String): Int = exponentOrNull(code) ?: 2

    private fun exponentOrNull(code: String): Int? =
        runCatching { Currency.getInstance(code) }
            .getOrNull()
            ?.defaultFractionDigits
            ?.takeIf { it >= 0 }
}

/** A currency + number pair found in free text, ordered by its index. */
data class MoneyCandidate(
    val index: Int,
    val currencyToken: String,
    val amountToken: String,
)

/**
 * Finds the transaction amount inside an already-isolated clause. Balance and
 * limit clauses must be removed before calling; [extract] also strips known
 * balance markers defensively.
 */
object MoneyParser {

    private const val NUMBER = """\d+(?:[.,\u00A0 ]\d+)*"""
    private const val CURRENCY = """(?:[A-Za-z]{3}|جم|ج\.م)"""

    private val CURRENCY_FIRST = Regex("""($CURRENCY)\s*($NUMBER)""", RegexOption.IGNORE_CASE)
    private val CURRENCY_LAST = Regex("""($NUMBER)\s*($CURRENCY)""", RegexOption.IGNORE_CASE)
    private val STANDALONE_NUMBER = Regex(NUMBER)
    private val PLAIN_DECIMAL = Regex("""\d+(?:\.\d+)?""")
    private val BALANCE_MARKERS = Regex(
        """(?i)(الرصيد\s+المتاح|available\s+limit|available\s+balance)""",
    )

    /**
     * All currency/amount pairs in [text], in document order. Callers that
     * need to exclude balance/limit figures can inspect [MoneyCandidate.index]
     * against their own clause boundaries before converting the amount.
     */
    fun candidates(text: String): List<MoneyCandidate> = buildList {
        CURRENCY_FIRST.findAll(text).forEach { match ->
            add(MoneyCandidate(match.range.first, match.groupValues[1], match.groupValues[2]))
        }
        CURRENCY_LAST.findAll(text).forEach { match ->
            add(MoneyCandidate(match.range.first, match.groupValues[2], match.groupValues[1]))
        }
    }.sortedBy { it.index }

    fun extract(amountClause: String?): MoneyExtraction {
        if (amountClause.isNullOrBlank()) return MoneyExtraction.Missing
        val clause = stripBalance(amountClause)

        val candidates = candidates(clause)

        var sawKnownCurrency = false
        for (candidate in candidates) {
            val currency = CurrencyCodes.normalize(candidate.currencyToken) ?: continue
            if (!CurrencyCodes.isKnown(currency)) continue
            sawKnownCurrency = true
            val minor = parseMinor(candidate.amountToken, currency) ?: continue
            return MoneyExtraction.Found(ParsedMoney(minor, currency))
        }
        if (sawKnownCurrency) {
            val firstKnown = candidates.firstNotNullOfOrNull { candidate ->
                CurrencyCodes.normalize(candidate.currencyToken)?.takeIf(CurrencyCodes::isKnown)
            }
            return MoneyExtraction.InvalidAmount(firstKnown)
        }

        val standalone = STANDALONE_NUMBER.find(clause)?.value
        return if (standalone != null) {
            MoneyExtraction.MissingCurrency(standalone)
        } else {
            MoneyExtraction.Missing
        }
    }

    /** Converts a major-unit decimal to minor units using the ISO exponent. */
    fun toMinor(amount: BigDecimal, currency: String): Long? {
        if (amount.signum() <= 0) return null
        val exponent = CurrencyCodes.exponent(currency)
        val stripped = amount.stripTrailingZeros()
        if (stripped.scale() > exponent) return null
        return runCatching {
            stripped.movePointRight(exponent)
                .setScale(0, RoundingMode.UNNECESSARY)
                .longValueExact()
        }.getOrNull()
    }

    fun parseMinor(amountToken: String, currency: String): Long? {
        val normalized = normalizeNumber(amountToken) ?: return null
        val value = runCatching { BigDecimal(normalized) }.getOrNull() ?: return null
        return toMinor(value, currency)
    }

    fun stripBalance(clause: String): String {
        val marker = BALANCE_MARKERS.find(clause) ?: return clause
        return clause.substring(0, marker.range.first)
    }

    /**
     * Normalizes grouping and decimal separators defensively:
     * - `1,234.56` and `1.234,56` -> 1234.56
     * - `1 234,56` -> 1234.56
     * - `1,234` -> 1234 (three-digit groups are grouping, not decimals)
     */
    fun normalizeNumber(raw: String): String? {
        val compact = raw.replace('\u00A0', ' ').trim().replace(" ", "")
        if (compact.isEmpty()) return null
        if (compact.any { !it.isDigit() && it != '.' && it != ',' }) return null

        val lastDot = compact.lastIndexOf('.')
        val lastComma = compact.lastIndexOf(',')
        val decimalIndex = when {
            lastDot >= 0 && lastComma >= 0 -> maxOf(lastDot, lastComma)
            lastDot >= 0 -> if (isDecimalSeparator(compact, '.')) lastDot else -1
            lastComma >= 0 -> if (isDecimalSeparator(compact, ',')) lastComma else -1
            else -> -1
        }

        val groupingPart = if (decimalIndex >= 0) compact.substring(0, decimalIndex) else compact
        val groupingSeparator = when {
            decimalIndex >= 0 -> if (compact[decimalIndex] == '.') ',' else '.'
            compact.contains(',') -> ','
            compact.contains('.') -> '.'
            else -> null
        }
        if (groupingSeparator != null && groupingPart.contains(groupingSeparator)) {
            if (!isValidGrouping(groupingPart, groupingSeparator)) return null
        }

        val digits = StringBuilder(compact.length)
        compact.forEachIndexed { index, c ->
            when {
                c.isDigit() -> digits.append(c)
                index == decimalIndex -> digits.append('.')
                else -> Unit // grouping separator
            }
        }

        val result = digits.toString()
        return result.takeIf { PLAIN_DECIMAL.matches(it) }
    }

    /** Groups after the first must have exactly three digits ("1,234,567"). */
    private fun isValidGrouping(value: String, separator: Char): Boolean {
        if (value.any { !it.isDigit() && it != separator }) return false
        val parts = value.split(separator)
        if (parts.size < 2) return true
        if (parts[0].isEmpty() || parts[0].length > 3) return false
        return parts.drop(1).all { it.length == 3 }
    }

    private fun isDecimalSeparator(value: String, separator: Char): Boolean {
        val positions = value.mapIndexedNotNull { index, c ->
            if (c == separator) index else null
        }
        if (positions.isEmpty()) return false
        if (positions.size == 1) {
            val fractionLength = value.length - positions[0] - 1
            if (fractionLength == 0) return false
            if (fractionLength <= 2) return true
            if (fractionLength == 3) {
                // "1,234" is grouping; "1234.567" is a three-decimal amount.
                return value.substring(0, positions[0]).length > 3
            }
            return false
        }
        // Multiple separators: grouping when every group after the first has
        // three digits ("1,234,567").
        return value.split(separator).drop(1).any { it.length != 3 }
    }
}
