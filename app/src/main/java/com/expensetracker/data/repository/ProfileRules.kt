package com.expensetracker.data.repository

import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType

/**
 * Wallet-type rules shared by the management service and the Profiles editor.
 *
 * - A Cash group only holds Cash wallets.
 * - A bank group holds cards/accounts.
 * - A mobile-wallet or other group holds wallets and prepaid instruments.
 * - UNSPECIFIED is always allowed so an unknown auto-created instrument can be
 *   corrected later without changing groups.
 */
object ProfileRules {

    fun allowedWalletTypes(groupType: ProfileGroupType): List<ProfileType> =
        when (groupType) {
            ProfileGroupType.CASH -> listOf(ProfileType.CASH)
            ProfileGroupType.BANK -> listOf(
                ProfileType.DEBIT,
                ProfileType.CREDIT,
                ProfileType.PREPAID,
                ProfileType.UNSPECIFIED,
            )

            ProfileGroupType.MOBILE_WALLET,
            ProfileGroupType.OTHER,
            -> listOf(
                ProfileType.WALLET,
                ProfileType.UNSPECIFIED,
                ProfileType.PREPAID,
            )
        }

    fun isWalletTypeAllowed(groupType: ProfileGroupType, type: ProfileType): Boolean =
        type in allowedWalletTypes(groupType)

    fun defaultWalletType(groupType: ProfileGroupType): ProfileType =
        when (groupType) {
            ProfileGroupType.CASH -> ProfileType.CASH
            ProfileGroupType.BANK -> ProfileType.DEBIT
            ProfileGroupType.MOBILE_WALLET,
            ProfileGroupType.OTHER,
            -> ProfileType.WALLET
        }

    /** Cash has no SMS sender, so a Cash wallet cannot own an override. */
    fun overrideAllowed(groupType: ProfileGroupType): Boolean =
        groupType != ProfileGroupType.CASH
}
