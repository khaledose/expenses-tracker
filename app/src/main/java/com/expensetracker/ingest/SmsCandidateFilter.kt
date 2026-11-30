package com.expensetracker.ingest

import com.expensetracker.domain.parse.SmsNormalizer
import java.util.Locale

/** Why an inbound SMS was dropped before it reached encrypted storage. */
enum class SmsRejectionReason {
    OTP,
    MARKETING,
    BALANCE_ONLY,
    NOT_TRANSACTION,
}

/** Result of the pure pre-storage candidate filter. */
sealed interface SmsCandidate {
    data object Transaction : SmsCandidate

    data class Rejected(val reason: SmsRejectionReason) : SmsCandidate
}

/**
 * Pure, log-safe pre-storage filter.
 *
 * Order matters:
 * 1. OTP / verification messages are dropped first, even when they mention an
 *    amount, because their contents must never reach an LLM.
 * 2. Obvious marketing is dropped unless it also carries both money and a
 *    transfer/charge verb, which is the signature of a real bank notification.
 * 3. Everything else needs at least a currency/amount or a transaction verb.
 *
 * The original body is never mutated; matching uses [SmsNormalizer] only.
 */
object SmsCandidateFilter {

    fun classify(body: String): SmsCandidate {
        val normalized = SmsNormalizer.normalize(body)
        if (normalized.isBlank()) {
            return SmsCandidate.Rejected(SmsRejectionReason.NOT_TRANSACTION)
        }
        val lower = normalized.lowercase(Locale.ROOT)

        if (OTP.containsMatchIn(lower)) {
            return SmsCandidate.Rejected(SmsRejectionReason.OTP)
        }

        val hasMoney = CURRENCY.containsMatchIn(lower) || AMOUNT.containsMatchIn(lower)
        val hasVerb = TRANSACTION_VERB.containsMatchIn(lower)

        if (MARKETING.containsMatchIn(lower) && !(hasMoney && STRONG_VERB.containsMatchIn(lower))) {
            return SmsCandidate.Rejected(SmsRejectionReason.MARKETING)
        }

        // A balance/limit alert can contain a currency and amount without being
        // a transaction. Transaction messages also mention balances/limits, so
        // only reject when there is no transaction verb.
        if (BALANCE_OR_LIMIT.containsMatchIn(lower) && !hasVerb) {
            return SmsCandidate.Rejected(SmsRejectionReason.BALANCE_ONLY)
        }

        if (!hasMoney && !hasVerb) {
            return SmsCandidate.Rejected(SmsRejectionReason.NOT_TRANSACTION)
        }
        return SmsCandidate.Transaction
    }

    fun rejection(body: String): SmsRejectionReason? =
        (classify(body) as? SmsCandidate.Rejected)?.reason

    fun isCandidate(body: String): Boolean = classify(body) is SmsCandidate.Transaction

    /** True when the normalized body contains a spending/transfer verb. */
    fun hasTransactionVerb(body: String): Boolean =
        TRANSACTION_VERB.containsMatchIn(SmsNormalizer.normalize(body).lowercase(Locale.ROOT))

    // Arabic indicators deliberately use substring matching: Java's `\b` is
    // defined over ASCII word characters and does not work for Arabic script.
    private val OTP = Regex(
        """(?:\botp\b|\bone[-\s]?time\b|\bverification\s+code\b|\bsecurity\s+code\b|""" +
            """\bpasscode\b|\bverify\b|رمز|كود|تحقق|لا\s*تشارك)""",
    )

    // Normalization maps Arabic-Indic digits and the Egyptian pound word `جم`
    // to ASCII/`EGP`, so this list only needs the canonical forms.
    private val CURRENCY = Regex(
        """(?<![a-z])(?:egp|usd|eur|gbp|sar|aed|kwd|qar|bhd|omr|jod|chf|cad|aud|jpy|try|cny|inr|""" +
            """جنيه|ريال|درهم)(?![a-z])|[$€£]""",
    )

    private val AMOUNT = Regex(
        """(?<!\d)\d{1,3}(?:,\d{3})+(?:\.\d{1,3})?(?!\d)|(?<!\d)\d+\.\d{1,3}(?!\d)""",
    )

    private val TRANSACTION_VERB = Regex(
        """(?:\bcharged\b|\bused\s+for\b|\bdebited\b|\bcredited\b|""" +
            """\bpurchas(?:e|ed|es|ing)\b|\brefund(?:ed|s)?\b|\btransfer(?:red|s)?\b|""" +
            """\bpayment\b|\bpaid\b|\bwithdraw(?:al|n|s)?\b|\bdeposit(?:ed|s)?\b|""" +
            """\bdebit\b(?!\s+card)|\bcredit\b(?!\s+card)|""" +
            """خصم|تحويل|شراء|استرداد|سحب|إيداع|ايداع|دفع|حوالة)""",
    )

    /**
     * A subset used only to rescue a marketing-looking message that is really a
     * transaction. "purchase", "debit card", and "credit card" are excluded
     * because marketing copy uses them constantly.
     */
    private val STRONG_VERB = Regex(
        """(?:\bcharged\b|\bused\s+for\b|\bdebited\b|\bcredited\b|\brefund(?:ed|s)?\b|""" +
            """\btransfer(?:red|s)?\b|\bwithdraw(?:al|n|s)?\b|\bdeposit(?:ed|s)?\b|""" +
            """خصم|تحويل|استرداد|سحب|إيداع|ايداع)""",
    )

    private val BALANCE_OR_LIMIT = Regex(
        """(?:\bavailable\s+(?:balance|limit)\b|\bbalance\s+is\b|""" +
            """\b(?:current|card)\s+balance\b|""" +
            """\bremaining\s+balance\b|الرصيد(?:\s+المتاح)?|""" +
            """الحد\s+(?:المتاح|الأقصى|الائتماني))""",
    )

    private val MARKETING = Regex(
        """(?:\boffer(?:s|ed|ing)?\b|\bpromotions?\b|\bpromo\b|\bdiscount(?:s|ed)?\b|\bsale\b|""" +
            """\bprizes?\b|\bwinner\b|\bcashback\b|\bcoupons?\b|\bsubscribe\b|\bapply\s+now\b|""" +
            """\blimited[-\s]time\b|\bexclusive\b|عرض|عروض|تخفيض|تخفيضات|جائزة|اربح|كوبون|""" +
            """اشترك|سجل الآن|خصم خاص)""",
    )
}
