package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Category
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

    fun resolve(template: SmsTemplate, merchant: String?): CategoryDecision {
        if (template == SmsTemplate.INSTAPAY_TRANSFER_AR) {
            return CategoryDecision(Category.TRANSFER, lowConfidence = false)
        }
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
