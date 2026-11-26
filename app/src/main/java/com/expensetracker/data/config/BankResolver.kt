package com.expensetracker.data.config

import com.expensetracker.data.local.SeedData
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.domain.config.ResolvedBank
import com.expensetracker.domain.model.Bank
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves senders/banks using the database first, seeded from the asset.
 *
 * Priority:
 * 1. A DB sender binding to a bank whose id also exists in `banks.json` keeps
 *    the asset [com.expensetracker.domain.model.BankProfile]. This preserves
 *    the locked-template allow-list, timezone, and currency for CIB/HSBC.
 * 2. Any other DB bank is parsed with a synthesized generic profile.
 * 3. Without a DB row (for example an untouched test database or a raw row
 *    imported before seeding), the asset sender lookup is still honored.
 */
@Singleton
class BankResolver @Inject constructor(
    private val bankRepository: BankRepository,
    private val bankConfigRepository: BankConfigRepository,
) {

    suspend fun resolveBySender(sender: String): ResolvedBank? {
        val directory = bankConfigRepository.directory()
        val bank = bankRepository.findBySender(sender)
        if (bank != null) return resolveBank(bank, sender)

        // Seeded CIB/HSBC may not exist in a test/legacy database; the asset is
        // still authoritative for those sender ids.
        val assetBank = directory.bankForSender(sender) ?: return null
        return ResolvedBank.fromAsset(assetBank)
    }

    suspend fun resolveById(
        bankId: String?,
        sender: String,
    ): ResolvedBank? {
        if (!bankId.isNullOrBlank()) {
            val bank = bankRepository.findByIdIgnoreCase(bankId)
            if (bank != null) return resolveBank(bank, sender)

            val assetBank = bankConfigRepository.directory().bankById(bankId)
            if (assetBank != null) return ResolvedBank.fromAsset(assetBank)
        }
        return resolveBySender(sender)
    }

    private suspend fun resolveBank(bank: Bank, sender: String): ResolvedBank {
        val assetBank = bankConfigRepository.directory().bankById(bank.id)
        return if (assetBank != null) {
            ResolvedBank(
                id = assetBank.id,
                displayName = bank.name,
                parseProfile = assetBank,
                autoCreated = false,
            )
        } else {
            // Keep the raw sender exactly as configured on the bank, even when
            // the lookup used different case or whitespace.
            val configuredSenders = bankRepository.sendersFor(bank.id)
            val normalized = SeedData.normalizeSender(sender)
            val configuredSender = configuredSenders
                .firstOrNull { it.normalizedSender == normalized }
                ?.sender
                ?: configuredSenders.firstOrNull()?.sender
                ?: sender.trim()
            ResolvedBank.fromAutoCreated(bank, configuredSender)
        }
    }
}
