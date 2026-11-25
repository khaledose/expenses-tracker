package com.expensetracker.domain.parse

import java.util.Locale

/**
 * Pure text normalization for rule matching. It never mutates the original SMS
 * body stored on [ParseInput]; callers always keep the raw body for storage.
 */
object SmsNormalizer {

    private val WHITESPACE = Regex("""\s+""")
    private val ISO_CURRENCY = Regex("[A-Z]{3}")
    private val EGYPTIAN_POUND_ALIAS = Regex("""(?<!\p{L})جم(?!\p{L})""")

    /** Converts Arabic-Indic / Persian digits and separator variants to ASCII. */
    fun normalize(body: String): String =
        asciiDigits(body)
            .replace('\u066B', '.') // Arabic decimal separator ٫
            .replace('\u066C', ',') // Arabic thousands separator ٬
            .replace('\u060C', ',') // Arabic comma ،
            .replace('\u00A0', ' ') // non-breaking space
            .replace(EGYPTIAN_POUND_ALIAS, "EGP")
            .replace(WHITESPACE, " ")
            .trim()

    /**
     * Maps the Arabic currency word to its ISO code; returns null for tokens
     * that are not recognizable currencies.
     */
    fun normalizeCurrencyAlias(token: String): String? {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return null
        val upper = trimmed.uppercase(Locale.ROOT)
        return when (upper) {
            "جم", "ج.م" -> "EGP"
            else -> upper.takeIf { ISO_CURRENCY.matches(it) }
        }
    }

    /** Uppercase merchant with collapsed whitespace; dots and slashes survive. */
    fun normalizeMerchant(merchant: String): String =
        collapseWhitespace(merchant.trim()).uppercase(Locale.ROOT)

    fun collapseWhitespace(value: String): String = value.replace(WHITESPACE, " ").trim()

    private fun asciiDigits(input: String): String = buildString(input.length) {
        for (c in input) {
            when (c) {
                in '\u0660'..'\u0669' -> append('0' + (c - '\u0660'))
                in '\u06F0'..'\u06F9' -> append('0' + (c - '\u06F0'))
                else -> append(c)
            }
        }
    }
}
