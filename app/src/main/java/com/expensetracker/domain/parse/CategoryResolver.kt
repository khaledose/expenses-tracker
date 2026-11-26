package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import java.util.Locale

data class CategoryDecision(
    val category: Category,
    val lowConfidence: Boolean,
)

/**
 * Locked category map. InstaPay is always a transfer. Flash and PayPal have no
 * reliable category in the message, so they are marked low confidence and may
 * be enriched by the LLM.
 */
object CategoryResolver {

    private val CASH_WITHDRAWAL = Regex(
        """(?i)(?:\batm\b|\bcash\s+withdraw(?:al)?\b|\bwithdrew\s+cash\b|""" +
            """سحب\s+نقدي|ماكينة\s+صراف|صراف\s+آلي)""",
    )
    private val TRANSFER = Regex(
        """(?i)(?:\binstapay\b|\btransfer(?:red)?\b|تحويل\s+لحظي|حوالة)""",
    )

    fun resolve(template: SmsTemplate, merchant: String?): CategoryDecision {
        if (template == SmsTemplate.INSTAPAY_TRANSFER_AR) {
            return CategoryDecision(Category.TRANSFER, lowConfidence = false)
        }
        return byMerchant(merchant)
    }

    /**
     * Category for a sender/bank without a locked template. InstaPay and
     * transfer wording map to TRANSFER, cash wording to CASH_WITHDRAWAL, then
     * the shared merchant map applies. Anything else stays OTHER so the LLM may
     * enrich it later.
     */
    fun resolveGeneric(
        merchant: String?,
        channel: Channel,
        body: String,
    ): CategoryDecision {
        if (channel == Channel.INSTAPAY) {
            return CategoryDecision(Category.TRANSFER, lowConfidence = false)
        }
        if (CASH_WITHDRAWAL.containsMatchIn(body)) {
            return CategoryDecision(Category.CASH_WITHDRAWAL, lowConfidence = false)
        }
        if (TRANSFER.containsMatchIn(body)) {
            return CategoryDecision(Category.TRANSFER, lowConfidence = false)
        }
        return byMerchant(merchant)
    }

    private fun byMerchant(merchant: String?): CategoryDecision {
        val normalized = merchant?.uppercase(Locale.ROOT)
        return when {
            normalized == null -> CategoryDecision(Category.OTHER, lowConfidence = false)
            normalized.contains("APPLE.COM/BILL") ->
                CategoryDecision(Category.SUBSCRIPTIONS, lowConfidence = false)
            normalized.startsWith("FLASH") ->
                CategoryDecision(Category.SHOPPING, lowConfidence = true)
            normalized.contains("PAYPAL") ->
                CategoryDecision(Category.OTHER, lowConfidence = true)
            else -> CategoryDecision(Category.OTHER, lowConfidence = false)
        }
    }
}
