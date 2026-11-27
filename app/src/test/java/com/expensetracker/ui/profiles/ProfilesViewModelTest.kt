package com.expensetracker.ui.profiles

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileGroupEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.ProfileDraft
import com.expensetracker.data.repository.ProfileGroupDraft
import com.expensetracker.data.repository.ProfileGroupManagementService
import com.expensetracker.data.repository.ProfileGroupRepository
import com.expensetracker.data.repository.ProfileManagementService
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.ProfileSenderOverrideRepository
import com.expensetracker.data.repository.ProfileUsageStore
import com.expensetracker.data.repository.ProfileWriteResult
import com.expensetracker.data.repository.RoomProfileUsageStore
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ingest.SmsChannelResult
import com.expensetracker.ingest.SmsChannelScan
import com.expensetracker.ingest.SmsInboxChannel
import com.expensetracker.ingest.SmsSenderDirectory
import com.expensetracker.testing.MainDispatcherRule
import com.expensetracker.ui.permissions.ReadSmsPermissionChecker
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ViewModel coverage for the Profiles list, detail, and both full-screen
 * editors, using the real repositories over an in-memory database so ordering,
 * single-sender uniqueness, type rules, setup flags, counts, route stack, and
 * delete/merge are not mocked away.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfilesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: ExpensesDatabase
    private lateinit var profiles: ProfileRepository
    private lateinit var groupRepository: ProfileGroupRepository
    private lateinit var overrides: ProfileSenderOverrideRepository
    private lateinit var groupService: ProfileGroupManagementService
    private lateinit var profileService: ProfileManagementService
    private lateinit var usageStore: ProfileUsageStore
    private lateinit var viewModel: ProfilesViewModel
    private lateinit var senderDirectory: FakeSmsSenderDirectory
    private lateinit var readPermissionChecker: FakeReadSmsPermissionChecker

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    private fun setUpRepositories(gateUsage: Boolean = false) {
        database = seededInMemoryDatabase(
            queryExecutor = Runnable::run,
            transactionExecutor = Runnable::run,
        )
        val writer = DefaultSyncOutboxWriter(
            database = database,
            outboxDao = database.outboxDao(),
            transactionDao = database.transactionDao(),
        )
        profiles = ProfileRepository(
            database = database,
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            syncOutboxWriter = writer,
        )
        val banks = BankRepository(database, database.bankDao(), database.profileGroupDao())
        groupRepository = ProfileGroupRepository(database.profileGroupDao())
        overrides = ProfileSenderOverrideRepository(database.profileSenderOverrideDao())
        profileService = ProfileManagementService(
            database = database,
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            overrideRepository = overrides,
            profileRepository = profiles,
        )
        groupService = ProfileGroupManagementService(
            database = database,
            profileGroupDao = database.profileGroupDao(),
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            overrideDao = database.profileSenderOverrideDao(),
            bankRepository = banks,
        )
        usageStore = if (gateUsage) {
            GatedUsageStore()
        } else {
            RoomProfileUsageStore(database.transactionDao())
        }
        senderDirectory = FakeSmsSenderDirectory()
        readPermissionChecker = FakeReadSmsPermissionChecker()
        viewModel = ProfilesViewModel(
            bankRepository = banks,
            profileRepository = profiles,
            profileGroupRepository = groupRepository,
            overrideRepository = overrides,
            profileService = profileService,
            groupService = groupService,
            usageStore = usageStore,
            senderDirectory = senderDirectory,
            readPermissionChecker = readPermissionChecker,
            ioDispatcher = mainDispatcherRule.testDispatcher,
        )
    }

    private fun createViewModel(): ProfilesViewModel {
        setUpRepositories()
        return viewModel
    }

    private suspend fun createGroup(
        type: ProfileGroupType = ProfileGroupType.MOBILE_WALLET,
        name: String = "Vodafone Cash",
        senders: List<String> = listOf("VODA"),
    ): String {
        val result = groupService.create(
            ProfileGroupDraft(type = type, name = name, senders = senders),
            TEST_NOW,
        )
        return (result as com.expensetracker.data.repository.ProfileGroupWriteResult.Saved).group.id
    }

    private suspend fun createWallet(
        groupId: String,
        type: ProfileType = ProfileType.WALLET,
        name: String = "Vodafone wallet",
        last4: String? = "7788",
        overrideSender: String? = null,
        billingStartDay: Int? = null,
        billingCycleDays: Int? = null,
    ): Profile {
        val result = profileService.create(
            ProfileDraft(
                type = type,
                name = name,
                bankId = null,
                last4 = last4,
                billingStartDay = billingStartDay,
                billingCycleDays = billingCycleDays,
                groupId = groupId,
                overrideSender = overrideSender,
            ),
            TEST_NOW,
        )
        return (result as ProfileWriteResult.Saved).profile
    }

    @Test
    fun listOrdersCashBanksMobileThenOtherWithSenderWalletCountAndBadges() = runTest {
        val vm = createViewModel()
        val card = requireNotNull(
            profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "4017", TEST_NOW),
        )
        val mobileGroup = createGroup()
        val wallet = createWallet(mobileGroup, overrideSender = "VODA-VIP")
        val otherGroup = createGroup(
            type = ProfileGroupType.OTHER,
            name = "Brokerage",
            senders = listOf("BROKER"),
        )
        createWallet(otherGroup, type = ProfileType.UNSPECIFIED, name = "Brokerage", last4 = null)

        advanceUntilIdle()
        val state = vm.uiState.first { !it.loading }

        assertEquals(
            listOf("Cash", "Commercial International Bank (CIB)", "HSBC Egypt", "Vodafone Cash", "Brokerage"),
            state.groups.map { it.group.name },
        )
        val cash = state.groups.first { it.group.isCash }
        assertEquals("Fresh install shows Cash with no wallets", 0, cash.walletCount)
        assertTrue(cash.senders.isEmpty())
        assertEquals("No sender ID", cash.senderLabel)

        val cib = state.groups.first { it.group.id == SeedData.bankProfileGroupId("CIB") }
        assertEquals(listOf("CIB"), cib.senders)
        assertEquals(card.id, cib.wallets.single().profile.id)
        assertTrue(cib.wallets.single().profile.needsSetup)
        assertEquals("Credit card · •••• 4017", cib.wallets.single().detail)
        assertNull(cib.wallets.single().billing)
        assertEquals(0, cib.wallets.single().transactionCount)

        val mobile = state.groups.first { it.group.id == mobileGroup }
        assertEquals(listOf("VODA"), mobile.senders)
        assertEquals(wallet.id, mobile.wallets.single().profile.id)
        assertEquals("VODA-VIP", mobile.wallets.single().overrideSender)
        assertEquals("Wallet · •••• 7788", mobile.wallets.single().detail)
    }

    @Test
    fun detailRouteOpensFromTheListAndBackReturnsToList() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()

        vm.openGroupDetail(SeedData.CASH_PROFILE_GROUP_ID)
        assertTrue(vm.uiState.value.route is ProfilesRoute.Detail)
        assertEquals(
            SeedData.CASH_PROFILE_GROUP_ID,
            (vm.uiState.value.route as ProfilesRoute.Detail).groupId,
        )

        vm.navigateBack()
        assertEquals(ProfilesRoute.List, vm.uiState.value.route)
    }

    @Test
    fun editorRouteSitsOnTopOfDetailAndBackReturnsToIt() = runTest {
        val vm = createViewModel()
        val groupId = createGroup()
        advanceUntilIdle()

        vm.openGroupDetail(groupId)
        vm.openEditGroup(groupId)
        assertTrue(vm.uiState.value.route is ProfilesRoute.ProfileEditor)
        assertNotNull(vm.uiState.value.groupForm)

        vm.navigateBack()
        assertEquals(ProfilesRoute.Detail(groupId), vm.uiState.value.route)
        assertNull(vm.uiState.value.groupForm)
    }

    @Test
    fun groupEditorCreatesAGroupWithOneSenderChosenFromTheInboxAndLandsOnDetail() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        senderDirectory.result = loaded(channel("VODA", count = 2, millis = 3_000L))

        vm.openCreateGroup()
        vm.setGroupName("  Vodafone Cash  ")
        vm.setGroupType(ProfileGroupType.MOBILE_WALLET)
        vm.openGroupSenderPicker()
        advanceUntilIdle()
        vm.toggleSenderChannel("VODA")
        vm.addSelectedSenders()
        assertEquals(
            listOf("VODA"),
            requireNotNull(vm.uiState.value.groupForm).senders,
        )
        vm.saveGroup()
        advanceUntilIdle()

        assertNull(vm.uiState.value.groupForm)
        val group = requireNotNull(
            database.profileGroupDao().listActive().firstOrNull { it.name == "Vodafone Cash" },
        )
        assertEquals(ProfilesRoute.Detail(group.id), vm.uiState.value.route)
        assertEquals(ProfileGroupType.MOBILE_WALLET, group.type)
        assertFalse(group.needsSetup)
        assertNotNull(group.bankId)
        assertEquals(
            setOf("VODA"),
            group.bankId
                ?.let { database.bankDao().sendersFor(it) }
                .orEmpty()
                .map { it.normalizedSender }
                .toSet(),
        )
    }

    @Test
    fun choosingAnotherSenderFromTheInboxReplacesTheFirstInsteadOfGrowingTheList() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        val cib = requireNotNull(database.profileGroupDao().findActiveByBankId("CIB"))
        senderDirectory.result = loaded(
            channel("CIBANK", count = 1, millis = 3_000L),
            channel("CIB-2", count = 1, millis = 2_000L),
        )

        vm.openEditGroup(cib.id)
        assertEquals(listOf("CIB"), requireNotNull(vm.uiState.value.groupForm).senders)

        vm.openGroupSenderPicker()
        advanceUntilIdle()
        vm.toggleSenderChannel("CIBANK")
        vm.addSelectedSenders()
        assertEquals(
            "A profile form never holds two senders",
            listOf("CIBANK"),
            requireNotNull(vm.uiState.value.groupForm).senders,
        )

        vm.openGroupSenderPicker()
        advanceUntilIdle()
        vm.toggleSenderChannel("CIB-2")
        vm.addSelectedSenders()
        assertEquals(
            listOf("CIB-2"),
            requireNotNull(vm.uiState.value.groupForm).senders,
        )

        vm.saveGroup()
        advanceUntilIdle()

        assertEquals(
            setOf("CIB-2"),
            requireNotNull(database.profileGroupDao().findActiveByBankId("CIB"))
                .bankId
                ?.let { database.bankDao().sendersFor(it) }
                .orEmpty()
                .map { it.normalizedSender }
                .toSet(),
        )
    }

    @Test
    fun removingTheOnlySenderSavesAProfileWithNoSender() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        val cib = requireNotNull(database.profileGroupDao().findActiveByBankId("CIB"))

        vm.openEditGroup(cib.id)
        vm.removeGroupSender("CIB")
        assertTrue(requireNotNull(vm.uiState.value.groupForm).senders.isEmpty())

        vm.saveGroup()
        advanceUntilIdle()

        val saved = requireNotNull(database.profileGroupDao().findActiveByBankId("CIB"))
        assertEquals(emptySet<String>(), saved.bankId?.let { database.bankDao().sendersFor(it) }
            .orEmpty()
            .map { it.normalizedSender }
            .toSet())
        assertEquals(ProfilesRoute.Detail(saved.id), vm.uiState.value.route)
    }

    @Test
    fun groupSenderPickerRefusesChannelsOwnedByAnotherProfile() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        senderDirectory.result = loaded(
            channel("CIB", count = 4, millis = 2_000L),
            channel("FREE", count = 1, millis = 1_000L),
        )
        vm.openCreateGroup()
        vm.setGroupName("Clash")
        vm.openGroupSenderPicker()
        advanceUntilIdle()

        val picker = requireNotNull(vm.uiState.value.senderPicker)
        val cib = picker.channels.first { it.address == "CIB" }
        assertEquals("Commercial International Bank (CIB)", cib.ownedByName)
        assertFalse("Owned channels are not selectable", cib.selectable)

        vm.toggleSenderChannel("CIB")
        assertTrue(requireNotNull(vm.uiState.value.senderPicker).selected.isEmpty())
        vm.addSelectedSenders()
        assertTrue(requireNotNull(vm.uiState.value.groupForm).senders.isEmpty())
    }

    @Test
    fun groupSenderPickerIsSingleSelectAndReplacesTheCurrentSender() = runTest {
        val vm = createViewModel()
        val groupId = createGroup(senders = listOf("VODA"))
        advanceUntilIdle()
        senderDirectory.result = loaded(
            channel("VODA", count = 2, millis = 3_000L),
            channel("VF-PAY", count = 1, millis = 2_000L),
            channel("CIB", count = 4, millis = 1_000L),
        )
        vm.openEditGroup(groupId)
        vm.openGroupSenderPicker()
        advanceUntilIdle()

        val picker = requireNotNull(vm.uiState.value.senderPicker)
        assertTrue("Profiles are single-select", picker.singleSelect)
        assertEquals(ProfilesText.PICKER_TITLE, picker.title)
        assertTrue(picker.channels.first { it.address == "VODA" }.alreadyAdded)
        val cib = picker.channels.first { it.address == "CIB" }
        assertEquals("Commercial International Bank (CIB)", cib.ownedByName)
        assertFalse(cib.selectable)

        vm.toggleSenderChannel("VF-PAY")
        vm.addSelectedSenders()

        assertNull(vm.uiState.value.senderPicker)
        assertEquals(
            listOf("VF-PAY"),
            requireNotNull(vm.uiState.value.groupForm).senders,
        )
    }

    @Test
    fun groupDeleteIsBlockedWhileWalletsExist() = runTest {
        val vm = createViewModel()
        val groupId = createGroup()
        createWallet(groupId)
        advanceUntilIdle()

        vm.openEditGroup(groupId)
        assertEquals(1, requireNotNull(vm.uiState.value.groupForm).walletCount)
        vm.deleteCurrentGroup()
        advanceUntilIdle()

        val form = requireNotNull(vm.uiState.value.groupForm)
        assertEquals(ProfilesText.groupDeleteBlocked(1), form.generalError)
        assertNotNull(database.profileGroupDao().findActive(groupId))
    }

    @Test
    fun deletingAnEmptyGroupWorksAndCashIsNeverDeleted() = runTest {
        val vm = createViewModel()
        val groupId = createGroup()
        advanceUntilIdle()

        vm.openEditGroup(groupId)
        vm.deleteCurrentGroup()
        advanceUntilIdle()
        assertNull(database.profileGroupDao().findActive(groupId))
        assertEquals(ProfilesRoute.List, vm.uiState.value.route)

        vm.openEditGroup(SeedData.CASH_PROFILE_GROUP_ID)
        vm.deleteCurrentGroup()
        advanceUntilIdle()
        assertEquals(
            "Cash cannot be deleted.",
            requireNotNull(vm.uiState.value.groupForm).generalError,
        )
        assertNotNull(database.profileGroupDao().findCash())
    }

    @Test
    fun walletEditorFiltersTypesByGroupAndValidatesNameAndLast4() = runTest {
        val vm = createViewModel()
        val bankGroup = requireNotNull(
            database.profileGroupDao().findActiveByBankId("CIB"),
        ).id
        createWallet(bankGroup, type = ProfileType.DEBIT, name = "Existing", last4 = "4017")
        advanceUntilIdle()

        vm.openCreateWallet(bankGroup)
        val form = requireNotNull(vm.uiState.value.walletForm)
        assertEquals(
            listOf(
                ProfileType.DEBIT,
                ProfileType.CREDIT,
                ProfileType.PREPAID,
                ProfileType.UNSPECIFIED,
            ),
            form.allowedTypes,
        )

        vm.saveWallet()
        advanceUntilIdle()
        assertEquals("Enter a name.", requireNotNull(vm.uiState.value.walletForm).nameError)

        vm.setWalletName("Everyday card")
        vm.setWalletLast4("12")
        vm.saveWallet()
        advanceUntilIdle()
        assertEquals(
            "Enter exactly 4 digits, or leave it blank.",
            requireNotNull(vm.uiState.value.walletForm).last4Error,
        )

        vm.setWalletLast4("4017")
        vm.saveWallet()
        advanceUntilIdle()
        assertEquals(
            "Another wallet in this profile already uses these last 4 digits.",
            requireNotNull(vm.uiState.value.walletForm).last4Error,
        )

        vm.setWalletLast4("9999")
        vm.setWalletType(ProfileType.WALLET)
        vm.saveWallet()
        advanceUntilIdle()
        assertEquals(
            "Choose a type that fits this profile.",
            requireNotNull(vm.uiState.value.walletForm).generalError,
        )

        vm.setWalletType(ProfileType.DEBIT)
        vm.saveWallet()
        advanceUntilIdle()
        assertNull(vm.uiState.value.walletForm)
        assertEquals(
            ProfilesRoute.Detail(bankGroup),
            vm.uiState.value.route,
        )
        assertNotNull(profiles.listProfiles().firstOrNull { it.name == "Everyday card" })
    }

    @Test
    fun creditWalletRowShowsTheCurrentCycleInFullDates() {
        val profile = Profile(
            id = "card",
            groupId = "profile-group-bank-CIB",
            type = ProfileType.CREDIT,
            name = "CIB 4017",
            bankId = "CIB",
            last4 = "4017",
            billingStartDay = 21,
            billingCycleDays = 31,
            autoCreated = false,
            needsSetup = false,
            createdAt = TEST_NOW,
            updatedAt = TEST_NOW,
        )

        assertEquals(
            "21 Nov 2026 - 21 Dec 2026",
            ProfileGroups.buildWalletBilling(profile, today = LocalDate.of(2026, 11, 26)),
        )
        assertEquals("Credit card · •••• 4017", ProfileGroups.buildWalletDetail(profile))
    }

    @Test
    fun creditWalletEditorSavesCycleStartAndLengthAndRejectsInvalidInput() = runTest {
        val vm = createViewModel()
        val bankGroup = requireNotNull(
            database.profileGroupDao().findActiveByBankId("CIB"),
        ).id
        advanceUntilIdle()

        vm.openCreateWallet(bankGroup)
        vm.setWalletName("Visa")
        vm.setWalletLast4("4444")
        vm.setWalletType(ProfileType.CREDIT)
        vm.setWalletBillingStartDay("32")
        vm.setWalletBillingCycleDays("61")
        vm.saveWallet()
        advanceUntilIdle()

        val invalid = requireNotNull(vm.uiState.value.walletForm)
        assertEquals(ProfilesText.CYCLE_START_REQUIRED, invalid.billingStartDayError)
        assertEquals(ProfilesText.CYCLE_LENGTH_REQUIRED, invalid.billingCycleDaysError)

        vm.setWalletBillingStartDay("21")
        vm.setWalletBillingCycleDays("31")
        vm.saveWallet()
        advanceUntilIdle()

        assertNull(vm.uiState.value.walletForm)
        val saved = profiles.listProfiles().first { it.last4 == "4444" }
        assertEquals(ProfileType.CREDIT, saved.type)
        assertEquals(21, saved.billingStartDay)
        assertEquals(31, saved.billingCycleDays)
        assertFalse(saved.needsSetup)

        vm.openEditWallet(saved.id)
        val reopened = requireNotNull(vm.uiState.value.walletForm)
        assertEquals("21", reopened.billingStartDay)
        assertEquals("31", reopened.billingCycleDays)
    }

    @Test
    fun walletCashOnlyAllowsCashTypeAndDeletesWithoutProtection() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        val cashGroup = requireNotNull(database.profileGroupDao().findCash()).id

        vm.openCreateWallet(cashGroup)
        val form = requireNotNull(vm.uiState.value.walletForm)
        assertTrue(form.isCashGroup)
        assertEquals(listOf(ProfileType.CASH), form.allowedTypes)
        assertFalse(form.supportsLast4)
        assertFalse(form.supportsOverride)
        assertFalse(form.showsBillingCycle)

        vm.setWalletName("Pocket cash")
        vm.saveWallet()
        advanceUntilIdle()

        assertNull(vm.uiState.value.walletForm)
        val saved = profiles.listProfiles().first { it.name == "Pocket cash" }
        assertEquals(ProfileType.CASH, saved.type)
        assertEquals(cashGroup, saved.groupId)
        assertNull(saved.last4)

        vm.openEditWallet(saved.id)
        vm.deleteCurrentWallet()
        advanceUntilIdle()
        assertNull(profiles.findById(saved.id))
        assertNotNull(database.profileGroupDao().findCash())
    }

    @Test
    fun multipleCashWalletsAreSupportedAndCounted() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        val cashGroup = requireNotNull(database.profileGroupDao().findCash()).id

        createWallet(cashGroup, type = ProfileType.CASH, name = "Pocket cash", last4 = null)
        createWallet(cashGroup, type = ProfileType.CASH, name = "Home cash", last4 = null)
        advanceUntilIdle()

        val cash = vm.uiState.value.groups.first { it.group.isCash }
        assertEquals(2, cash.walletCount)
        assertEquals(
            listOf("Home cash", "Pocket cash"),
            cash.wallets.map { it.profile.name },
        )
    }

    @Test
    fun walletCountsFollowTheUsageStoreLive() = runTest {
        val vm = createViewModel()
        val groupId = createGroup()
        val wallet = createWallet(groupId)
        val other = createWallet(groupId, name = "Second", last4 = "9999")
        database.transactionDao().insert(testTransaction(profileId = wallet.id))
        database.transactionDao().insert(testTransaction(profileId = wallet.id))
        database.transactionDao().insert(testTransaction(profileId = other.id))
        advanceUntilIdle()

        val rows = vm.uiState.first { !it.loading }.groups
            .first { it.group.id == groupId }.wallets
        assertEquals(2, rows.first { it.profile.id == wallet.id }.transactionCount)
        assertEquals(1, rows.first { it.profile.id == other.id }.transactionCount)
        assertEquals("2 transactions", rows.first { it.profile.id == wallet.id }.transactionCountLabel)
    }

    @Test
    fun walletOverrideShowsOnTheRowAndCanBeCleared() = runTest {
        val vm = createViewModel()
        val groupId = createGroup()
        val wallet = createWallet(groupId, overrideSender = "VODA-VIP")
        advanceUntilIdle()

        val row = vm.uiState.first { !it.loading }.groups
            .first { it.group.id == groupId }.wallets.single()
        assertEquals("VODA-VIP", row.overrideSender)

        vm.openEditWallet(wallet.id)
        assertEquals("VODA-VIP", requireNotNull(vm.uiState.value.walletForm).overrideSender)

        vm.clearOverride()
        vm.saveWallet()
        advanceUntilIdle()

        assertNull(vm.uiState.value.walletForm)
        assertNull(overrides.findForProfile(wallet.id))
        assertNull(
            vm.uiState.value.groups.first { it.group.id == groupId }
                .wallets.single().overrideSender,
        )
    }

    @Test
    fun walletSenderPickerRefusesGlobalSendersAndOtherWalletOverrides() = runTest {
        val vm = createViewModel()
        val groupId = createGroup()
        val first = createWallet(groupId, name = "First", overrideSender = "VODA-1")
        val second = createWallet(groupId, name = "Second", last4 = "9999")
        advanceUntilIdle()
        senderDirectory.result = loaded(
            channel("VODA", count = 4, millis = 3_000L),
            channel("VODA-1", count = 2, millis = 2_000L),
            channel("VODA-2", count = 1, millis = 1_000L),
        )

        vm.openEditWallet(first.id)
        vm.openWalletSenderPicker()
        advanceUntilIdle()
        val firstPicker = requireNotNull(vm.uiState.value.senderPicker)
        assertFalse(firstPicker.channels.first { it.address == "VODA" }.selectable)
        assertTrue(firstPicker.channels.first { it.address == "VODA-1" }.alreadyAdded)
        vm.toggleSenderChannel("VODA")
        vm.toggleSenderChannel("VODA-1")
        assertTrue(requireNotNull(vm.uiState.value.senderPicker).selected.isEmpty())
        assertEquals(
            "Rejected taps leave the current override alone",
            "VODA-1",
            requireNotNull(vm.uiState.value.walletForm).overrideSender,
        )
        vm.closeSenderPicker()

        vm.openEditWallet(second.id)
        vm.openWalletSenderPicker()
        advanceUntilIdle()
        val secondPicker = requireNotNull(vm.uiState.value.senderPicker)
        assertEquals(
            "First",
            secondPicker.channels.first { it.address == "VODA-1" }.ownedByName,
        )
        assertFalse(secondPicker.channels.first { it.address == "VODA-1" }.selectable)
        vm.toggleSenderChannel("VODA-1")
        vm.addSelectedSenders()
        assertNull(requireNotNull(vm.uiState.value.walletForm).overrideSender)
    }

    @Test
    fun deletingAWalletMovesTransactionsToUnassignedAndReturnsToDetail() = runTest {
        val vm = createViewModel()
        val groupId = createGroup()
        val wallet = createWallet(groupId)
        val transaction = testTransaction(profileId = wallet.id)
        database.transactionDao().insert(transaction)
        advanceUntilIdle()

        vm.openEditWallet(wallet.id)
        vm.deleteCurrentWallet()
        advanceUntilIdle()

        assertNull(vm.uiState.value.walletForm)
        assertEquals(ProfilesRoute.Detail(groupId), vm.uiState.value.route)
        assertNull(database.transactionDao().findById(transaction.id)?.profileId)
        assertNull(profiles.findById(wallet.id))
    }

    @Test
    fun mergeOnlyWorksInsideTheSameGroup() = runTest {
        val vm = createViewModel()
        val cib = requireNotNull(database.profileGroupDao().findActiveByBankId("CIB")).id
        val hsbc = requireNotNull(database.profileGroupDao().findActiveByBankId("HSBC")).id
        val source = createWallet(cib, type = ProfileType.DEBIT, name = "Old card", last4 = "1111")
        val sibling = createWallet(cib, type = ProfileType.DEBIT, name = "New card", last4 = "2222")
        val other = createWallet(hsbc, type = ProfileType.DEBIT, name = "Other card", last4 = "3333")
        advanceUntilIdle()

        vm.openEditWallet(source.id)
        vm.mergeCurrentWallet(other.id)
        advanceUntilIdle()
        assertEquals(
            "Choose another wallet in this profile.",
            requireNotNull(vm.uiState.value.walletForm).generalError,
        )
        assertNotNull(profiles.findById(source.id))

        vm.mergeCurrentWallet(sibling.id)
        advanceUntilIdle()
        assertNull(vm.uiState.value.walletForm)
        assertEquals(ProfilesRoute.Detail(cib), vm.uiState.value.route)
        assertNull(profiles.findById(source.id))
        assertNotNull(profiles.findById(sibling.id))
    }

    @Test
    fun walletSenderPickerIsSingleSelectAndSetsTheOverride() = runTest {
        val vm = createViewModel()
        val groupId = createGroup()
        val wallet = createWallet(groupId)
        advanceUntilIdle()
        senderDirectory.result = loaded(
            channel("VODA-VIP", count = 1, millis = 2_000L),
            channel("VODA-2", count = 1, millis = 1_000L),
        )
        vm.openEditWallet(wallet.id)
        vm.openWalletSenderPicker()
        advanceUntilIdle()

        val picker = requireNotNull(vm.uiState.value.senderPicker)
        assertTrue(picker.singleSelect)
        assertEquals(ProfilesText.PICKER_OVERRIDE_TITLE, picker.title)

        vm.toggleSenderChannel("VODA-VIP")
        vm.toggleSenderChannel("VODA-2")
        assertEquals(
            setOf("VODA-2"),
            requireNotNull(vm.uiState.value.senderPicker).selected,
        )
        vm.addSelectedSenders()

        assertNull(vm.uiState.value.senderPicker)
        assertEquals("VODA-2", requireNotNull(vm.uiState.value.walletForm).overrideSender)
    }

    @Test
    fun senderPickerNeedsPermissionAndScansAfterGrant() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        readPermissionChecker.granted = false
        vm.openEditGroup(requireNotNull(database.profileGroupDao().findActiveByBankId("CIB")).id)
        vm.openGroupSenderPicker()

        val waiting = requireNotNull(vm.uiState.value.senderPicker)
        assertTrue(waiting.needsPermission)
        assertFalse(waiting.loading)
        assertEquals(0, senderDirectory.calls)

        senderDirectory.result = loaded(channel("CIBANK", count = 1, millis = 2_000L))
        vm.onSenderPickerPermissionResult(true)
        advanceUntilIdle()

        val picker = requireNotNull(vm.uiState.value.senderPicker)
        assertEquals(1, senderDirectory.calls)
        assertFalse(picker.needsPermission)
        assertEquals(listOf("CIBANK"), picker.channels.map { it.address })
    }

    @Test
    fun senderPickerPermissionDenialAndFailureKeepTheEditorOpen() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        readPermissionChecker.granted = false
        vm.openEditGroup(requireNotNull(database.profileGroupDao().findActiveByBankId("CIB")).id)
        vm.openGroupSenderPicker()
        vm.onSenderPickerPermissionResult(false)

        assertTrue(requireNotNull(vm.uiState.value.senderPicker).permissionDenied)
        assertNotNull(vm.uiState.value.groupForm)

        readPermissionChecker.granted = true
        senderDirectory.result = SmsChannelResult.Failed
        vm.onSenderPickerPermissionResult(true)
        advanceUntilIdle()

        val failed = requireNotNull(vm.uiState.value.senderPicker)
        assertFalse(failed.loading)
        assertEquals(ProfilesText.PICKER_ERROR, failed.error)
        assertNotNull(vm.uiState.value.groupForm)
    }

    @Test
    fun cashAndOtherGroupsCannotOwnGlobalSendersThroughTheEditor() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        val cash = requireNotNull(database.profileGroupDao().findCash())
        vm.openEditGroup(cash.id)
        val form = requireNotNull(vm.uiState.value.groupForm)
        assertTrue(form.isCash)
        assertEquals(ProfileGroupType.CASH, form.type)
        assertTrue(form.senders.isEmpty())
        assertEquals(0, form.walletCount)
    }

    @Test
    fun deepLinkStagedBeforeLoadOpensWalletEditorWithDetailUnderneath() = runTest {
        setUpRepositories(gateUsage = true)
        val cib = requireNotNull(database.profileGroupDao().findActiveByBankId("CIB")).id
        val card = createWallet(
            cib,
            type = ProfileType.CREDIT,
            name = "CIB 4017",
            last4 = "4017",
            billingStartDay = 21,
            billingCycleDays = 31,
        )

        assertTrue("The first snapshot has not loaded yet", viewModel.uiState.value.loading)
        viewModel.openEditProfile(card.id)
        (usageStore as GatedUsageStore).release()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(
            ProfilesRoute.WalletEditor(groupId = card.groupId, profileId = card.id),
            state.route,
        )
        assertEquals(card.id, requireNotNull(state.walletForm).profileId)

        viewModel.navigateBack()
        assertEquals(ProfilesRoute.Detail(card.groupId), viewModel.uiState.value.route)
        assertNull(viewModel.uiState.value.walletForm)
    }

    @Test
    fun deepLinkToAMissingWalletFallsBackToTheList() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()

        vm.openEditProfile("profile-does-not-exist")

        assertEquals(ProfilesRoute.List, vm.uiState.value.route)
        assertNull(vm.uiState.value.walletForm)
    }

    @Test
    fun deepLinkToAGroupIdFallsBackToItsDetail() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()

        vm.openEditProfile(SeedData.CASH_PROFILE_GROUP_ID)

        assertEquals(
            ProfilesRoute.Detail(SeedData.CASH_PROFILE_GROUP_ID),
            vm.uiState.value.route,
        )
    }

    @Test
    fun profileGroupInsertForUnrelatedTypeStillAppearsInTheList() = runTest {
        val vm = createViewModel()
        database.profileGroupDao().insert(
            ProfileGroupEntity(
                id = "profile-group-other-test",
                type = ProfileGroupType.OTHER,
                name = "Other account",
                bankId = null,
                autoCreated = false,
                needsSetup = true,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )
        advanceUntilIdle()
        val state = vm.uiState.first { !it.loading }
        val other = state.groups.first { it.group.id == "profile-group-other-test" }
        assertTrue(other.group.needsSetup)
        assertEquals("Other", other.typeLabel)
    }

    private fun channel(address: String, count: Int, millis: Long): SmsInboxChannel =
        SmsInboxChannel(
            address = address,
            normalizedAddress = SeedData.normalizeSender(address),
            messageCount = count,
            lastReceivedAt = Instant.ofEpochMilli(millis),
        )

    private fun loaded(vararg channels: SmsInboxChannel): SmsChannelResult =
        SmsChannelResult.Loaded(
            SmsChannelScan(
                channels = channels.toList(),
                scanned = channels.size,
                truncated = false,
            ),
        )
}

private class FakeSmsSenderDirectory : SmsSenderDirectory {
    var result: SmsChannelResult = SmsChannelResult.Loaded(
        SmsChannelScan(emptyList(), scanned = 0, truncated = false),
    )
    var calls: Int = 0
        private set

    override suspend fun listChannels(limit: Int, since: Instant?): SmsChannelResult {
        calls += 1
        return result
    }
}

private class FakeReadSmsPermissionChecker(
    var granted: Boolean = true,
) : ReadSmsPermissionChecker {
    override fun isGranted(): Boolean = granted
}

/** Holds the first snapshot until [release], so deep-link staging is testable. */
private class GatedUsageStore : ProfileUsageStore {
    private val usage = MutableStateFlow<Map<String, Int>?>(null)

    override fun observeUsage(): Flow<Map<String, Int>> = usage.filterNotNull()

    fun release() {
        usage.value = emptyMap()
    }
}
