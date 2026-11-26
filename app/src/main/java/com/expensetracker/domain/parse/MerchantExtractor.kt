package com.expensetracker.domain.parse

/**
 * Merchant extraction is intentionally template-specific. It runs on the
 * normalized body (single spaces, ASCII digits) but preserves case, dots and
 * slashes. Bank truncation such as "Flash Technolog" is kept as-is.
 */
object MerchantExtractor {

    private val CIB_CREDIT_CARD = Regex(
        """(?i)\bat\s+(.+?)\s+on\s+\d{1,2}/\d{1,2}/\d{2,4}""",
    )
    private val CIB_CREDIT_CARD_FALLBACK = Regex(
        """(?i)\bat\s+(.+?)(?:\.\s*(?:For\s+more|Card\s+available)|$)""",
    )

    private val HSBC = Regex(
        """(?i)\bat\s+(.+?)\.\s*Your\s+available\s+limit""",
    )
    private val HSBC_FALLBACK = Regex(
        """(?i)\bat\s+(.+?)(?:\.\s*(?:Your|For)\s|$)""",
    )

    private val CIB_DEBIT = Regex(
        """عند\s+(.+?)\s+في\s+\d{1,2}/\d{1,2}/\d{2,4}""",
    )
    private val CIB_DEBIT_FALLBACK = Regex(
        """عند\s+(.+?)(?:,|\s+الرصيد\s+المتاح|$)""",
    )

    fun cibCreditCard(body: String): String? =
        clean(CIB_CREDIT_CARD.find(body)?.groupValues?.get(1))
            ?: clean(CIB_CREDIT_CARD_FALLBACK.find(body)?.groupValues?.get(1))

    /**
     * Stops at ". Your available limit" rather than the first period, so
     * "APPLE.COM/BILL" is never truncated.
     */
    fun hsbcCreditCard(body: String): String? =
        clean(HSBC.find(body)?.groupValues?.get(1))
            ?: clean(HSBC_FALLBACK.find(body)?.groupValues?.get(1))

    fun cibDebitCard(body: String): String? =
        clean(CIB_DEBIT.find(body)?.groupValues?.get(1))
            ?: clean(CIB_DEBIT_FALLBACK.find(body)?.groupValues?.get(1))

    // Generic forms: "at Cafe X on ...", "at Cafe X.", "عند Cafe X في ...",
    // "لدى Cafe X بتاريخ ...". The look-ahead keeps dates, times, and the
    // following balance clause out of the merchant value.
    private val GENERIC_AT = Regex(
        """(?i)\bat\s+(.+?)(?=\s+on\s+\d|\s+at\s+\d{1,2}:\d{2}|[.;،]|\s+with\s+card|$)""",
    )
    private val GENERIC_AT_AR = Regex(
        """(?i)عند\s+(.+?)(?=\s+في\s+\d|\s+بتاريخ|[،.;]|$)""",
    )
    private val GENERIC_LADA = Regex(
        """(?i)لدى\s+(.+?)(?=\s+في\s+\d|\s+بتاريخ|[،.;]|$)""",
    )

    fun generic(body: String): String? =
        clean(GENERIC_AT.find(body)?.groupValues?.get(1))
            ?: clean(GENERIC_AT_AR.find(body)?.groupValues?.get(1))
            ?: clean(GENERIC_LADA.find(body)?.groupValues?.get(1))

    private val TIME_ONLY = Regex("""\d{1,2}:\d{2}""")
    private val DIGITS_ONLY = Regex("""\d+""")

    private fun clean(raw: String?): String? {
        if (raw == null) return null
        val collapsed = SmsNormalizer.collapseWhitespace(raw)
        val trimmed = collapsed.trimEnd('.', ',', ';', '،').trim()
        if (trimmed.isEmpty()) return null
        // A fallback anchored on " at " can land on the transaction time when
        // the merchant is absent; never treat a clock value as a merchant.
        if (TIME_ONLY.matches(trimmed) || DIGITS_ONLY.matches(trimmed)) return null
        return trimmed
    }
}
