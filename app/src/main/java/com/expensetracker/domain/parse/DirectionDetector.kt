package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Direction
import java.util.Locale

/**
 * Direction comes from explicit phrases only. Both indicators present is
 * treated as ambiguous ([Direction.UNKNOWN]) rather than guessing.
 *
 * [isDeclined] is deliberately separate: a declined authorisation is not a
 * movement of money, but it still names an amount and a merchant, so the parser
 * must not post it at full confidence. Generic parsing uses it to cap
 * confidence below the default threshold.
 */
object DirectionDetector {

    private val DEBIT_INDICATORS = listOf(
        "charged for",
        "charged",
        "has been used for",
        "تم خصم",
        "من حسابك",
        "تم إرسال",
        // Generic wording used by banks without a locked template.
        "debited",
        "debit of",
        "withdrawn",
        "withdrawal",
        "withdrew",
        "spent",
        "purchase",
        "paid",
        "payment",
        "deducted",
        "cash advance",
        "تم الشراء",
        "شراء",
        "سحب",
        "دفع",
        "حوالة",
    )

    private val CREDIT_INDICATORS = listOf(
        "refund",
        "استرداد",
        "إلى حسابك",
        "تم استلام",
        "تم إضافة",
        // Generic wording used by banks without a locked template.
        "credited",
        "credit of",
        "received",
        "deposited",
        "deposit",
        "incoming transfer",
        "salary credit",
        "تم إيداع",
        "إيداع",
        "ايداع",
        "تم رد",
    )

    /**
     * Authorisation outcomes that are not a completed movement of money. Kept
     * broad on purpose: a false positive only asks the user to confirm, while a
     * false negative silently records a transaction that never happened.
     */
    private val DECLINED = Regex(
        """(?:\bdeclined\b|\brejected\b|\bfailed\b|\bunsuccessful\b|\bnot\s+completed\b|""" +
            """\bcancell?ed\b|\binsufficient\s+(?:funds|balance)\b|""" +
            """مرفوض|مرفوضة|ملغ[ىي]|فشل|غير\s+ناجح|رصيد\s+غير\s+كاف[يٍ]|تم\s+الرفض)""",
        RegexOption.IGNORE_CASE,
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

    /** True when the message reports a declined, failed, or cancelled request. */
    fun isDeclined(body: String): Boolean = DECLINED.containsMatchIn(body)
}
