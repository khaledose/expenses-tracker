package com.expensetracker.domain.parse

import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.InstrumentType

/**
 * The four locked Phase 2 templates. The [id] is the identifier used by
 * `assets/banks.json`; a template is only usable when the supplied bank lists
 * it.
 */
enum class SmsTemplate(
    val id: String,
    val channel: Channel,
    val instrumentType: InstrumentType,
    /** InstaPay transfers intentionally have no merchant. */
    val expectsMerchant: Boolean,
) {
    CIB_CREDIT_CARD_CHARGE_EN(
        id = "cib_credit_card_charge_en",
        channel = Channel.CARD,
        instrumentType = InstrumentType.CREDIT_CARD,
        expectsMerchant = true,
    ),
    CIB_DEBIT_CARD_CHARGE_AR(
        id = "cib_debit_card_charge_ar",
        channel = Channel.CARD,
        instrumentType = InstrumentType.DEBIT_CARD,
        expectsMerchant = true,
    ),
    HSBC_CREDIT_CARD_USE_EN(
        id = "hsbc_credit_card_use_en",
        channel = Channel.CARD,
        instrumentType = InstrumentType.CREDIT_CARD,
        expectsMerchant = true,
    ),
    INSTAPAY_TRANSFER_AR(
        id = "instapay_transfer_ar",
        channel = Channel.INSTAPAY,
        instrumentType = InstrumentType.ACCOUNT,
        expectsMerchant = false,
    ),
    ;

    companion object {
        /**
         * Pseudo template id carried by auto-created bank profiles. It is never
         * a [SmsTemplate] entry: presence of this id in a bank's template list
         * means "no locked template; use [GenericRuleParser]".
         */
        const val GENERIC_TEMPLATE_ID: String = "generic_transaction"

        fun fromId(id: String): SmsTemplate? = entries.firstOrNull { it.id == id }
    }
}
