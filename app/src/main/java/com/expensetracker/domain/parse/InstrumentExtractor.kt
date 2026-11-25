package com.expensetracker.domain.parse

/** Extracts the card/account last four digits and InstaPay references. */
object InstrumentExtractor {

    private val LAST4 = Regex("""(?:#|\*{2,4})\s*(\d{4})\b""")
    private val ARABIC_REFERENCE = Regex("""برقم\s+مرجعي\s+([A-Za-z0-9]+)""")
    private val ENGLISH_REFERENCE = Regex("""(?i)\breference\s*(?:number|no\.?)?\s*[:#]?\s*([A-Za-z0-9]+)""")

    fun last4(body: String): String? = LAST4.find(body)?.groupValues?.get(1)

    fun reference(body: String): String? =
        ARABIC_REFERENCE.find(body)?.groupValues?.get(1)
            ?: ENGLISH_REFERENCE.find(body)?.groupValues?.get(1)
}
