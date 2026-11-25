package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Direction
import java.util.Locale

/**
 * Direction comes from explicit phrases only. Both indicators present is
 * treated as ambiguous ([Direction.UNKNOWN]) rather than guessing.
 */
object DirectionDetector {

    private val DEBIT_INDICATORS = listOf(
        "charged for",
        "has been used for",
        "تم خصم",
        "من حسابك",
        "تم إرسال",
    )

    private val CREDIT_INDICATORS = listOf(
        "refund",
        "استرداد",
        "إلى حسابك",
        "تم استلام",
        "تم إضافة",
    )

    fun detect(body: String): Direction {
        val lower = body.lowercase(Locale.ROOT)
        val debit = DEBIT_INDICATORS.any { lower.contains(it.lowercase(Locale.ROOT)) }
        val credit = CREDIT_INDICATORS.any { lower.contains(it.lowercase(Locale.ROOT)) }
        return when {
            debit && !credit -> Direction.DEBIT
            credit && !debit -> Direction.CREDIT
            else -> Direction.UNKNOWN
        }
    }
}
