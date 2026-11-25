package com.expensetracker.domain.parse

import com.expensetracker.domain.model.BankProfile

sealed interface TemplateDetection {
    data class Matched(val template: SmsTemplate) : TemplateDetection

    data class NoMatch(
        val failure: ParseFailure,
        val reason: NeedsLlmReason,
    ) : TemplateDetection
}

/**
 * Bank-aware template detection. The body is matched against the known
 * templates, then the bank's allow-list decides whether that template is
 * permitted. A template that physically matches but is not enabled for the
 * bank is reported as [ParseFailureCode.UNSUPPORTED_TEMPLATE].
 */
object TemplateDetector {

    private val PATTERNS: Map<SmsTemplate, Regex> = mapOf(
        SmsTemplate.CIB_CREDIT_CARD_CHARGE_EN to
            Regex("""(?i)\bwas\s+charged\s+for\b"""),
        SmsTemplate.CIB_DEBIT_CARD_CHARGE_AR to
            Regex("""تم\s+خصم\s+مبلغ"""),
        SmsTemplate.HSBC_CREDIT_CARD_USE_EN to
            Regex("""(?i)\bhas\s+been\s+used\s+for\b"""),
        SmsTemplate.INSTAPAY_TRANSFER_AR to
            Regex("""تحويل\s+لحظي|(?i)\binstapay\b|بمبلغ.*حسابك"""),
    )

    fun detect(bank: BankProfile, normalizedBody: String): TemplateDetection {
        val matches = SmsTemplate.entries.filter { template ->
            PATTERNS.getValue(template).containsMatchIn(normalizedBody)
        }
        if (matches.isEmpty()) {
            return TemplateDetection.NoMatch(
                failure = ParseFailure(ParseFailureCode.UNKNOWN_TEMPLATE),
                reason = NeedsLlmReason.UNKNOWN_TEMPLATE,
            )
        }

        val allowed = matches.firstOrNull { it.id in bank.templates }
        if (allowed != null) return TemplateDetection.Matched(allowed)

        return TemplateDetection.NoMatch(
            failure = ParseFailure(
                code = ParseFailureCode.UNSUPPORTED_TEMPLATE,
                detail = matches.first().id,
            ),
            reason = NeedsLlmReason.UNSUPPORTED_TEMPLATE,
        )
    }
}
