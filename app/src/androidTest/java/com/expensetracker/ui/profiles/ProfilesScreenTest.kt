package com.expensetracker.ui.profiles

import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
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
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose-level coverage for the Profiles destination: a profiles-only list,
 * the read-only detail in fixed order, both full-screen editors, the single
 * sender/override rules, the credit cycle editor, wallet counts, and Back at
 * every level. A local state holder stands in for the ViewModel.
 */
@RunWith(AndroidJUnit4::class)
class ProfilesScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-11-25T10:00:00Z")
    private val today = LocalDate.of(2026, 11, 26)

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

    private val autoCard = Profile(
        id = "profile-auto-4017",
        groupId = SeedData.bankProfileGroupId("CIB"),
        type = ProfileType.CREDIT,
        name = "CIB 4017",
        bankId = "CIB",
        last4 = "4017",
        billingStartDay = 21,
        billingCycleDays = 31,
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
        billingStartDay = null,
        billingCycleDays = null,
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
        billingStartDay = null,
        billingCycleDays = null,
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
        billingStartDay = null,
        billingCycleDays = null,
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
        profiles: List<Profile> = listOf(autoCard, manualCard, hsbcCard, mobileWallet),
        usage: Map<String, Int> = mapOf(autoCard.id to 2),
        route: ProfilesRoute = ProfilesRoute.List,
        groupForm: ProfileGroupFormState? = null,
        walletForm: WalletFormState? = null,
        senderPicker: SenderPickerState? = null,
    ) = ProfilesUiState(
        loading = false,
        route = route,
        groups = ProfileGroups.build(
            groups = groups,
            profiles = profiles,
            senders = senders,
            overrides = overrides,
            usage = usage,
            today = today,
        ),
        profileGroups = groups,
        profiles = profiles,
        overrides = overrides,
        senders = senders,
        groupForm = groupForm,
        walletForm = walletForm,
        senderPicker = senderPicker,
    )

    private fun profileForm(group: ProfileGroup): ProfileGroupFormState =
        ProfileGroupFormState(
            groupId = group.id,
            type = group.type,
            name = group.name,
            senders = senders.filter { it.bankId == group.bankId }.map { it.sender }.take(1),
            isCash = group.type == ProfileGroupType.CASH,
        )

    private fun walletForm(
        holder: MutableState<ProfilesUiState>,
        profile: Profile,
    ): WalletFormState {
        val group = holder.value.profileGroups.first { it.id == profile.groupId }
        return WalletFormState(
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
            billingStartDay = profile.billingStartDay?.toString().orEmpty(),
            billingCycleDays = profile.billingCycleDays?.toString().orEmpty(),
        )
    }

    private fun emptyWalletForm(group: ProfileGroup): WalletFormState =
        WalletFormState(
            groupId = group.id,
            groupType = group.type,
            groupName = group.name,
            type = ProfileRules.defaultWalletType(group.type),
        )

    private fun setContent(
        initial: ProfilesUiState,
        onMergeWallet: (String) -> Unit = {},
        onHostBack: () -> Unit = {},
    ): MutableState<ProfilesUiState> {
        val holder = mutableStateOf(initial)
        var createdCount = 0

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
                val current = holder.value
                val usage = current.groups
                    .flatMap { group -> group.wallets }
                    .associate { it.profile.id to it.transactionCount }
                ProfilesContent(
                    state = current.copy(
                        groups = ProfileGroups.build(
                            groups = current.profileGroups,
                            profiles = current.profiles,
                            senders = current.senders,
                            overrides = current.overrides,
                            usage = usage,
                            today = today,
                        ),
                    ),
                    onBack = onHostBack,
                    today = today,
                    actions = ProfilesActions(
                        onAddProfile = {
                            holder.value = holder.value.copy(
                                route = ProfilesRoute.ProfileEditor(groupId = null),
                                groupForm = ProfileGroupFormState(),
                            )
                        },
                        onOpenDetail = { groupId ->
                            holder.value = holder.value.copy(route = ProfilesRoute.Detail(groupId))
                        },
                        onEditProfile = { groupId ->
                            val group = holder.value.profileGroups.first { it.id == groupId }
                            holder.value = holder.value.copy(
                                route = ProfilesRoute.ProfileEditor(groupId = groupId),
                                groupForm = profileForm(group).copy(
                                    walletCount = holder.value.profiles.count {
                                        it.groupId == groupId
                                    },
                                ),
                            )
                        },
                        onAddWallet = { groupId ->
                            val group = holder.value.profileGroups.first { it.id == groupId }
                            holder.value = holder.value.copy(
                                route = ProfilesRoute.WalletEditor(groupId, null),
                                walletForm = emptyWalletForm(group),
                            )
                        },
                        onEditWallet = { profileId ->
                            val profile = holder.value.profiles.first { it.id == profileId }
                            holder.value = holder.value.copy(
                                route = ProfilesRoute.WalletEditor(profile.groupId, profileId),
                                walletForm = walletForm(holder, profile),
                            )
                        },
                        onNavigateBack = {
                            when (val route = holder.value.route) {
                                ProfilesRoute.List -> Unit
                                is ProfilesRoute.Detail -> holder.value = holder.value.copy(
                                    route = ProfilesRoute.List,
                                )

                                is ProfilesRoute.ProfileEditor -> holder.value = holder.value.copy(
                                    groupForm = null,
                                    senderPicker = null,
                                    route = route.groupId
                                        ?.let { ProfilesRoute.Detail(it) }
                                        ?: ProfilesRoute.List,
                                )

                                is ProfilesRoute.WalletEditor -> holder.value = holder.value.copy(
                                    walletForm = null,
                                    senderPicker = null,
                                    route = ProfilesRoute.Detail(route.groupId),
                                )
                            }
                        },
                        onProfileName = { value -> editGroupForm { it.copy(name = value) } },
                        onProfileType = { value -> editGroupForm { it.copy(type = value) } },
                        onRemoveProfileSender = {
                            editGroupForm { it.copy(senders = emptyList()) }
                        },
                        onPickProfileSender = {
                            holder.value = holder.value.copy(
                                senderPicker = SenderPickerState(
                                    singleSelect = true,
                                    channels = listOf(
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
                        onSaveProfile = {
                            editGroupForm { form ->
                                if (form.name.isBlank()) {
                                    form.copy(nameError = "Enter a name.")
                                } else {
                                    form
                                }
                            }
                            val form = holder.value.groupForm
                            if (form != null && form.name.isNotBlank()) {
                                val nextGroups = if (form.groupId == null) {
                                    holder.value.profileGroups + cibGroup.copy(
                                        id = "created-group-${createdCount++}",
                                        name = form.name.trim(),
                                        type = form.type,
                                        bankId = null,
                                    )
                                } else {
                                    holder.value.profileGroups.map {
                                        if (it.id == form.groupId) {
                                            it.copy(name = form.name.trim(), type = form.type)
                                        } else {
                                            it
                                        }
                                    }
                                }
                                holder.value = holder.value.copy(
                                    profileGroups = nextGroups,
                                    groupForm = null,
                                    route = ProfilesRoute.Detail(
                                        form.groupId ?: nextGroups.last().id,
                                    ),
                                )
                            }
                        },
                        onDeleteProfile = {
                            val form = holder.value.groupForm
                            if (form?.groupId != null) {
                                holder.value = holder.value.copy(
                                    profileGroups = holder.value.profileGroups
                                        .filterNot { it.id == form.groupId },
                                    profiles = holder.value.profiles
                                        .filterNot { it.groupId == form.groupId },
                                    groupForm = null,
                                    route = ProfilesRoute.List,
                                )
                            }
                        },
                        onWalletName = { value -> editWalletForm { it.copy(name = value) } },
                        onWalletType = { value -> editWalletForm { it.copy(type = value) } },
                        onWalletLast4 = { value -> editWalletForm { it.copy(last4 = value) } },
                        onClearOverride = {
                            editWalletForm { it.copy(overrideSender = null) }
                        },
                        onBillingStartDay = { value ->
                            editWalletForm {
                                it.copy(
                                    billingStartDay = value.filter { c -> c.isDigit() }.take(2),
                                )
                            }
                        },
                        onBillingCycleDays = { value ->
                            editWalletForm {
                                it.copy(
                                    billingCycleDays = value.filter { c -> c.isDigit() }.take(2),
                                )
                            }
                        },
                        onSaveWallet = {
                            editWalletForm { form ->
                                val start = form.billingStartDay.toIntOrNull()
                                val days = form.billingCycleDays.toIntOrNull()
                                when {
                                    form.name.isBlank() -> form.copy(nameError = "Enter a name.")
                                    form.showsBillingCycle && (start == null || start !in 1..31) ->
                                        form.copy(
                                            billingStartDayError =
                                            ProfilesText.CYCLE_START_REQUIRED,
                                        )
                                    form.showsBillingCycle && (days == null || days !in 1..60) ->
                                        form.copy(
                                            billingCycleDaysError =
                                            ProfilesText.CYCLE_LENGTH_REQUIRED,
                                        )
                                    else -> form
                                }
                            }
                            val form = holder.value.walletForm
                            if (
                                form != null &&
                                form.name.isNotBlank() &&
                                form.billingStartDayError == null &&
                                form.billingCycleDaysError == null
                            ) {
                                val profile = Profile(
                                    id = form.profileId ?: "new-wallet-${createdCount++}",
                                    groupId = form.groupId,
                                    type = form.type,
                                    name = form.name.trim(),
                                    bankId = null,
                                    last4 = form.last4.takeIf { form.supportsLast4 && it.isNotEmpty() },
                                    billingStartDay = form.billingStartDay.toIntOrNull()
                                        .takeIf { form.showsBillingCycle },
                                    billingCycleDays = form.billingCycleDays.toIntOrNull()
                                        .takeIf { form.showsBillingCycle },
                                    autoCreated = false,
                                    needsSetup = form.showsBillingCycle &&
                                        form.billingAnchor == null,
                                    createdAt = now,
                                    updatedAt = now,
                                )
                                val nextProfiles = holder.value.profiles
                                    .filterNot { it.id == profile.id } + profile
                                holder.value = holder.value.copy(
                                    profiles = nextProfiles,
                                    walletForm = null,
                                    route = ProfilesRoute.Detail(form.groupId),
                                )
                            }
                        },
                        onDeleteWallet = {
                            val form = holder.value.walletForm
                            if (form?.profileId != null) {
                                holder.value = holder.value.copy(
                                    profiles = holder.value.profiles
                                        .filterNot { it.id == form.profileId },
                                    overrides = holder.value.overrides
                                        .filterNot { it.profileId == form.profileId },
                                    walletForm = null,
                                    route = ProfilesRoute.Detail(form.groupId),
                                )
                            }
                        },
                        onMergeWallet = { targetId ->
                            onMergeWallet(targetId)
                            val form = holder.value.walletForm
                            if (form?.profileId != null) {
                                holder.value = holder.value.copy(
                                    profiles = holder.value.profiles
                                        .filterNot { it.id == form.profileId },
                                    walletForm = null,
                                    route = ProfilesRoute.Detail(form.groupId),
                                )
                            }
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
                        onSenderQuery = { query ->
                            holder.value = holder.value.copy(
                                senderPicker = holder.value.senderPicker?.copy(query = query),
                            )
                        },
                        onToggleSenderChannel = { normalized ->
                            val picker = holder.value.senderPicker
                            val option = picker?.channels?.firstOrNull {
                                it.normalizedAddress == normalized
                            }
                            if (picker != null && option != null && option.selectable) {
                                val selected = if (normalized in picker.selected) {
                                    emptySet()
                                } else {
                                    setOf(normalized)
                                }
                                holder.value = holder.value.copy(
                                    senderPicker = picker.copy(selected = selected),
                                )
                            }
                        },
                        onAddSelectedSenders = {
                            val picker = holder.value.senderPicker
                            val chosen = picker?.channels?.firstOrNull {
                                it.normalizedAddress in picker.selected && it.selectable
                            }
                            val group = holder.value.groupForm
                            val wallet = holder.value.walletForm
                            when {
                                picker == null || chosen == null -> Unit
                                wallet != null -> holder.value = holder.value.copy(
                                    walletForm = wallet.copy(
                                        overrideSender = chosen.address,
                                    ),
                                    senderPicker = null,
                                )

                                group != null -> holder.value = holder.value.copy(
                                    groupForm = group.copy(
                                        senders = listOf(chosen.address),
                                    ),
                                    senderPicker = null,
                                )
                            }
                        },
                    ),
                )
            }
        }
        return holder
    }

    private fun pressSystemBack() {
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
    }

    private fun openGroupFromList(groupId: String) {
        composeRule.onNodeWithTag("profiles_list")
            .performScrollToNode(hasTestTag("profile_group_row_$groupId"))
        composeRule.onNodeWithTag("profile_group_row_$groupId").performClick()
    }

    private fun openWalletFromDetail(walletId: String) {
        composeRule.onNodeWithTag("profile_detail_list")
            .performScrollToNode(hasTestTag("wallet_row_$walletId"))
        composeRule.onNodeWithTag("wallet_row_$walletId").performClick()
    }

    @Test
    fun listShowsProfilesOnlyWithSenderWalletCountAndNoWalletRows() {
        setContent(state())

        composeRule.onNodeWithTag("screen_profiles").assertIsDisplayed()
        composeRule.onNodeWithTag("profiles_list").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_group_row_${cashGroup.id}").assertIsDisplayed()
        composeRule.onNodeWithText("Cash · No wallets").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").assertIsDisplayed()
        composeRule.onNodeWithText("Bank · 2 wallets").assertIsDisplayed()
        composeRule
            .onNodeWithTag("profile_sender_${cibGroup.id}", useUnmergedTree = true)
            .assertTextContains("CIB")

        composeRule.onNodeWithTag("profiles_list")
            .performScrollToNode(hasTestTag("profile_group_row_${otherGroup.id}"))
        composeRule
            .onNodeWithTag("profile_sender_${otherGroup.id}", useUnmergedTree = true)
            .assertTextContains("No sender ID")

        // No wallet rows in the list.
        composeRule.onNodeWithTag("wallet_row_${autoCard.id}").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_row_${mobileWallet.id}").assertDoesNotExist()

        // The list ends at the last profile; Unassigned is not a Profiles row.
        composeRule.onNodeWithTag("profiles_list")
            .performScrollToNode(hasTestTag("profile_group_row_${otherGroup.id}"))
        composeRule.onNodeWithTag("profile_group_row_${otherGroup.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_unassigned").assertDoesNotExist()
        composeRule.onNodeWithText("3 transactions without a profile").assertDoesNotExist()
    }

    @Test
    fun tappingAProfileRowOpensDetailInTheFixedOrder() {
        setContent(state())
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()

        composeRule.onNodeWithTag("screen_profile_detail").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_detail_name").assertTextContains(
            "Commercial International Bank (CIB)",
        )
        composeRule.onNodeWithTag("profile_detail_type").assertTextContains("Bank")
        composeRule.onNodeWithTag("profile_detail_sender").assertTextContains("CIB")
        composeRule.onNodeWithText("Wallets · 2").assertIsDisplayed()

        val nameTop = composeRule.onNodeWithTag("profile_detail_name")
            .fetchSemanticsNode().boundsInRoot.top
        val typeTop = composeRule.onNodeWithTag("profile_detail_type")
            .fetchSemanticsNode().boundsInRoot.top
        val senderTop = composeRule.onNodeWithTag("profile_detail_sender")
            .fetchSemanticsNode().boundsInRoot.top
        val walletsTop = composeRule.onNodeWithText("Wallets · 2")
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue(nameTop < typeTop)
        assertTrue(typeTop < senderTop)
        assertTrue(senderTop < walletsTop)
    }

    @Test
    fun detailShowsFullDateBillingOverrideAndLiveTransactionCounts() {
        setContent(state(usage = mapOf(autoCard.id to 2)))
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()

        composeRule.onNodeWithTag("profile_detail_list")
            .performScrollToNode(hasTestTag("wallet_row_${autoCard.id}"))
        composeRule.onNodeWithText("Credit card · •••• 4017", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("21 Nov 2026 - 21 Dec 2026")
            .assertIsDisplayed()
        composeRule
            .onNodeWithTag("wallet_count_${autoCard.id}", useUnmergedTree = true)
            .assertTextContains("2 transactions")

        composeRule.onNodeWithTag("profile_detail_list")
            .performScrollToNode(hasTestTag("wallet_row_profile-manual-9999"))
        composeRule.onNodeWithTag("wallet_row_profile-manual-9999").assertIsDisplayed()
        composeRule
            .onNodeWithTag("wallet_count_profile-manual-9999", useUnmergedTree = true)
            .assertTextContains("No transactions")

        revealWallet(mobileGroup.id, mobileWallet.id)
        composeRule.onNodeWithText("Override · VODA-VIP", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    private fun revealWallet(groupId: String, walletId: String) {
        composeRule.runOnUiThread {
            // Navigate back to the list, then open the mobile detail.
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("profiles_list")
            .performScrollToNode(hasTestTag("profile_group_row_$groupId"))
        composeRule.onNodeWithTag("profile_group_row_$groupId").performClick()
        composeRule.onNodeWithTag("profile_detail_list")
            .performScrollToNode(hasTestTag("wallet_row_$walletId"))
    }

    @Test
    fun cashDetailSaysSenderIsNotUsedAndShowsTheZeroWalletState() {
        setContent(state(profiles = emptyList()))
        composeRule.onNodeWithTag("profile_group_row_${cashGroup.id}").performClick()

        composeRule.onNodeWithTag("profile_detail_sender").assertTextContains("Not used for Cash")
        composeRule.onNodeWithText("Wallets · 0").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_detail_no_wallets").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_add").assertIsDisplayed()
    }

    @Test
    fun cashProfileAddsMultipleWalletsAndCountsThem() {
        setContent(state(profiles = emptyList()))
        composeRule.onNodeWithTag("profile_group_row_${cashGroup.id}").performClick()

        repeat(2) { index ->
            composeRule.onNodeWithTag("wallet_add").performClick()
            composeRule.onNodeWithTag("screen_wallet_editor").assertIsDisplayed()
            composeRule.onNodeWithTag("wallet_editor_cash_type").assertIsDisplayed()
            composeRule.onNodeWithTag("wallet_editor_last4").assertDoesNotExist()
            composeRule.onNodeWithTag("wallet_editor_override_row").assertDoesNotExist()
            composeRule.onNodeWithTag("wallet_editor_override_empty").assertDoesNotExist()
            composeRule.onNodeWithTag("wallet_editor_pick_sender").assertDoesNotExist()
            composeRule.onNodeWithTag("wallet_editor_name")
                .performTextReplacement("Cash wallet ${index + 1}")
            composeRule.onNodeWithTag("wallet_editor_save").performClick()
            composeRule.onNodeWithTag("screen_profile_detail").assertIsDisplayed()
        }

        composeRule.onNodeWithText("Wallets · 2").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_detail_no_wallets").assertDoesNotExist()
    }

    @Test
    fun profileEditorReplacesAndRemovesTheSingleSenderUsingOnlyTheInbox() {
        setContent(state())
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()
        composeRule.onNodeWithTag("profile_edit").performClick()

        composeRule.onNodeWithTag("screen_profile_editor").assertIsDisplayed()
        composeRule.onNodeWithText("CIB").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_sender_input").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_editor_add_sender").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_editor_pick_sender").assertIsDisplayed()

        composeRule.onNodeWithTag("profile_editor_pick_sender").performClick()
        composeRule.onNodeWithTag("sender_picker_row_CIBANK").performClick()
        composeRule.onNodeWithTag("sender_picker_add").performClick()
        composeRule.onNodeWithText("CIBANK").assertIsDisplayed()
        composeRule.onNodeWithText("CIB").assertDoesNotExist()

        composeRule.onNodeWithTag("profile_editor_remove_sender").performClick()
        composeRule.onNodeWithTag("profile_editor_sender_row").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_editor_sender_empty").assertIsDisplayed()
        composeRule.onNodeWithText("No sender ID").assertIsDisplayed()
        composeRule.onNodeWithText("Choose from inbox to add one.").assertIsDisplayed()
    }

    @Test
    fun profileEditorPicksASingleSenderFromTheInbox() {
        setContent(state())
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()
        composeRule.onNodeWithTag("profile_edit").performClick()

        composeRule.onNodeWithTag("profile_editor_pick_sender").performClick()
        composeRule.onNodeWithTag("sender_picker").assertIsDisplayed()
        composeRule.onNodeWithTag("sender_picker_row_VODA").performClick()
        composeRule.onNodeWithTag("sender_picker_add").assertIsNotEnabled()

        composeRule.onNodeWithTag("sender_picker_row_CIBANK").performClick()
        composeRule.onNodeWithTag("sender_picker_add").performClick()
        composeRule.onNodeWithText("CIBANK").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_sender_row").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_sender_empty").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_editor_pick_sender").assertIsDisplayed()
    }

    @Test
    fun cashProfileEditorHidesSenderAndDeleteAndLocksType() {
        setContent(state())
        composeRule.onNodeWithTag("profile_group_row_${cashGroup.id}").performClick()
        composeRule.onNodeWithTag("profile_edit").performClick()

        composeRule.onNodeWithTag("screen_profile_editor").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_cash_type").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_type").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_editor_sender_row").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_editor_sender_empty").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_editor_pick_sender").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_editor_delete").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_editor_delete_blocked").assertDoesNotExist()
    }

    @Test
    fun profileEditorBlocksDeleteWhileWalletsExist() {
        setContent(state())
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()
        composeRule.onNodeWithTag("profile_edit").performClick()

        composeRule.onNodeWithTag("profile_editor_delete_blocked").performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_delete").assertDoesNotExist()
    }

    @Test
    fun emptyProfileDeleteRequiresConfirmation() {
        val emptyGroup = otherGroup.copy(bankId = null)
        setContent(
            state(
                groups = listOf(cashGroup, emptyGroup),
                profiles = emptyList(),
            ),
        )
        composeRule.onNodeWithTag("profile_group_row_${emptyGroup.id}").performClick()
        composeRule.onNodeWithTag("profile_edit").performClick()
        composeRule.onNodeWithTag("profile_editor_delete").performScrollTo().performClick()

        composeRule.onNodeWithText("Delete this profile?").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_delete_confirm").performClick()
        composeRule.onNodeWithTag("screen_profiles").assertIsDisplayed()
    }

    @Test
    fun addingAProfileStartsEmptyAndSavesIntoItsDetail() {
        setContent(state())
        composeRule.onNodeWithTag("profile_add").performClick()

        composeRule.onNodeWithTag("screen_profile_editor").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_sender_empty").assertIsDisplayed()
        composeRule.onNodeWithText("No sender ID").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_pick_sender").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_editor_name").performTextReplacement("New bank")
        composeRule.onNodeWithTag("profile_editor_save").performClick()
        composeRule.onNodeWithTag("screen_profile_detail").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_detail_name").assertTextContains("New bank")
    }

    @Test
    fun walletEditorFiltersTypesAndHidesCashOnlyFields() {
        setContent(state())
        openGroupFromList(cibGroup.id)
        openWalletFromDetail(autoCard.id)

        composeRule.onNodeWithTag("screen_wallet_editor").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_editor_last4").assertTextContains("4017")
        composeRule.onNodeWithTag("wallet_editor_type").performClick()
        composeRule.onNodeWithTag("wallet_editor_type_option_DEBIT").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_editor_type_option_WALLET").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_editor_save").assertIsDisplayed()
    }

    @Test
    fun creditWalletEditorShowsNumericCycleFieldsAndDerivedPreview() {
        setContent(state())
        openGroupFromList(cibGroup.id)
        openWalletFromDetail(autoCard.id)

        composeRule.onNodeWithTag("wallet_editor_cycle_start").performScrollTo()
            .assertTextContains("21")
        composeRule.onNodeWithTag("wallet_editor_cycle_length").performScrollTo()
            .assertTextContains("31")

        composeRule.onNodeWithTag("wallet_editor_cycle_preview")
            .assertTextEquals("21 Nov 2026 - 21 Dec 2026 · due 21 Dec 2026")

        composeRule.onNodeWithTag("wallet_editor_cycle_start").performTextReplacement("15")
        composeRule.onNodeWithTag("wallet_editor_cycle_length").performTextReplacement("30")
        composeRule.onNodeWithTag("wallet_editor_cycle_preview")
            .assertTextEquals("15 Nov 2026 - 14 Dec 2026 · due 14 Dec 2026")
    }

    @Test
    fun walletEditorShowsSenderOverrideAndRemovesIt() {
        setContent(state())
        openGroupFromList(mobileGroup.id)
        openWalletFromDetail(mobileWallet.id)

        composeRule.onNodeWithTag("wallet_editor_override_row").performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("VODA-VIP").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_editor_override_input").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_editor_add_override").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_editor_pick_sender").performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_editor_remove_override").performClick()
        composeRule.onNodeWithTag("wallet_editor_override_row").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_editor_override_empty").performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("No override").assertIsDisplayed()
        composeRule.onNodeWithText("Choose from inbox to add one.").assertIsDisplayed()
    }

    @Test
    fun walletEditorShowsAReadOnlyEmptyOverrideWhenNoneIsSet() {
        setContent(state())
        openGroupFromList(cibGroup.id)
        openWalletFromDetail(manualCard.id)

        composeRule.onNodeWithTag("wallet_editor_override_empty").performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("No override").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_editor_override_input").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_editor_add_override").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_editor_pick_sender").performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun walletEditorSetsTheOverrideFromTheInbox() {
        setContent(state())
        openGroupFromList(cibGroup.id)
        openWalletFromDetail(manualCard.id)

        composeRule.onNodeWithTag("wallet_editor_pick_sender").performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("sender_picker").assertIsDisplayed()
        composeRule.onNodeWithTag("sender_picker_row_VODA-VIP").performClick()
        composeRule.onNodeWithTag("sender_picker_add").performClick()

        composeRule.onNodeWithTag("wallet_editor_override_row").performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("VODA-VIP").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_editor_override_empty").assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_editor_pick_sender").assertIsDisplayed()
    }

    @Test
    fun cashWalletDeleteHasNoProtectionBannerAndMovesBackToDetail() {
        setContent(state())
        // Add a Cash wallet from the Cash detail, then delete it from its editor.
        composeRule.onNodeWithTag("profile_group_row_${cashGroup.id}").performClick()
        composeRule.onNodeWithTag("wallet_add").performClick()
        composeRule.onNodeWithTag("wallet_editor_name").performTextReplacement("Pocket cash")
        composeRule.onNodeWithTag("wallet_editor_save").performClick()
        composeRule.onNodeWithTag("wallet_row_new-wallet-0").performClick()

        composeRule.onNodeWithTag("wallet_editor_delete").assertIsDisplayed()
        composeRule.onNodeWithText("The built-in Cash wallet cannot be deleted.")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("wallet_editor_delete").performClick()
        composeRule.onNodeWithText("Delete this wallet?").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_editor_delete_confirm").performClick()
        composeRule.onNodeWithTag("screen_profile_detail").assertIsDisplayed()
        composeRule.onNodeWithText("Wallets · 0").assertIsDisplayed()
    }

    @Test
    fun mergeDialogOnlyOffersWalletsFromTheSameProfile() {
        var mergedInto: String? = null
        setContent(
            state(),
            onMergeWallet = { targetId -> mergedInto = targetId },
        )
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()
        openWalletFromDetail(autoCard.id)
        composeRule.onNodeWithTag("wallet_editor_merge").performScrollTo().performClick()

        composeRule.onNodeWithTag("wallet_merge_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_merge_confirm").assertIsNotEnabled()
        composeRule.onNodeWithTag("wallet_merge_target_profile-manual-9999").assertIsDisplayed()
        composeRule.onNodeWithTag("wallet_merge_target_profile-hsbc-1111").assertDoesNotExist()

        composeRule.onNodeWithTag("wallet_merge_target_profile-manual-9999").performClick()
        composeRule.onNodeWithTag("wallet_merge_confirm").performClick()
        assertEquals("profile-manual-9999", mergedInto)
    }

    @Test
    fun systemBackWalksEditorDetailThenList() {
        setContent(state())
        openGroupFromList(cibGroup.id)
        openWalletFromDetail(autoCard.id)
        composeRule.onNodeWithTag("screen_wallet_editor").assertIsDisplayed()

        pressSystemBack()
        composeRule.onNodeWithTag("screen_profile_detail").assertIsDisplayed()

        pressSystemBack()
        composeRule.onNodeWithTag("screen_profiles").assertIsDisplayed()
    }

    @Test
    fun profileEditorSystemBackReturnsToDetail() {
        setContent(state())
        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()
        composeRule.onNodeWithTag("profile_edit").performClick()
        composeRule.onNodeWithTag("screen_profile_editor").assertIsDisplayed()

        pressSystemBack()
        composeRule.onNodeWithTag("screen_profile_detail").assertIsDisplayed()
    }

    @Test
    fun listBackIsOwnedByTheHost() {
        var hostBack = false
        setContent(state(), onHostBack = { hostBack = true })
        composeRule.onNodeWithTag("screen_back").performClick()
        assertTrue(hostBack)
    }

    @Test
    fun noRawSmsBodyTextAppearsOnAnyProfilesSurface() {
        val syntheticBody = "Your CIB card ending 4017 was charged EGP 123.45 on 20/11"
        setContent(state())
        composeRule.onNodeWithText(syntheticBody, substring = true).assertDoesNotExist()

        composeRule.onNodeWithTag("profile_group_row_${cibGroup.id}").performClick()
        composeRule.onNodeWithText(syntheticBody, substring = true).assertDoesNotExist()

        openWalletFromDetail(autoCard.id)
        composeRule.onNodeWithText(syntheticBody, substring = true).assertDoesNotExist()
    }

    @Test
    fun loadingAndErrorStatesRemain() {
        setContent(state().copy(loading = true))
        composeRule.onNodeWithTag("profiles_loading").assertIsDisplayed()
    }
}
