package com.expensetracker.ui.profiles

import com.expensetracker.data.local.SeedData
import com.expensetracker.data.repository.ProfileRules
import com.expensetracker.domain.billing.BillingCycleCalculator
import com.expensetracker.domain.billing.BillingCycleText
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileSenderOverride
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.components.maskedLast4
import com.expensetracker.ui.components.profileTypeLabel
import java.time.Instant
import java.time.LocalDate

/** One wallet row under a profile group. */
data class WalletRowDisplay(
    val profile: Profile,
    val detail: String,
    val overrideSender: String?,
) {
    val testTag: String get() = "wallet_row_${profile.id}"

    val hasOverride: Boolean get() = overrideSender != null

    val isProtectedCash: Boolean
        get() = profile.type == ProfileType.CASH && profile.id == SeedData.CASH_PROFILE_ID
}

/**
 * A top-level profile and its wallets. Cash is first, then banks, mobile
 * wallets, and other accounts; each type is alphabetical.
 */
data class ProfileGroupDisplay(
    val group: ProfileGroup,
    val senders: List<String>,
    val wallets: List<WalletRowDisplay>,
) {
    val testTag: String get() = "profile_group_row_${group.id}"

    val walletCount: Int get() = wallets.size

    val typeLabel: String get() = ProfilesText.profileGroupTypeLabel(group.type)
}

/** Pure ordering/grouping for the Profiles list. */
object ProfileGroups {

    private val TYPE_ORDER = listOf(
        ProfileGroupType.CASH,
        ProfileGroupType.BANK,
        ProfileGroupType.MOBILE_WALLET,
        ProfileGroupType.OTHER,
    )

    fun build(
        groups: List<ProfileGroup>,
        profiles: List<Profile>,
        senders: List<BankSender>,
        overrides: List<ProfileSenderOverride>,
        today: LocalDate = LocalDate.now(BillingCycleCalculator.BANK_ZONE),
    ): List<ProfileGroupDisplay> {
        val sendersByBank = senders.groupBy { it.bankId }
        val overridesByProfile = overrides.associateBy { it.profileId }
        val walletsByGroup = profiles.groupBy { it.groupId }

        return groups
            .sortedWith(
                compareBy<ProfileGroup>(
                    { TYPE_ORDER.indexOf(it.type).takeIf { index -> index >= 0 } ?: TYPE_ORDER.size },
                    { it.name.lowercase() },
                    { it.id },
                ),
            )
            .map { group ->
                val wallets = walletsByGroup[group.id]
                    .orEmpty()
                    .sortedBy { it.name.lowercase() }
                    .map { profile -> walletRow(profile, overridesByProfile[profile.id], today) }
                ProfileGroupDisplay(
                    group = group,
                    senders = group.bankId
                        ?.let { bankId -> sendersByBank[bankId] }
                        .orEmpty()
                        .map { it.sender }
                        .sorted(),
                    wallets = wallets,
                )
            }
    }

    private fun walletRow(
        profile: Profile,
        override: ProfileSenderOverride?,
        today: LocalDate,
    ): WalletRowDisplay = WalletRowDisplay(
        profile = profile,
        detail = buildWalletDetail(profile, today),
        overrideSender = override?.sender,
    )

    fun buildWalletDetail(
        profile: Profile,
        today: LocalDate = LocalDate.now(BillingCycleCalculator.BANK_ZONE),
    ): String = buildList {
        add(profileTypeLabel(profile.type))
        profile.last4?.let { add(maskedLast4(it)) }
        if (profile.type == ProfileType.CREDIT) {
            profile.billingAnchor?.let { anchor ->
                BillingCycleCalculator.cycleFor(anchor, today)?.let { cycle ->
                    add(BillingCycleText.walletLabel(cycle))
                }
            }
        }
    }.joinToString(" · ")
}

/** Editable top-level profile form. Senders are the complete desired list. */
data class ProfileGroupFormState(
    val groupId: String? = null,
    val type: ProfileGroupType = ProfileGroupType.BANK,
    val name: String = "",
    val senders: List<String> = emptyList(),
    val senderInput: String = "",
    val isCash: Boolean = false,
    val walletCount: Int = 0,
    val autoCreated: Boolean = false,
    val needsSetup: Boolean = false,
    val nameError: String? = null,
    val senderError: String? = null,
    val generalError: String? = null,
) {
    val isEditing: Boolean get() = groupId != null

    val title: String get() = if (isEditing) "Edit profile" else "Add profile"

    fun withErrorsCleared(): ProfileGroupFormState = copy(
        nameError = null,
        senderError = null,
        generalError = null,
    )
}

/** Editable wallet form. Type options are filtered by the parent group. */
data class WalletFormState(
    val profileId: String? = null,
    val groupId: String,
    val groupType: ProfileGroupType,
    val groupName: String,
    val type: ProfileType,
    val name: String = "",
    val last4: String = "",
    val overrideSender: String? = null,
    val overrideInput: String = "",
    val closingDate: LocalDate? = null,
    val dueDate: LocalDate? = null,
    val nameError: String? = null,
    val last4Error: String? = null,
    val overrideError: String? = null,
    val closingDateError: String? = null,
    val dueDateError: String? = null,
    val generalError: String? = null,
) {
    val isEditing: Boolean get() = profileId != null

    val title: String get() = if (isEditing) "Edit wallet" else "Add wallet"

    val isCashGroup: Boolean get() = groupType == ProfileGroupType.CASH

    val allowedTypes: List<ProfileType> get() = ProfileRules.allowedWalletTypes(groupType)

    val supportsLast4: Boolean get() = !isCashGroup

    val supportsOverride: Boolean get() = ProfileRules.overrideAllowed(groupType)

    val supportsCreditDays: Boolean get() = type == ProfileType.CREDIT

    val isProtectedCash: Boolean
        get() = type == ProfileType.CASH && profileId == SeedData.CASH_PROFILE_ID

    fun withErrorsCleared(): WalletFormState = copy(
        nameError = null,
        last4Error = null,
        overrideError = null,
        closingDateError = null,
        dueDateError = null,
        generalError = null,
    )
}

/**
 * One inbox channel offered by the sender picker. Rows already on this profile,
 * used as an override, or owned elsewhere are visible but not selectable, so
 * the picker cannot create a uniqueness error the service would reject later.
 */
data class SenderChannelOption(
    val address: String,
    val normalizedAddress: String,
    val messageCount: Int,
    val lastReceivedAt: Instant,
    val alreadyAdded: Boolean = false,
    val ownedByName: String? = null,
) {
    val selectable: Boolean get() = !alreadyAdded && ownedByName == null
}

/** Inbox channel picker state; null means the picker is closed. */
data class SenderPickerState(
    val singleSelect: Boolean = false,
    val loading: Boolean = false,
    val channels: List<SenderChannelOption> = emptyList(),
    val query: String = "",
    val selected: Set<String> = emptySet(),
    val needsPermission: Boolean = false,
    val permissionDenied: Boolean = false,
    val error: String? = null,
    val truncated: Boolean = false,
) {
    val visibleChannels: List<SenderChannelOption>
        get() = filterSenderChannels(channels, query)

    val selectedCount: Int
        get() = channels.count { it.normalizedAddress in selected && it.selectable }
}

/** Case-insensitive sender search used by the picker and its tests. */
fun filterSenderChannels(
    channels: List<SenderChannelOption>,
    query: String,
): List<SenderChannelOption> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return channels
    return channels.filter { channel ->
        channel.address.contains(trimmed, ignoreCase = true)
    }
}

/** Whole-screen state for the Profiles destination. */
data class ProfilesUiState(
    val loading: Boolean = true,
    val groups: List<ProfileGroupDisplay> = emptyList(),
    val profileGroups: List<ProfileGroup> = emptyList(),
    val profiles: List<Profile> = emptyList(),
    val overrides: List<ProfileSenderOverride> = emptyList(),
    val senders: List<BankSender> = emptyList(),
    val unassignedCount: Int = 0,
    val groupForm: ProfileGroupFormState? = null,
    val walletForm: WalletFormState? = null,
    val senderPicker: SenderPickerState? = null,
    val saving: Boolean = false,
    val loadError: String? = null,
)
