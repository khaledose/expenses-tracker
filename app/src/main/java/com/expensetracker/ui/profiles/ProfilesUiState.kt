package com.expensetracker.ui.profiles

import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.components.maskedLast4
import com.expensetracker.ui.components.profileTypeLabel
import java.time.Instant

/** A bank header row: name, sender IDs, profile count, and setup badges. */
data class BankRowDisplay(
    val bank: Bank,
    val senders: List<String>,
    val profileCount: Int,
) {
    val testTag: String get() = "bank_row_${bank.id}"
}

/** One flat profile row. [detail] already contains the masked last4. */
data class ProfileRowDisplay(
    val profile: Profile,
    val detail: String,
) {
    val testTag: String get() = "profile_row_${profile.id}"
}

/** A section header plus its rows. Cash and "No bank" groups have no bank row. */
data class ProfileGroupDisplay(
    val key: String,
    val title: String,
    val bank: BankRowDisplay? = null,
    val rows: List<ProfileRowDisplay> = emptyList(),
)

/**
 * Pure grouping for the Banks & profiles list.
 *
 * Order is Cash, every bank (including banks without profiles so their sender
 * IDs stay editable), then profiles that have no live bank. Unassigned is not a
 * profile and is rendered separately as a summary row.
 */
object ProfileRows {

    fun build(
        banks: List<Bank>,
        profiles: List<Profile>,
        senders: List<BankSender>,
    ): List<ProfileGroupDisplay> {
        val sendersByBank = senders.groupBy { it.bankId }
        val liveBankIds = banks.map { it.id }.toSet()
        val nonCash = profiles.filter { it.type != ProfileType.CASH }

        return buildList {
            val cash = profiles.filter { it.type == ProfileType.CASH }
            if (cash.isNotEmpty()) {
                add(
                    ProfileGroupDisplay(
                        key = "cash",
                        title = "Cash",
                        rows = cash.sortedBy { it.name.lowercase() }
                            .map { profileRow(it) },
                    ),
                )
            }

            banks.sortedBy { it.name.lowercase() }.forEach { bank ->
                val rows = nonCash
                    .filter { it.bankId == bank.id }
                    .sortedBy { it.name.lowercase() }
                    .map { profileRow(it) }
                add(
                    ProfileGroupDisplay(
                        key = "bank_${bank.id}",
                        title = bank.name,
                        bank = BankRowDisplay(
                            bank = bank,
                            senders = sendersByBank[bank.id]
                                .orEmpty()
                                .map { it.sender }
                                .sorted(),
                            profileCount = rows.size,
                        ),
                        rows = rows,
                    ),
                )
            }

            val orphaned = nonCash
                .filter { it.bankId == null || it.bankId !in liveBankIds }
                .sortedBy { it.name.lowercase() }
                .map { profileRow(it) }
            if (orphaned.isNotEmpty()) {
                add(
                    ProfileGroupDisplay(
                        key = "no_bank",
                        title = "No bank",
                        rows = orphaned,
                    ),
                )
            }
        }
    }

    private fun profileRow(profile: Profile): ProfileRowDisplay = ProfileRowDisplay(
        profile = profile,
        detail = buildProfileDetail(profile),
    )

    fun buildProfileDetail(profile: Profile): String = if (profile.type == ProfileType.CASH) {
        ProfilesText.CASH_SUPPORT
    } else {
        buildList {
            add(profileTypeLabel(profile.type))
            profile.last4?.let { add(maskedLast4(it)) }
            if (profile.type == ProfileType.CREDIT) {
                val closing = profile.closingDay
                val due = profile.dueDay
                if (closing != null && due != null) {
                    add("Closes $closing · due $due")
                }
            }
        }.joinToString(" · ")
    }
}

/** Editable profile form; every problem is rendered inline under its field. */
data class ProfileFormState(
    val profileId: String? = null,
    val isCash: Boolean = false,
    val type: ProfileType = ProfileType.DEBIT,
    val name: String = "",
    val bankId: String? = null,
    val last4: String = "",
    val closingDay: String = "",
    val dueDay: String = "",
    val nameError: String? = null,
    val last4Error: String? = null,
    val closingDayError: String? = null,
    val dueDayError: String? = null,
    val generalError: String? = null,
) {
    val isEditing: Boolean get() = profileId != null

    val title: String get() = if (isEditing) "Edit profile" else "Add profile"

    fun withErrorsCleared(): ProfileFormState = copy(
        nameError = null,
        last4Error = null,
        closingDayError = null,
        dueDayError = null,
        generalError = null,
    )
}

/** Editable bank form; senders are the complete desired list. */
data class BankFormState(
    val bankId: String,
    val name: String,
    val senders: List<String> = emptyList(),
    val senderInput: String = "",
    val profileCount: Int = 0,
    val autoCreated: Boolean = false,
    val needsSetup: Boolean = false,
    val nameError: String? = null,
    val senderError: String? = null,
    val generalError: String? = null,
) {
    fun withErrorsCleared(): BankFormState = copy(
        nameError = null,
        senderError = null,
        generalError = null,
    )
}

/**
 * One inbox channel offered by the bank editor. Rows that are already on this
 * bank or owned by another bank are visible but not selectable, so the picker
 * cannot create a sender-uniqueness error the service would reject later.
 */
data class SenderChannelOption(
    val address: String,
    val normalizedAddress: String,
    val messageCount: Int,
    val lastReceivedAt: Instant,
    val alreadyOnThisBank: Boolean = false,
    val ownedByBankName: String? = null,
) {
    val selectable: Boolean get() = !alreadyOnThisBank && ownedByBankName == null
}

/** Inbox channel picker state; null means the picker is closed. */
data class SenderPickerState(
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

/** Whole-screen state for the Banks & profiles destination. */
data class ProfilesUiState(
    val loading: Boolean = true,
    val groups: List<ProfileGroupDisplay> = emptyList(),
    val banks: List<Bank> = emptyList(),
    val profiles: List<Profile> = emptyList(),
    val senders: List<BankSender> = emptyList(),
    val unassignedCount: Int = 0,
    val profileForm: ProfileFormState? = null,
    val bankForm: BankFormState? = null,
    val senderPicker: SenderPickerState? = null,
    val saving: Boolean = false,
    val loadError: String? = null,
)
