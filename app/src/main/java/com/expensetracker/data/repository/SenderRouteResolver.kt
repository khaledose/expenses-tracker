package com.expensetracker.data.repository

import com.expensetracker.data.local.BankDao
import com.expensetracker.data.local.ProfileDao
import com.expensetracker.data.local.ProfileGroupDao
import com.expensetracker.data.local.ProfileSenderOverrideDao
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toDomain
import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroup

/** Which table decided the route. */
enum class SenderRouteSource {
    /** A wallet override exists and wins over everything else. */
    WALLET_OVERRIDE,

    /** A global `bank_senders` row matched; the bank decides the group. */
    GROUP_SENDER,

    /** No local binding; ingestion may auto-create or leave Unassigned. */
    UNKNOWN,
}

/**
 * Read-only sender route. [forcedProfile] is set only for a wallet override;
 * [group] is the group a bank sender resolves to. T03 uses this to pick the
 * wallet, apply last-4 rules, and honour the auto-create toggle.
 */
data class SenderRoute(
    val normalizedSender: String,
    val source: SenderRouteSource,
    val bank: Bank? = null,
    val group: ProfileGroup? = null,
    val forcedProfile: Profile? = null,
) {
    val isKnown: Boolean get() = source != SenderRouteSource.UNKNOWN
}

/**
 * Single normalization + lookup seam for ingestion. Order is fixed:
 *
 * 1. `profile_sender_overrides` (forced wallet),
 * 2. `bank_senders` -> bank -> the bank's profile group,
 * 3. unknown.
 *
 * A stale override (profile or group tombstoned) falls through to the global
 * lookup instead of failing closed, so a deleted wallet cannot swallow a
 * sender that a group still owns. This class performs no writes.
 */
class SenderRouteResolver(
    private val bankDao: BankDao,
    private val profileDao: ProfileDao,
    private val profileGroupDao: ProfileGroupDao,
    private val overrideDao: ProfileSenderOverrideDao,
) {

    suspend fun resolve(sender: String): SenderRoute {
        val normalized = SeedData.normalizeSender(sender)
        if (normalized.isEmpty()) {
            return SenderRoute(normalizedSender = normalized, source = SenderRouteSource.UNKNOWN)
        }

        val override = overrideDao.findByNormalizedSender(normalized)
        if (override != null) {
            val profile = profileDao.findActive(override.profileId)
            if (profile != null) {
                val group = profileGroupDao.findActive(profile.groupId)
                val bank = bankOf(profile.groupId, profile.bankId)
                return SenderRoute(
                    normalizedSender = normalized,
                    source = SenderRouteSource.WALLET_OVERRIDE,
                    bank = bank,
                    group = group?.toDomain(),
                    forcedProfile = profile.toDomain(),
                )
            }
        }

        val bank = bankDao.findByNormalizedSender(normalized)
        if (bank != null) {
            val group = profileGroupDao.findActiveByBankId(bank.id)
            return SenderRoute(
                normalizedSender = normalized,
                source = SenderRouteSource.GROUP_SENDER,
                bank = bank.toDomain(),
                group = group?.toDomain(),
            )
        }

        return SenderRoute(normalizedSender = normalized, source = SenderRouteSource.UNKNOWN)
    }

    private suspend fun bankOf(groupId: String, profileBankId: String?): Bank? {
        profileBankId?.let { id ->
            bankDao.findByIdIgnoreCase(id)?.let { return it.toDomain() }
        }
        val group = profileGroupDao.findActive(groupId) ?: return null
        return group.bankId?.let { bankDao.findByIdIgnoreCase(it) }?.toDomain()
    }
}
