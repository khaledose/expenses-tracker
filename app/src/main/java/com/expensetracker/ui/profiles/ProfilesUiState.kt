package com.expensetracker.ui.profiles

import com.expensetracker.data.repository.ProfileRules
import com.expensetracker.domain.billing.BillingAnchor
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

/**
 * Which surface inside the Profiles destination is showing. List → Detail →
 * editor is a stack of at most three levels; editors are full-screen pages, not
 * dialogs, so the route is owned here and answers system Back.
 */
sealed interface ProfilesRoute {
    data object List : ProfilesRoute

    data class Detail(val groupId: String) : ProfilesRoute

    data class ProfileEditor(val groupId: String?) : ProfilesRoute

    data class WalletEditor(val groupId: String, val profileId: String?) : ProfilesRoute
}

/** One wallet row under a profile group. */
data class WalletRowDisplay(
    val profile: Profile,
    val detail: String,
    val billing: String?,
    val overrideSender: String?,
    val transactionCount: Int,
) {
    val testTag: String get() = "wallet_row_${profile.id}"

    val hasOverride: Boolean get() = overrideSender != null

    val transactionCountLabel: String
        get() = ProfilesText.transactionCountLabel(transactionCount)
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

    /** The single owner ID, or null. Legacy data may still hold several. */
    val sender: String? get() = senders.firstOrNull()

    val senderLabel: String get() = sender ?: ProfilesText.NO_SENDER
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
        usage: Map<String, Int> = emptyMap(),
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
                    .map { profile ->
                        walletRow(
                            profile = profile,
                            override = overridesByProfile[profile.id],
                            transactionCount = usage[profile.id] ?: 0,
                            today = today,
                        )
                    }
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
        transactionCount: Int,
        today: LocalDate,
    ): WalletRowDisplay = WalletRowDisplay(
        profile = profile,
        detail = buildWalletDetail(profile),
        billing = buildWalletBilling(profile, today),
        overrideSender = override?.sender,
        transactionCount = transactionCount,
    )

    /** `Type · •••• 1234`; Cash never shows a last-4. */
    fun buildWalletDetail(profile: Profile): String = buildList {
        add(profileTypeLabel(profile.type))
        if (profile.type != ProfileType.CASH) {
            profile.last4?.let { add(maskedLast4(it)) }
        }
    }.joinToString(" · ")

    /** The ongoing credit cycle in full dates, or null for non-credit wallets. */
    fun buildWalletBilling(
        profile: Profile,
        today: LocalDate = LocalDate.now(BillingCycleCalculator.BANK_ZONE),
    ): String? {
        if (profile.type != ProfileType.CREDIT) return null
        return profile.billingAnchor?.let { anchor ->
            BillingCycleCalculator.cycleFor(anchor, today)?.let { cycle ->
                BillingCycleText.walletLabel(cycle)
            }
        }
    }
}

/** Editable top-level profile form. Senders holds the complete desired list (0 or 1). */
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

    val title: String get() = if (isEditing) ProfilesText.EDIT_PROFILE else ProfilesText.ADD_PROFILE

    /** The one sender this profile owns, if any. */
    val sender: String? get() = senders.firstOrNull()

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
    val billingStartDay: String = "",
    val billingCycleDays: String = "",
    val nameError: String? = null,
    val last4Error: String? = null,
    val overrideError: String? = null,
    val billingStartDayError: String? = null,
    val billingCycleDaysError: String? = null,
    val generalError: String? = null,
) {
    val isEditing: Boolean get() = profileId != null

    val title: String get() = if (isEditing) ProfilesText.EDIT_WALLET else ProfilesText.ADD_WALLET

    val isCashGroup: Boolean get() = groupType == ProfileGroupType.CASH

    val allowedTypes: List<ProfileType> get() = ProfileRules.allowedWalletTypes(groupType)

    val supportsLast4: Boolean get() = !isCashGroup

    val supportsOverride: Boolean get() = ProfileRules.overrideAllowed(groupType)

    /** Credit is the only type with a billing cycle. */
    val showsBillingCycle: Boolean get() = type == ProfileType.CREDIT

    /** Parsed, validated anchor for the live preview; null while incomplete. */
    val billingAnchor: BillingAnchor?
        get() {
            val startDay = billingStartDay.toIntOrNull() ?: return null
            val cycleDays = billingCycleDays.toIntOrNull() ?: return null
            return BillingAnchor(startDay = startDay, cycleDays = cycleDays)
                .takeIf { it.isValid }
        }

    fun withErrorsCleared(): WalletFormState = copy(
        nameError = null,
        last4Error = null,
        overrideError = null,
        billingStartDayError = null,
        billingCycleDaysError = null,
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
    val title: String = ProfilesText.PICKER_TITLE,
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
    val route: ProfilesRoute = ProfilesRoute.List,
    val groups: List<ProfileGroupDisplay> = emptyList(),
    val profileGroups: List<ProfileGroup> = emptyList(),
    val profiles: List<Profile> = emptyList(),
    val overrides: List<ProfileSenderOverride> = emptyList(),
    val senders: List<BankSender> = emptyList(),
    val groupForm: ProfileGroupFormState? = null,
    val walletForm: WalletFormState? = null,
    val senderPicker: SenderPickerState? = null,
    val saving: Boolean = false,
    val loadError: String? = null,
) {
    /** The group currently shown on the detail surface, if any. */
    fun selectedGroup(): ProfileGroupDisplay? {
        val groupId = when (val current = route) {
            is ProfilesRoute.Detail -> current.groupId
            is ProfilesRoute.ProfileEditor -> current.groupId
            is ProfilesRoute.WalletEditor -> current.groupId
            ProfilesRoute.List -> null
        } ?: return null
        return groups.firstOrNull { it.group.id == groupId }
    }
}
