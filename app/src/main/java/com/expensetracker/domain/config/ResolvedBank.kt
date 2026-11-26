package com.expensetracker.domain.config

import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.BankProfile
import com.expensetracker.domain.parse.SmsTemplate

/**
 * A sender resolved to a bank plus the parse identity used by the pipeline.
 *
 * Seeded banks (CIB/HSBC) keep their asset [BankProfile] so templates,
 * timezone, default currency, and the template allow-list are exactly what the
 * locked fixtures expect. Auto-created banks synthesize a profile with
 * Africa/Cairo, EGP, and the [SmsTemplate.GENERIC_TEMPLATE_ID] marker.
 */
data class ResolvedBank(
    val id: String,
    val displayName: String,
    val parseProfile: BankProfile,
    val autoCreated: Boolean,
) {
    companion object {
        const val AUTO_TIMEZONE: String = "Africa/Cairo"
        const val AUTO_COUNTRY: String = "EG"
        const val AUTO_CURRENCY: String = "EGP"

        fun fromAsset(profile: BankProfile): ResolvedBank = ResolvedBank(
            id = profile.id,
            displayName = profile.displayName,
            parseProfile = profile,
            autoCreated = false,
        )

        fun fromAutoCreated(bank: Bank, sender: String): ResolvedBank = ResolvedBank(
            id = bank.id,
            displayName = bank.name,
            parseProfile = BankProfile(
                id = bank.id,
                displayName = bank.name,
                country = AUTO_COUNTRY,
                timezone = AUTO_TIMEZONE,
                defaultCurrency = AUTO_CURRENCY,
                senders = listOf(sender.trim()),
                templates = listOf(SmsTemplate.GENERIC_TEMPLATE_ID),
            ),
            autoCreated = true,
        )
    }
}
