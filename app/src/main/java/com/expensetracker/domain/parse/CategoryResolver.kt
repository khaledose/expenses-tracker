package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel

data class CategoryDecision(
    val category: Category,
    val lowConfidence: Boolean,
)

/**
 * Thin adapter between the parser and the data-driven [CategoryRules] table.
 *
 * Two structural facts stay in code because they follow from the channel rather
 * than from wording:
 *
 * - an InstaPay message is always a transfer;
 * - a locked InstaPay template is always a transfer.
 *
 * Everything else is the ordered keyword table from `assets/category_rules.json`.
 * Locked templates only consult merchant-scope rules so that unrelated body
 * wording ("transfer") cannot re-file a card purchase.
 */
object CategoryResolver {

    fun resolve(
        template: SmsTemplate,
        merchant: String?,
        rules: CategoryRules = CategoryRules.DEFAULT,
    ): CategoryDecision {
        if (template == SmsTemplate.INSTAPAY_TRANSFER_AR) {
            return CategoryDecision(Category.TRANSFER, lowConfidence = false)
        }
        return rules.matchMerchant(merchant) ?: CategoryDecision(Category.OTHER, false)
    }

    /**
     * Category for a sender/bank without a locked template. Body-scope rules
     * (cash withdrawal, transfer, salary) run before merchant rules, which is
     * the order the hand-written checks used to run in.
     */
    fun resolveGeneric(
        merchant: String?,
        channel: Channel,
        body: String,
        rules: CategoryRules = CategoryRules.DEFAULT,
    ): CategoryDecision {
        if (channel == Channel.INSTAPAY) {
            return CategoryDecision(Category.TRANSFER, lowConfidence = false)
        }
        return rules.matchTransaction(merchant, body) ?: CategoryDecision(Category.OTHER, false)
    }
}
