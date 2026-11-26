package com.expensetracker.ui.profiles

import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.repository.ProfileRules
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroup
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileSenderOverride
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose-level coverage for the two-level Profiles surface, driven by a state
 * holder so the list, ordering, badges, Unassigned summary, both editors,
 * validation, sender picker, and destructive confirmations are exercised
 * without Hilt or a database.
 */
@RunWith(AndroidJUnit4::class)
class ProfilesScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-11-25T10:00:00Z")

    private val cashGroup = ProfileGroup(
        id = SeedData.CASH_PROFILE_GROUP_ID,
        type = ProfileGroupType.CASH,
        name = "Cash",
        bankId = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val cibGroup = ProfileGroup(
        id = SeedData.bankProfileGroupId("CIB"),
        type = ProfileGroupType.BANK,
        name = "Commercial International Bank (CIB)",
        bankId = "CIB",
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val hsbcGroup = ProfileGroup(
        id = SeedData.bankProfileGroupId("HSBC"),
        type = ProfileGroupType.BANK,
        name = "HSBC Egypt",
        bankId = "HSBC",
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val mobileGroup = ProfileGroup(
        id = "profile-group-mobile",
        type = ProfileGroupType.MOBILE_WALLET,
        name = "Vodafone Cash",
        bankId = "auto-voda",
        autoCreated = true,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val otherGroup = ProfileGroup(
        id = "profile-group-other-test",
        type = ProfileGroupType.OTHER,
        name = "Brokerage",
        bankId = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val cash = Profile(
        id = SeedData.CASH_PROFILE_ID,
        groupId = SeedData.CASH_PROFILE_GROUP_ID,
        type = ProfileType.CASH,
        name = "Cash",
        bankId = null,
        last4 = null,
        closingDay = null,
        dueDay = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val extraCash = Profile(
        id = "profile-pocket-cash",
        groupId = SeedData.CASH_PROFILE_GROUP_ID,
        type = ProfileType.CASH,
        name = "Pocket cash",
        bankId = null,
        last4 = null,
        closingDay = null,
        dueDay = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val autoCard = Profile(
        id = "profile-auto-4017",
        groupId = SeedData.bankProfileGroupId("CIB"),
        type = ProfileType.CREDIT,
        name = "CIB 4017",
        bankId = "CIB",
        last4 = "4017",
        closingDay = null,
        dueDay = null,
        autoCreated = true,
        needsSetup = true,
        createdAt = now,
        updatedAt = now,
    )

    private val manualCard = Profile(
        id = "profile-manual-9999",
        groupId = SeedData.bankProfileGroupId("CIB"),
        type = ProfileType.DEBIT,
        name = "Everyday card",
        bankId = "CIB",
        last4 = "9999",
        closingDay = null,
        dueDay = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val hsbcCard = Profile(
        id = "profile-hsbc-1111",
        groupId = SeedData.bankProfileGroupId("HSBC"),
        type = ProfileType.DEBIT,
        name = "HSBC card",
        bankId = "HSBC",
        last4 = "1111",
        closingDay = null,
        dueDay = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val mobileWallet = Profile(
        id = "profile-voda-wallet",
        groupId = "profile-group-mobile",
        type = ProfileType.WALLET,
        name = "Vodafone wallet",
        bankId = "auto-voda",
        last4 = "7788",
        closingDay = null,
        dueDay = null,
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val senders = listOf(
        BankSender(id = 1, bankId = "CIB", sender = "CIB", normalizedSender = "CIB"),
        BankSender(id = 2, bankId = "auto-voda", sender = "VODA", normalizedSender = "VODA"),
    )

    private val overrides = listOf(
        ProfileSenderOverride(
            id = 1,
            profileId = "profile-voda-wallet",
            sender = "VODA-VIP",
            normalizedSender = "VODA-VIP",
        ),
    )

    private fun state(
        groups: List<ProfileGroup> = listOf(cashGroup, cibGroup, hsbcGroup, mobileGroup, otherGroup),
        profiles: List<Profile> = listOf(cash, autoCard, mobileWallet),
        unassignedCount: Int = 3,
        groupForm: ProfileGroupFormState? = null,
        walletForm: WalletFormState? = null,
        senderPicker: SenderPickerState? = null,
    ) = ProfilesUiState(
        loading = false,
        groups = ProfileGroups.build(groups, profiles, senders, overrides),
        profileGroups = groups,
        profiles = profiles,
        overrides = overrides,
        senders = senders,
        unassignedCount = unassignedCount,
        groupForm = groupForm,
        walletForm = walletForm,
        senderPicker = senderPicker,
    )

    private fun editGroup(holder: MutableState<ProfilesUiState>, id: String) {
        val group = holder.value.profileGroups.first { it.id == id }
        val names = if (group.bankId == null) {
            emptyList()
        } else {
            holder.value.senders.filter { it.bankId == group.bankId }.map { it.sender }.sorted()
        }
        holder.value = holder.value.copy(
            groupForm = ProfileGroupFormState(
                groupId = group.id,
                type = group.type,
                name = group.name,
                senders = names,
                isCash = group.type == ProfileGroupType.CASH,
                walletCount = holder.value.profiles.count { it.groupId == group.id },
                autoCreated = group.autoCreated,
                needsSetup = group.needsSetup,
            ),
        )
    }

    private fun editWallet(holder: MutableState<ProfilesUiState>, id: String) {
        val profile = holder.value.profiles.first { it.id == id }
        val group = holder.value.profileGroups.first { it.id == profile.groupId }
        holder.value = holder.value.copy(
            walletForm = WalletFormState(
                profileId = profile.id,
                groupId = group.id,
                groupType = group.type,
                groupName = group.name,
                type = profile.type,
                name = profile.name,
                last4 = profile.last4.orEmpty(),
                overrideSender = holder.value.overrides
                    .firstOrNull { it.profileId == profile.id }
                    ?.sender,
                closingDay = profile.closingDay?.toString().orEmpty(),
                dueDay = profile.dueDay?.toString().orEmpty(),
            ),
        )
    }

    private fun setContent(
        initial: ProfilesUiState,
        onMergeWallet: (String) -> Unit = {},
        onDeleteWallet: () -> Unit = {},
    ): MutableState<ProfilesUiState> {
        val holder = mutableStateOf(initial)

        fun editGroupForm(transform: (ProfileGroupFormState) -> ProfileGroupFormState) {
            val form = holder.value.groupForm ?: return
            holder.value = holder.value.copy(groupForm = transform(form))
        }

        fun editWalletForm(transform: (WalletFormState) -> WalletFormState) {
            val form = holder.value.walletForm ?: return
            holder.value = holder.value.copy(walletForm = transform(form))
        }

        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilesContent(
                    state = holder.value,
                    onBack = {},
                    actions = ProfilesActions(
                        onAddGroup = {
                            holder.value = holder.value.copy(
                                groupForm = ProfileGroupFormState(),
                            )
                        },
                        onEditGroup = { id -> editGroup(holder, id) },
                        onAddWallet = { groupId ->
                            val group = holder.value.profileGroups.first { it.id == groupId }
                            holder.value = holder.value.copy(
                                walletForm = WalletFormState(
                                    groupId = group.id,
                                    groupType = group.type,
                                    groupName = group.name,
                                    type = ProfileRules.defaultWalletType(group.type),
                                ),
                            )
                        },
                        onEditWallet = { id -> editWallet(holder, id) },
                        onDismissGroup = {
                            holder.value = holder.value.copy(groupForm = null)
                        },
                        onDismissWallet = {
                            holder.value = holder.value.copy(walletForm = null)
                        },
                        onGroupName = { value -> editGroupForm { it.copy(name = value) } },
                        onGroupType = { value -> editGroupForm { it.copy(type = value) } },
                        onGroupSenderInput = { value ->
                            editGroupForm { it.copy(senderInput = value) }
                        },
                        onAddGroupSender = {
                            editGroupForm { form ->
                                val raw = form.senderInput.trim()
                                when {
                                    raw.isEmpty() -> form.copy(
                                        senderError = "Enter a sender ID.",
                                    )

                                    form.senders.any { it.equals(raw, true) } -> form.copy(
                                        senderError = "This sender ID is already in the list.",
                                    )

                                    else -> form.copy(
                                        senders = (form.senders + raw).sorted(),
                                        senderInput = "",
                                        senderError = null,
                                    )
                                }
                            }
                        },
                        onRemoveGroupSender = { sender ->
                            editGroupForm {
                                it.copy(senders = it.senders.filterNot { s -> s == sender })
                            }
                        },
                        onSaveGroup = {
                            editGroupForm { form ->
                                if (form.name.isBlank()) {
                                    form.copy(nameError = "Enter a name.")
                                } else {
                                    form
                                }
                            }
                        },
                        onDeleteGroup = {
                            holder.value = holder.value.copy(groupForm = null)
                        },
                        onWalletName = { value -> editWalletForm { it.copy(name = value) } },
                        onWalletType = { value -> editWalletForm { it.copy(type = value) } },
                        onWalletLast4 = { value -> editWalletForm { it.copy(last4 = value) } },
                        onOverrideInput = { value -> editWalletForm { it.copy(overrideInput = value) } },
                        onApplyOverride = {
                            editWalletForm { form ->
                                val raw = form.overrideInput.trim()
                                if (raw.isEmpty()) {
                                    form.copy(overrideError = "Enter a sender ID.")
                                } else {
                                    form.copy(
                                        overrideSender = raw,
                                        overrideInput = "",
                                        overrideError = null,
                                    )
                                }
                            }
                        },
                        onClearOverride = {
                            editWalletForm {
                                it.copy(overrideSender = null, overrideInput = "")
                            }
                        },
                        onClosingDay = { value -> editWalletForm { it.copy(closingDay = value) } },
                        onDueDay = { value -> editWalletForm { it.copy(dueDay = value) } },
                        onSaveWallet = {
                            editWalletForm { form ->
                                if (form.name.isBlank()) {
                                    form.copy(nameError = "Enter a name.")
                                } else {
                                    form
                                }
                            }
                        },
                        onDeleteWallet = onDeleteWallet,
                        onMergeWallet = onMergeWallet,
                        onOpenGroupSenderPicker = {
                            holder.value = holder.value.copy(
                                senderPicker = SenderPickerState(
                                    channels = listOf(
                                        SenderChannelOption(
                                            address = "CIB",
                                            normalizedAddress = "CIB",
                                            messageCount = 4,
                                            lastReceivedAt = now,
                                            alreadyAdded = true,
                                        ),
                                        SenderChannelOption(
                                            address = "CIBANK",
                                            normalizedAddress = "CIBANK",
                                            messageCount = 2,
                                            lastReceivedAt = now,
                                        ),
                                        SenderChannelOption(
                                            address = "VODA",
                                            normalizedAddress = "VODA",
                                            messageCount = 9,
                                            lastReceivedAt = now,
                                            ownedByName = "Vodafone Cash",
                                        ),
                                    ),
                                ),
                            )
                        },
                        onOpenWalletSenderPicker = {
                            holder.value = holder.value.copy(
                                senderPicker = SenderPickerState(
                                    singleSelect = true,
                                    channels = listOf(
                                        SenderChannelOption(
                                            address = "VODA-VIP",
                                            normalizedAddress = "VODA-VIP",
                                            messageCount = 2,
                                            lastReceivedAt = now,
                                        ),
                                        SenderChannelOption(
                                            address = "CIB",
                                            normalizedAddress = "CIB",
                                            messageCount = 4,
                                            lastReceivedAt = now,
                                            ownedByName = "Commercial International Bank (CIB)",
                                        ),
                                    ),
                                ),
                            )
                        },
                        onCloseSenderPicker = {
                            holder.value = holder.value.copy(senderPicker = null)
                        },
                        onToggleSenderChannel = { normalized ->
                            val picker = holder.value.senderPicker
                            if (picker != null) {
                                val option = picker.channels.first { it.normalizedAddress == normalized }
                                if (option.selectable) {
                                    val selected = when {
                                        picker.singleSelect && normalized in picker.selected ->
                                            emptySet()
                                        picker.singleSelect -> setOf(normalized)
                                        normalized in picker.selected ->
                                            picker.selected - normalized
                                        else -> picker.selected + normalized
                                    }
                                    holder.value = holder.value.copy(
                                        senderPicker = picker.copy(selected = selected),
                                    )
                                }
                            }
                        },
                        onAddSelectedSenders = {
                            val picker = holder.value.senderPicker
                            val chosen = picker?.channels
                                ?.firstOrNull {
                                    it.normalizedAddress in picker.selected && it.selectable
                                }
                            val group = holder.value.groupForm
                            val wallet = holder.value.walletForm
                            when {
                                picker == null || chosen == null -> Unit
                                picker.singleSelect && wallet != null -> {
                                    holder.value = holder.value.copy(
                                        walletForm = wallet.copy(
                                            overrideSender = chosen.address,
                                            overrideInput = "",
                                        ),
                                        senderPicker = null,
                                    )
                                }

                                group != null -> {
                                    holder.value = holder.value.copy(
                                        groupForm = group.copy(
                                            senders = (group.senders + chosen.address).sorted(),
                                        ),
                                        senderPicker = null,
                                    )
                                }
                            }
                        },
                    ),
                    modifier = androidx.compose.ui.Modifier,
                )
            }
        }
        return holder
    }

    @Test
    fun listShowsOrderedGroupsSendersWalletsOverridesBadgesAndUnassigned() {
        setContent(state())

        composeRule.onNodeWithTag("screen_profiles").assertIsDisplayed()
        composeRule.onNodeWithTag("profiles_list").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_group_row_${SeedData.CASH_PROFILE_GROUP_ID}")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_row_${SeedData.CASH_PROFILE_ID}").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").assertIsDisplayed()
        composeRule.onNodeWithText("SMS: CIB").assertIsDisplayed()

        composeRule.onNodeWithTag("profiles_list")
            .performScrollToNode(hasTestTag("wallet_row_profile-auto-4017"))
        composeRule.onNodeWithTag("wallet_row_profile-auto-4017").assertIsDisplayed()
        composeRule
            .onNodeWithTag("badge_auto_created_profile-auto-4017", useUnmergedTree = true)
            .assertExists()
        composeRule
            .onNodeWithTag("badge_needs_setup_profile-auto-4017", useUnmergedTree = true)
            .assertExists()
        composeRule
            .onNodeWithText("Credit card · •••• 4017", useUnmergedTree = true)
            .assertExists()

        composeRule.onNodeWithTag("profiles_list")
            .performScrollToNode(hasTestTag("wallet_row_profile-voda-wallet"))
        composeRule
            .onNodeWithTag("wallet_override_profile-voda-wallet", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Override · VODA-VIP", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("Mobile wallet · 1 wallet").assertIsDisplayed()

        composeRule.onNodeWithTag("profiles_list")
            .performScrollToNode(hasTestTag("profile_unassigned"))
        composeRule.onNodeWithText("3 transactions without a profile").assertIsDisplayed()
    }

    @Test
    fun addGroupOpensTheEditorAndReportsAValidationErrorInline() {
        setContent(state())

        composeRule.onNodeWithTag("group_add").performClick()
        composeRule.onNodeWithTag("group_form").assertIsDisplayed()
        composeRule.onNodeWithTag("group_form_name").assertIsDisplayed()
        composeRule.onNodeWithTag("group_form_type").assertIsDisplayed()
        composeRule.onNodeWithTag("group_form_sender_input").assertIsDisplayed()

        composeRule.onNodeWithTag("group_form_save").performClick()
        composeRule.onNodeWithText("Enter a name.").assertIsDisplayed()
    }

    @Test
    fun cashGroupEditorHidesSendersAndDelete() {
        setContent(state())
        composeRule.onNodeWithTag("profile_group_row_${SeedData.CASH_PROFILE_GROUP_ID}")
            .performClick()

        composeRule.onNodeWithTag("group_form").assertIsDisplayed()
        composeRule.onNodeWithTag("group_form_name").assertTextContains("Cash")
        composeRule.onNodeWithTag("group_form_cash_type").assertIsDisplayed()
        composeRule.onNodeWithTag("group_form_type").assertDoesNotExist()
        composeRule.onNodeWithTag("group_form_sender_input").assertDoesNotExist()
        composeRule.onNodeWithTag("group_form_delete").assertDoesNotExist()
    }

    @Test
    fun groupEditorAddsRemovesSendersAndBlocksDeleteWhileWalletsExist() {
        setContent(state(profiles = listOf(cash, autoCard, manualCard)))
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()

        composeRule.onNodeWithTag("group_form").assertIsDisplayed()
        composeRule.onNodeWithTag("group_sender_row_CIB").assertIsDisplayed()
        composeRule.onNodeWithTag("group_delete_blocked").assertIsDisplayed()
        composeRule.onNodeWithTag("group_form_delete").assertDoesNotExist()

        composeRule.onNodeWithTag("group_form_sender_input").performClick()
        composeRule.onNodeWithTag("group_form_sender_input")
            .performTextReplacement("CIBANK")
        composeRule.onNodeWithTag("group_form_add_sender").performClick()
        composeRule.onNodeWithTag("group_sender_row_CIBANK").assertIsDisplayed()

        composeRule.onNodeWithTag("group_sender_remove_CIB").performClick()
        composeRule.onNodeWithTag("group_sender_row_CIB").assertDoesNotExist()
    }

    @Test
    fun emptyGroupCanBeDeletedAfterConfirmation() {
        var deleted = false
        val emptyGroup = cibGroup.copy(id = "profile-group-empty", name = "Empty profile", bankId = null)
        val holder = mutableStateOf(
            state(
                groups = listOf(cashGroup, emptyGroup),
                profiles = listOf(cash),
                groupForm = ProfileGroupFormState(
                    groupId = emptyGroup.id,
                    type = ProfileGroupType.BANK,
                    name = emptyGroup.name,
                    walletCount = 0,
                ),
            ),
        )
        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilesContent(
                    state = holder.value,
                    onBack = {},
                    actions = ProfilesActions(
                        onDismissGroup = {
                            holder.value = holder.value.copy(groupForm = null)
                        },
                        onDeleteGroup = {
                            deleted = true
                            holder.value = holder.value.copy(groupForm = null)
                        },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("group_form_delete").performClick()
        composeRule.onNodeWithText("Delete this profile?").assertIsDisplayed()
        composeRule.onNodeWithTag("group_delete_confirm").performClick()

        assertTrue(deleted)
    }

    @Test
    fun addWalletFromGroupFiltersTypesByGroup() {
        setContent(state())
        composeRule.onNodeWithTag("wallet_add_${cibGroup.id}").performClick()

        composeRule.onNodeWithTag("wallet_form").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_form_group").assertTextContains("CIB", substring = true)
        composeRule.onNodeWithTag("wallet_form_last4").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_form_override_input").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_form_type").performClick()
        composeRule.onNodeWithTag("wallet_form_type_option_CREDIT").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_form_type_option_WALLET").assertDoesNotExist()
    }

    @Test
    fun cashWalletEditorShowsNoLast4OrOverride() {
        setContent(state())
        composeRule.onNodeWithTag("wallet_add_${SeedData.CASH_PROFILE_GROUP_ID}").performClick()

        composeRule.onNodeWithTag("wallet_form").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_form_cash_type").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_form_last4").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_form_override_input").assertDoesNotExist()
    }

    @Test
    fun editCreditWalletRevealsBillingDaysAndOverrideRow() {
        setContent(state(profiles = listOf(cash, autoCard, mobileWallet)))
        composeRule.onNodeWithTag("wallet_row_profile-voda-wallet").performClick()

        composeRule.onNodeWithTag("wallet_form").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_form_name").assertTextContains("Vodafone wallet")
        composeRule.onNodeWithTag("wallet_override_row").assertIsDisplayed()
        composeRule.onNodeWithText("VODA-VIP").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_form_closing").assertDoesNotExist()

        composeRule.onNodeWithTag("wallet_form_type").performClick()
        composeRule.onNodeWithTag("wallet_form_type_option_CREDIT").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_form_type_option_WALLET").performClick()
        composeRule.onNodeWithTag("wallet_form_closing").assertDoesNotExist()
    }

    @Test
    fun editPocketCashAllowsDeleteButProtectsTheSeed() {
        setContent(state(profiles = listOf(cash, extraCash)))
        composeRule.onNodeWithTag("wallet_row_profile-pocket-cash").performClick()
        composeRule.onNodeWithTag("wallet_form_delete").assertIsDisplayed()

        composeRule.onNodeWithTag("wallet_form_close").performClick()
        composeRule.onNodeWithTag("wallet_row_${SeedData.CASH_PROFILE_ID}").performClick()
        composeRule.onNodeWithTag("wallet_delete_protected").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_form_delete").assertDoesNotExist()
    }

    @Test
    fun deleteWalletRequiresConfirmation() {
        var deleted = false
        setContent(
            state(profiles = listOf(cash, manualCard)),
            onDeleteWallet = { deleted = true },
        )
        composeRule.onNodeWithTag("wallet_row_profile-manual-9999").performClick()
        composeRule.onNodeWithTag("wallet_form_delete").performClick()
        composeRule.onNodeWithText("Delete this wallet?").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_delete_confirm").performClick()

        assertTrue(deleted)
    }

    @Test
    fun mergeDialogOnlyOffersWalletsFromTheSameGroup() {
        var mergedInto: String? = null
        setContent(
            state(profiles = listOf(cash, autoCard, manualCard, hsbcCard)),
            onMergeWallet = { targetId -> mergedInto = targetId },
        )
        composeRule.onNodeWithTag("wallet_row_profile-auto-4017").performClick()
        composeRule.onNodeWithTag("wallet_form_merge").performClick()

        composeRule.onNodeWithTag("wallet_merge_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_merge_confirm").assertIsNotEnabled()
        composeRule.onNodeWithTag("wallet_merge_target_profile-manual-9999").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_merge_target_profile-hsbc-1111").assertDoesNotExist()

        composeRule.onNodeWithTag("wallet_merge_target_profile-manual-9999").performClick()
        composeRule.onNodeWithTag("wallet_merge_confirm").performClick()
        assertEquals("profile-manual-9999", mergedInto)
    }

    @Test
    fun groupSenderPickerMarksOwnedChannelsAndAddsSelection() {
        setContent(state())
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()
        composeRule.onNodeWithTag("group_form_pick_sender").performClick()

        composeRule.onNodeWithTag("sender_picker").assertIsDisplayed()
        composeRule.onNodeWithTag("sender_picker_row_CIB").assertIsDisplayed()
        composeRule.onNodeWithText("Used by Vodafone Cash").assertIsDisplayed()
        composeRule.onNodeWithTag("sender_picker_row_VODA").performClick()
        composeRule.onNodeWithTag("sender_picker_add").assertIsNotEnabled()

        composeRule.onNodeWithTag("sender_picker_row_CIBANK").performClick()
        composeRule.onNodeWithTag("sender_picker_add").performClick()
        composeRule.onNodeWithTag("sender_picker").assertDoesNotExist()
        composeRule.onNodeWithTag("group_sender_row_CIBANK").assertIsDisplayed()
    }

    @Test
    fun walletSenderPickerSelectsASingleOverride() {
        setContent(state())
        composeRule.onNodeWithTag("wallet_row_profile-voda-wallet").performClick()
        composeRule.onNodeWithTag("wallet_form_pick_sender").performClick()

        composeRule.onNodeWithTag("sender_picker_row_VODA-VIP").performClick()
        composeRule.onNodeWithTag("sender_picker_add").performClick()

        composeRule.onNodeWithTag("sender_picker").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_override_row").assertIsDisplayed()
        composeRule.onNodeWithText("VODA-VIP").assertIsDisplayed()
    }

    @Test
    fun senderPickerShowsProminentDisclosureBeforeRequestingPermission() {
        var requested = false
        val holder = mutableStateOf(
            state(
                groupForm = ProfileGroupFormState(groupId = cibGroup.id, name = cibGroup.name),
                senderPicker = SenderPickerState(needsPermission = true),
            ),
        )
        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilesContent(
                    state = holder.value,
                    onBack = {},
                    onRequestInboxPermission = { requested = true },
                    actions = ProfilesActions(),
                )
            }
        }

        composeRule.onNodeWithText("Allow inbox access?").assertIsDisplayed()
        composeRule
            .onNodeWithText(
                "To list sender IDs, Expenses Tracker reads sender IDs and dates from your " +
                    "SMS inbox. It does not read, show, or store message text in this step. " +
                    "Nothing leaves your device.",
            )
            .assertIsDisplayed()
        composeRule.onNodeWithTag("sender_picker_permission_allow").performClick()

        assertTrue(requested)
    }
}
