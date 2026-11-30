package com.expensetracker.domain.parse

import java.util.Locale

/**
 * Stable identity for merchant-to-category learning.
 *
 * Banks append noise to the merchant they print: a branch, a district, a POS
 * prefix, a till number. Using the whole normalized string as the identity means
 * `CARREFOUR MAADI` and `CARREFOUR CITY CENTRE` are two merchants, so a
 * correction on one never applies to the other.
 *
 * The key is the head of the merchant: the first [MAX_TOKENS] significant tokens
 * after removing digits, single letters, and known branch/store noise. Arabic
 * letters are kept as tokens, so `كارفور المعادي` keys to `كارفور المعادي`.
 *
 * This is intentionally conservative. A key that is too wide only files a row
 * under a category the user can correct again; a key that is too narrow simply
 * never converges. When nothing survives filtering the whole normalized merchant
 * is used, so the key is never blank for a non-blank input.
 */
object MerchantKey {

    private const val MAX_TOKENS = 2

    private val TOKEN_SPLIT = Regex("""[^A-Za-z0-9\u0600-\u06FF]+""")

    /** Branch, channel, geography, and legal-suffix noise that banks append. */
    private val NOISE = setOf(
        "POS",
        "PURCHASE",
        "PAYMENT",
        "PAY",
        "CARD",
        "ONLINE",
        "INTERNET",
        "MOBILE",
        "APP",
        "STORE",
        "BRANCH",
        "BR",
        "SHOP",
        "MALL",
        "CITY",
        "CENTRE",
        "CENTER",
        "PLAZA",
        "TOWER",
        "COMPOUND",
        "STREET",
        "ST",
        "ROAD",
        "RD",
        "NEW",
        "THE",
        "AND",
        "OF",
        "FOR",
        "LTD",
        "LLC",
        "CO",
        "COMPANY",
        "SAE",
        "SA",
        "EGYPT",
        "CAIRO",
        "GIZA",
        "ALEX",
        "ALEXANDRIA",
        "MAADI",
        "NASR",
        "ZAMALEK",
        "HELIOPOLIS",
        "MOHANDESSIN",
        "DOKKI",
        "TAGAMOA",
        "REHAB",
        "SHEIKH",
        "ZAYED",
    )

    fun of(normalizedMerchant: String): String {
        val upper = SmsNormalizer.collapseWhitespace(normalizedMerchant.uppercase(Locale.ROOT))
        if (upper.isEmpty()) return upper
        val tokens = TOKEN_SPLIT.split(upper)
            .filter { token -> token.isNotEmpty() }
            .filterNot { token -> token.length == 1 }
            .filterNot { token -> token.all { it.isDigit() } }
            .filterNot { token -> token in NOISE }
        val key = tokens.take(MAX_TOKENS).joinToString(" ")
        return key.ifEmpty { upper }
    }
}
