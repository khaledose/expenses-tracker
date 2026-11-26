package com.expensetracker.ui.profiles

import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.expensetracker.data.local.SeedData
import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.BankSender
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ui.theme.ExpensesTrackerTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose-level coverage for Banks & profiles, driven by a state holder so the
 * list, badges, Unassigned summary, both editors, validation, and destructive
 * confirmations are exercised without Hilt or a database.
 */
@RunWith(AndroidJUnit4::class)
class ProfilesScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-11-25T10:00:00Z")

    private val cib = Bank(
        id = "CIB",
        name = "Commercial International Bank (CIB)",
        autoCreated = false,
        needsSetup = false,
        createdAt = now,
        updatedAt = now,
    )

    private val autoBank = Bank(
        id = "auto-voda",
        name = "VODA",
        autoCreated = true,
        needsSetup = true,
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

    private val senders = listOf(
        BankSender(id = 1, bankId = "CIB", sender = "CIB", normalizedSender = "CIB"),
    )

    private fun state(
        banks: List<Bank> = listOf(cib),
        profiles: List<Profile> = listOf(cash, autoCard),
        unassignedCount: Int = 3,
        profileForm: ProfileFormState? = null,
        bankForm: BankFormState? = null,
        senderPicker: SenderPickerState? = null,
    ) = ProfilesUiState(
        loading = false,
        groups = ProfileRows.build(banks, profiles, senders),
        banks = banks,
        profiles = profiles,
        senders = senders,
        unassignedCount = unassignedCount,
        profileForm = profileForm,
        bankForm = bankForm,
        senderPicker = senderPicker,
    )

    private fun setContent(initial: ProfilesUiState): MutableState<ProfilesUiState> {
        val holder = mutableStateOf(initial)

        fun editProfile(transform: (ProfileFormState) -> ProfileFormState) {
            val form = holder.value.profileForm ?: return
            holder.value = holder.value.copy(profileForm = transform(form))
        }

        fun editBank(transform: (BankFormState) -> BankFormState) {
            val form = holder.value.bankForm ?: return
            holder.value = holder.value.copy(bankForm = transform(form))
        }

        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilesContent(
                    state = holder.value,
                    onBack = {},
                    actions = ProfilesActions(
                        onAddProfile = {
                            holder.value = holder.value.copy(profileForm = ProfileFormState())
                        },
                        onEditProfile = { id ->
                            val profile = holder.value.profiles.first { it.id == id }
                            holder.value = holder.value.copy(
                                profileForm = ProfileFormState(
                                    profileId = profile.id,
                                    isCash = profile.type == ProfileType.CASH,
                                    type = profile.type,
                                    name = profile.name,
                                    bankId = profile.bankId,
                                    last4 = profile.last4.orEmpty(),
                                    closingDay = profile.closingDay?.toString().orEmpty(),
                                    dueDay = profile.dueDay?.toString().orEmpty(),
                                ),
                            )
                        },
                        onEditBank = { id ->
                            val bank = holder.value.banks.first { it.id == id }
                            holder.value = holder.value.copy(
                                bankForm = BankFormState(
                                    bankId = bank.id,
                                    name = bank.name,
                                    senders = holder.value.senders
                                        .filter { it.bankId == id }
                                        .map { it.sender },
                                    profileCount = holder.value.profiles.count {
                                        it.bankId == id && it.type != ProfileType.CASH
                                    },
                                    autoCreated = bank.autoCreated,
                                    needsSetup = bank.needsSetup,
                                ),
                            )
                        },
                        onDismissProfile = {
                            holder.value = holder.value.copy(profileForm = null)
                        },
                        onDismissBank = {
                            holder.value = holder.value.copy(bankForm = null)
                        },
                        onName = { value -> editProfile { it.copy(name = value) } },
                        onType = { value -> editProfile { it.copy(type = value) } },
                        onBank = { value -> editProfile { it.copy(bankId = value) } },
                        onLast4 = { value -> editProfile { it.copy(last4 = value) } },
                        onClosingDay = { value -> editProfile { it.copy(closingDay = value) } },
                        onDueDay = { value -> editProfile { it.copy(dueDay = value) } },
                        onSaveProfile = {
                            val form = holder.value.profileForm
                            if (form != null && form.name.isBlank()) {
                                holder.value = holder.value.copy(
                                    profileForm = form.copy(nameError = "Enter a name."),
                                )
                            }
                        },
                        onDeleteProfile = {
                            holder.value = holder.value.copy(profileForm = null)
                        },
                        onMergeProfile = { targetId ->
                            holder.value = holder.value.copy(
                                profileForm = holder.value.profileForm?.copy(
                                    generalError = "Merged into $targetId",
                                ),
                            )
                        },
                        onBankName = { value -> editBank { it.copy(name = value) } },
                        onSenderInput = { value -> editBank { it.copy(senderInput = value) } },
                        onAddSender = {
                            editBank { form ->
                                val raw = form.senderInput.trim()
                                if (raw.isEmpty() || form.senders.any { it.equals(raw, true) }) {
                                    form.copy(senderError = "This sender ID is already in the list.")
                                } else {
                                    form.copy(senders = form.senders + raw, senderInput = "")
                                }
                            }
                        },
                        onRemoveSender = { sender ->
                            editBank { it.copy(senders = it.senders.filterNot { s -> s == sender }) }
                        },
                        onSaveBank = {},
                        onDeleteBank = {
                            holder.value = holder.value.copy(bankForm = null)
                        },
                    ),
                    modifier = androidx.compose.ui.Modifier,
                )
            }
        }
        return holder
    }

    @Test
    fun listShowsCashBankSendersAutoCreatedBadgesAndUnassignedSummary() {
        setContent(state())

        composeRule.onNodeWithTag("screen_banks_profiles").assertIsDisplayed()
        composeRule.onNodeWithTag("profiles_list").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_row_profile-cash").assertIsDisplayed()
        composeRule.onNodeWithTag("bank_row_CIB").assertIsDisplayed()
        composeRule.onNodeWithText("SMS: CIB").assertIsDisplayed()
        composeRule.onNodeWithTag("profiles_list")
            .performScrollToNode(hasTestTag("profile_row_profile-auto-4017"))
        composeRule.onNodeWithTag("profile_row_profile-auto-4017").assertIsDisplayed()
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
            .performScrollToNode(hasTestTag("profile_unassigned"))
        composeRule.onNodeWithTag("profile_unassigned").assertIsDisplayed()
        composeRule.onNodeWithText("3 transactions without a profile").assertIsDisplayed()
    }

    @Test
    fun noBanksStillShowsCashUnassignedAndAnExplanation() {
        setContent(state(banks = emptyList(), profiles = listOf(cash), unassignedCount = 0))

        composeRule.onNodeWithTag("profile_row_profile-cash").assertIsDisplayed()
        composeRule.onNodeWithTag("profiles_no_banks").assertIsDisplayed()
        composeRule
            .onNodeWithText(
                "No banks yet. A bank appears when a financial SMS from it is recognized.",
            )
            .assertIsDisplayed()
        composeRule.onNodeWithTag("profile_unassigned").assertIsDisplayed()
        composeRule.onNodeWithText("0 transactions without a profile").assertIsDisplayed()
    }

    @Test
    fun addProfileOpensTheEditorAndReportsAValidationErrorInline() {
        setContent(state())

        composeRule.onNodeWithTag("profiles_add").performClick()
        composeRule.onNodeWithTag("profile_form").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_form_name").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_form_type").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_form_bank").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_form_last4").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_form_closing").assertDoesNotExist()

        composeRule.onNodeWithTag("profile_form_save").performClick()
        composeRule.onNodeWithText("Enter a name.").assertIsDisplayed()
    }

    @Test
    fun creditTypeRevealsBillingDayFieldsAndTypePickerChangesIt() {
        setContent(state())

        composeRule.onNodeWithTag("profiles_add").performClick()
        composeRule.onNodeWithTag("profile_form_type").performClick()
        composeRule.onNodeWithTag("profile_form_type_option_CREDIT").performClick()

        composeRule.onNodeWithTag("profile_form_closing").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_form_due").assertIsDisplayed()
        composeRule.onNodeWithText("Credit card", substring = false).assertIsDisplayed()
    }

    @Test
    fun editProfilePrefillsAndDeleteRequiresConfirmation() {
        var deleted = false
        val holder = mutableStateOf(state(profiles = listOf(cash, autoCard, manualCard)))
        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilesContent(
                    state = holder.value,
                    onBack = {},
                    actions = ProfilesActions(
                        onEditProfile = { id ->
                            val profile = holder.value.profiles.first { it.id == id }
                            holder.value = holder.value.copy(
                                profileForm = ProfileFormState(
                                    profileId = profile.id,
                                    type = profile.type,
                                    name = profile.name,
                                    bankId = profile.bankId,
                                    last4 = profile.last4.orEmpty(),
                                ),
                            )
                        },
                        onDismissProfile = {
                            holder.value = holder.value.copy(profileForm = null)
                        },
                        onDeleteProfile = {
                            deleted = true
                            holder.value = holder.value.copy(profileForm = null)
                        },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("profile_row_profile-manual-9999").performClick()
        composeRule.onNodeWithTag("profile_form").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_form_name").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_form_name").assertTextContains("Everyday card")

        composeRule.onNodeWithTag("profile_form_delete").performClick()
        composeRule.onNodeWithText("Delete this profile?").assertIsDisplayed()
        composeRule
            .onNodeWithText(
                "Transactions on this profile move to Unassigned and are queued for sync. " +
                    "This cannot be undone.",
            )
            .assertIsDisplayed()
        composeRule.onNodeWithTag("profile_delete_confirm").performClick()

        assertEquals(true, deleted)
    }

    @Test
    fun mergeDialogRequiresATargetAndConfirmsIt() {
        var mergedInto: String? = null
        val holder = mutableStateOf(state(profiles = listOf(cash, autoCard, manualCard)))
        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilesContent(
                    state = holder.value,
                    onBack = {},
                    actions = ProfilesActions(
                        onEditProfile = { id ->
                            val profile = holder.value.profiles.first { it.id == id }
                            holder.value = holder.value.copy(
                                profileForm = ProfileFormState(
                                    profileId = profile.id,
                                    type = profile.type,
                                    name = profile.name,
                                    bankId = profile.bankId,
                                    last4 = profile.last4.orEmpty(),
                                ),
                            )
                        },
                        onDismissProfile = {
                            holder.value = holder.value.copy(profileForm = null)
                        },
                        onMergeProfile = { targetId ->
                            mergedInto = targetId
                            holder.value = holder.value.copy(profileForm = null)
                        },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("profile_row_profile-auto-4017").performClick()
        composeRule.onNodeWithTag("profile_form_merge").performClick()
        composeRule.onNodeWithTag("profile_merge_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_merge_confirm").assertIsNotEnabled()

        composeRule.onNodeWithTag("profile_merge_target_profile-manual-9999").performClick()
        composeRule.onNodeWithTag("profile_merge_confirm").performClick()

        assertEquals("profile-manual-9999", mergedInto)
        composeRule.onNodeWithTag("profile_form").assertDoesNotExist()
    }

    @Test
    fun bankEditorShowsSendersAndBlocksDeleteWhileProfilesExist() {
        setContent(state(banks = listOf(cib, autoBank)))
        composeRule.onNodeWithTag("bank_row_CIB").performClick()

        composeRule.onNodeWithTag("bank_form").assertIsDisplayed()
        composeRule.onNodeWithTag("bank_form_name").assertIsDisplayed()
        composeRule.onNodeWithTag("bank_sender_row_CIB").assertIsDisplayed()
        composeRule.onNodeWithTag("bank_form_sender_input").assertIsDisplayed()
        composeRule.onNodeWithTag("bank_delete_blocked").assertIsDisplayed()
        composeRule.onNodeWithText("This bank has 1 profile. Move or delete that profile before deleting the bank.")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("bank_form_delete").assertDoesNotExist()
    }

    @Test
    fun bankDeleteWithNoProfilesRequiresConfirmation() {
        var deleted = false
        val emptyBank = cib.copy(id = "EMPTY", name = "Empty bank")
        val holder = mutableStateOf(
            state(
                banks = listOf(emptyBank),
                profiles = listOf(cash),
                bankForm = BankFormState(
                    bankId = "EMPTY",
                    name = "Empty bank",
                    senders = emptyList(),
                    profileCount = 0,
                ),
            ),
        )
        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilesContent(
                    state = holder.value,
                    onBack = {},
                    actions = ProfilesActions(
                        onDismissBank = {
                            holder.value = holder.value.copy(bankForm = null)
                        },
                        onDeleteBank = {
                            deleted = true
                            holder.value = holder.value.copy(bankForm = null)
                        },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("bank_form_delete").performClick()
        composeRule.onNodeWithText("Delete this bank?").assertIsDisplayed()
        composeRule.onNodeWithTag("bank_delete_confirm").performClick()

        assertEquals(true, deleted)
    }

    @Test
    fun bankEditorOpensTheInboxPickerAndAddsSelectedChannels() {
        val form = BankFormState(
            bankId = "CIB",
            name = "Commercial International Bank (CIB)",
            senders = listOf("CIB"),
        )
        val picker = SenderPickerState(
            channels = listOf(
                SenderChannelOption(
                    address = "CIB",
                    normalizedAddress = "CIB",
                    messageCount = 4,
                    lastReceivedAt = now,
                    alreadyOnThisBank = true,
                ),
                SenderChannelOption(
                    address = "CIBANK",
                    normalizedAddress = "CIBANK",
                    messageCount = 2,
                    lastReceivedAt = now,
                ),
                SenderChannelOption(
                    address = "HSBC",
                    normalizedAddress = "HSBC",
                    messageCount = 9,
                    lastReceivedAt = now,
                    ownedByBankName = "HSBC Egypt",
                ),
            ),
        )
        val holder = mutableStateOf(state(bankForm = form, senderPicker = picker))
        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilesContent(
                    state = holder.value,
                    onBack = {},
                    onRequestInboxPermission = {},
                    actions = ProfilesActions(
                        onToggleSenderChannel = { normalized ->
                            val current = holder.value.senderPicker
                            if (current != null) {
                                val selected = if (normalized in current.selected) {
                                    current.selected - normalized
                                } else {
                                    current.selected + normalized
                                }
                                holder.value = holder.value.copy(
                                    senderPicker = current.copy(selected = selected),
                                )
                            }
                        },
                        onAddSelectedSenders = {
                            val current = holder.value.senderPicker
                            val bank = holder.value.bankForm
                            if (current != null && bank != null) {
                                val additions = current.channels
                                    .filter { it.normalizedAddress in current.selected }
                                    .map { it.address }
                                holder.value = holder.value.copy(
                                    bankForm = bank.copy(
                                        senders = (bank.senders + additions).sorted(),
                                    ),
                                    senderPicker = null,
                                )
                            }
                        },
                        onCloseSenderPicker = {
                            holder.value = holder.value.copy(senderPicker = null)
                        },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("sender_picker").assertIsDisplayed()
        composeRule.onNodeWithTag("sender_picker_row_CIB").assertIsDisplayed()
        composeRule.onNodeWithTag("sender_picker_row_CIBANK").assertIsDisplayed()
        composeRule.onNodeWithText("Used by HSBC Egypt").assertIsDisplayed()
        composeRule.onNodeWithTag("sender_picker_add").assertIsNotEnabled()

        composeRule.onNodeWithTag("sender_picker_row_CIB").performClick()
        composeRule.onNodeWithTag("sender_picker_add").assertIsNotEnabled()

        composeRule.onNodeWithTag("sender_picker_row_CIBANK").performClick()
        composeRule.onNodeWithTag("sender_picker_add").assertIsEnabled()
        composeRule.onNodeWithText("Add 1 sender").assertIsDisplayed()
        composeRule.onNodeWithTag("sender_picker_add").performClick()

        composeRule.onNodeWithTag("sender_picker").assertDoesNotExist()
        composeRule.onNodeWithTag("bank_form").assertIsDisplayed()
        composeRule.onNodeWithTag("bank_sender_row_CIBANK").assertIsDisplayed()
    }

    @Test
    fun senderPickerShowsProminentDisclosureBeforeRequestingPermission() {
        var requested = false
        val holder = mutableStateOf(
            state(
                bankForm = BankFormState(bankId = "CIB", name = "CIB"),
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

    @Test
    fun senderPickerEmptyStatePointsBackToManualEntry() {
        val holder = mutableStateOf(
            state(
                bankForm = BankFormState(bankId = "CIB", name = "CIB"),
                senderPicker = SenderPickerState(),
            ),
        )
        composeRule.setContent {
            ExpensesTrackerTheme {
                ProfilesContent(
                    state = holder.value,
                    onBack = {},
                    actions = ProfilesActions(),
                )
            }
        }

        composeRule.onNodeWithTag("sender_picker_empty").assertIsDisplayed()
        composeRule.onNodeWithText("No messages in this inbox yet.").assertIsDisplayed()
        composeRule.onNodeWithText("Type the sender ID instead.").assertIsDisplayed()
    }
}
