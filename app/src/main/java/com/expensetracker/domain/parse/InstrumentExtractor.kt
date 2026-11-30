package com.expensetracker.domain.parse

/** Extracts the card/account last four digits and InstaPay references. */
object InstrumentExtractor {

    private val LAST4 = Regex("""(?:#|\*{2,4})\s*(\d{4})\b""")
    private val ARABIC_REFERENCE = Regex("""برقم\s+مرجعي\s+([A-Za-z0-9]+)""")
    private val ENGLISH_REFERENCE = Regex("""(?i)\breference\s*(?:number|no\.?)?\s*[:#]?\s*([A-Za-z0-9]+)""")

    /**
     * Generic last-4 forms used by banks without a locked template. Anchored on
     * a card/account keyword or "ending in" so an amount or reference is never
     * mistaken for an instrument.
     *
     * Mask characters cover the variants banks actually print: `*`, `#`, `x`,
     * `•`, and `·`. Arabic wording covers "ends with", "last 4 digits", and the
     * article-less form the SMS often uses.
     */
    private val GENERIC_LAST4 = listOf(
        Regex(
            """(?i)\b(?:card|account|a/c)\s*(?:no\.?|number)?\s*""" +
                """(?:ending\s*(?:in|with)?\s*)?[*#x\u2022\u00B7]+\s*(\d{4})\b""",
        ),
        Regex(
            """(?i)\b(?:card|account|a/c)\s*(?:no\.?|number)?\s*""" +
                """(?:ending\s*(?:in|with)?\s*)?(\d{4})\b""",
        ),
        Regex("""(?i)\bending\s+(?:in|with)\s+(\d{4})\b"""),
        Regex(
            """(?:بطاقة|حساب|كارت)\s*(?:رقم)?\s*""" +
                """(?:المنتهي(?:ة)?\s*(?:بـ|ب)?\s*)?[*#x\u2022\u00B7]*\s*(\d{4})\b""",
        ),
        Regex("""المنتهي(?:ة)?\s*(?:بـ|ب)\s*#?\s*(\d{4})\b"""),
        Regex("""آخر\s*(?:4|أربعة|اربعة)\s*(?:أرقام|ارقام|خانات)\s*[:#]?\s*(\d{4})\b"""),
    )

    fun last4(body: String): String? = LAST4.find(body)?.groupValues?.get(1)

    fun genericLast4(body: String): String? =
        last4(body) ?: GENERIC_LAST4.firstNotNullOfOrNull { regex ->
            regex.find(body)?.groupValues?.get(1)
        }

    fun reference(body: String): String? =
        ARABIC_REFERENCE.find(body)?.groupValues?.get(1)
            ?: ENGLISH_REFERENCE.find(body)?.groupValues?.get(1)
}
