package com.expensetracker.ui.profiles

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.repository.BankManagementService
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.ProfileManagementService
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.ProfileWriteResult
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.ingest.SmsChannelResult
import com.expensetracker.ingest.SmsChannelScan
import com.expensetracker.ingest.SmsInboxChannel
import com.expensetracker.ingest.SmsSenderDirectory
import com.expensetracker.testing.MainDispatcherRule
import com.expensetracker.ui.permissions.ReadSmsPermissionChecker
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
 * ViewModel coverage for the Banks & profiles list and both editors, using the
 * real repositories over an in-memory database so status flags and validation
 * are not mocked away.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfilesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: ExpensesDatabase
    private lateinit var profiles: ProfileRepository
    private lateinit var viewModel: ProfilesViewModel
    private lateinit var senderDirectory: FakeSmsSenderDirectory
    private lateinit var readPermissionChecker: FakeReadSmsPermissionChecker

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    private fun createViewModel(): ProfilesViewModel {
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
        val profileService = ProfileManagementService(
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            profileRepository = profiles,
        )
        val bankService = BankManagementService(
            database = database,
            bankDao = database.bankDao(),
            profileDao = database.profileDao(),
        )
        senderDirectory = FakeSmsSenderDirectory()
        readPermissionChecker = FakeReadSmsPermissionChecker()
        return ProfilesViewModel(
            bankRepository = BankRepository(
                database,
                database.bankDao(),
                database.profileGroupDao(),
            ),
            profileRepository = profiles,
            profileService = profileService,
            bankService = bankService,
            transactionDao = database.transactionDao(),
            senderDirectory = senderDirectory,
            readPermissionChecker = readPermissionChecker,
            ioDispatcher = mainDispatcherRule.testDispatcher,
        ).also { viewModel = it }
    }

    @Test
    fun listShowsCashBanksAutoCreatedBadgesAndUnassignedSummary() = runTest {
        val vm = createViewModel()
        val profile = requireNotNull(
            profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "4017", TEST_NOW),
        )
        database.transactionDao().insert(testTransaction(profileId = null))

        advanceUntilIdle()
        val state = vm.uiState.first { !it.loading }

        assertEquals(listOf("cash", "bank_CIB", "bank_HSBC"), state.groups.map { it.key })
        val cib = requireNotNull(state.groups.first { it.key == "bank_CIB" }.bank)
        assertEquals(listOf("CIB"), cib.senders)
        assertEquals(1, cib.profileCount)
        assertFalse("the seeded bank is not auto-created", cib.bank.autoCreated)
        assertFalse(cib.bank.needsSetup)

        val row = state.groups.first { it.key == "bank_CIB" }.rows.single()
        assertEquals(profile.id, row.profile.id)
        assertTrue(row.profile.autoCreated)
        assertTrue(row.profile.needsSetup)
        assertEquals("Credit card · •••• 4017", row.detail)
        assertEquals(1, state.unassignedCount)
        assertEquals("Built-in profile", state.groups.first().rows.single().detail)
    }

    @Test
    fun createValidationIsInlineAndSuccessfulSaveClearsTheForm() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()

        vm.openCreateProfile()
        vm.setType(ProfileType.WALLET)
        vm.saveProfile()
        advanceUntilIdle()

        val invalid = requireNotNull(vm.uiState.value.profileForm)
        assertEquals("Enter a name.", invalid.nameError)
        assertNull(invalid.generalError)

        vm.setName("Vodafone wallet")
        vm.setBank("CIB")
        vm.setLast4("12")
        vm.saveProfile()
        advanceUntilIdle()
        assertEquals(
            "Enter exactly 4 digits, or leave it blank.",
            requireNotNull(vm.uiState.value.profileForm).last4Error,
        )

        vm.setLast4("1234")
        vm.saveProfile()
        advanceUntilIdle()

        assertNull(vm.uiState.value.profileForm)
        assertFalse(vm.uiState.value.saving)
        val saved = profiles.listProfiles().first { it.name == "Vodafone wallet" }
        assertEquals(ProfileType.WALLET, saved.type)
        assertEquals("CIB", saved.bankId)
        assertEquals("1234", saved.last4)
        assertFalse(saved.needsSetup)
    }

    @Test
    fun editPrefillsAndDeleteRemovesTheProfile() = runTest {
        val vm = createViewModel()
        val created = (vm.profileServiceForTest()).create(
            com.expensetracker.data.repository.ProfileDraft(
                type = ProfileType.CREDIT,
                name = "Travel card",
                bankId = "CIB",
                last4 = "8899",
                closingDay = 20,
                dueDay = 15,
            ),
            TEST_NOW,
        ) as ProfileWriteResult.Saved

        advanceUntilIdle()
        vm.openEditProfile(created.profile.id)

        val form = requireNotNull(vm.uiState.value.profileForm)
        assertEquals("Travel card", form.name)
        assertEquals(ProfileType.CREDIT, form.type)
        assertEquals("8899", form.last4)
        assertEquals("20", form.closingDay)
        assertEquals("15", form.dueDay)
        assertFalse(form.isCash)

        vm.deleteCurrentProfile()
        advanceUntilIdle()

        assertNull(vm.uiState.value.profileForm)
        assertNull(profiles.findById(created.profile.id))
    }

    @Test
    fun mergeCurrentProfileMovesToTheChosenTarget() = runTest {
        val vm = createViewModel()
        val service = vm.profileServiceForTest()
        val source = (service.create(
            com.expensetracker.data.repository.ProfileDraft(
                type = ProfileType.DEBIT,
                name = "Old card",
                bankId = "CIB",
                last4 = "1111",
                closingDay = null,
                dueDay = null,
            ),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val target = (service.create(
            com.expensetracker.data.repository.ProfileDraft(
                type = ProfileType.DEBIT,
                name = "New card",
                bankId = "CIB",
                last4 = "2222",
                closingDay = null,
                dueDay = null,
            ),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile

        advanceUntilIdle()
        vm.openEditProfile(source.id)
        vm.mergeCurrentProfile(target.id)
        advanceUntilIdle()

        assertNull(vm.uiState.value.profileForm)
        assertNull(profiles.findById(source.id))
        assertNotNull(profiles.findById(target.id))
    }

    @Test
    fun bankEditorRejectsDuplicateSenderAndBlocksDeleteWithProfiles() = runTest {
        val vm = createViewModel()
        val bank = BankRepository(database, database.bankDao(), database.profileGroupDao())
            .ensureAutoCreatedBank("VODA", TEST_NOW)
        requireNotNull(
            profiles.findOrCreateForBank(bank.id, ProfileType.WALLET, "1111", TEST_NOW),
        )

        advanceUntilIdle()
        vm.openEditBank(bank.id)
        val form = requireNotNull(vm.uiState.value.bankForm)
        assertEquals(1, form.profileCount)
        assertEquals(listOf("VODA"), form.senders)

        vm.setSenderInput("voda")
        vm.addSender()
        assertEquals(
            "This sender ID is already in the list.",
            requireNotNull(vm.uiState.value.bankForm).senderError,
        )

        vm.deleteCurrentBank()
        advanceUntilIdle()
        val generalError = requireNotNull(vm.uiState.value.bankForm).generalError
        assertTrue(generalError?.startsWith("This bank has 1 profile.") == true)
        assertNotNull(
            BankRepository(database, database.bankDao(), database.profileGroupDao())
                .findById(bank.id),
        )
    }

    @Test
    fun bankSaveClearsNeedsSetupAndKeepsSenderIdsNormalized() = runTest {
        val vm = createViewModel()
        val bank = BankRepository(database, database.bankDao(), database.profileGroupDao())
            .ensureAutoCreatedBank("VODA", TEST_NOW)

        advanceUntilIdle()
        vm.openEditBank(bank.id)
        vm.setBankName("Vodafone Cash")
        vm.setSenderInput("vf-cash")
        vm.addSender()
        vm.saveBank()
        advanceUntilIdle()

        assertNull(vm.uiState.value.bankForm)
        val saved = requireNotNull(
            BankRepository(database, database.bankDao(), database.profileGroupDao())
                .findById(bank.id),
        )
        assertEquals("Vodafone Cash", saved.name)
        assertFalse(saved.needsSetup)
        assertTrue(saved.autoCreated)
        assertEquals(
            listOf("VODA", "vf-cash"),
            BankRepository(database, database.bankDao(), database.profileGroupDao())
                .sendersFor(bank.id).map { it.sender },
        )
    }

    @Test
    fun senderPickerNeedsPermissionAndScansAfterGrant() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        readPermissionChecker.granted = false
        vm.openEditBank("CIB")
        vm.openSenderPicker()

        val waiting = requireNotNull(vm.uiState.value.senderPicker)
        assertTrue(waiting.needsPermission)
        assertFalse(waiting.loading)
        assertEquals(0, senderDirectory.calls)

        senderDirectory.result = loaded(
            channel("CIB", count = 2, millis = 3_000L),
            channel("CIBANK", count = 1, millis = 2_000L),
        )
        vm.onSenderPickerPermissionResult(true)
        advanceUntilIdle()

        val picker = requireNotNull(vm.uiState.value.senderPicker)
        assertEquals(1, senderDirectory.calls)
        assertFalse(picker.loading)
        assertFalse(picker.needsPermission)
        assertEquals(listOf("CIB", "CIBANK"), picker.channels.map { it.address })
        assertTrue(picker.channels.first { it.address == "CIB" }.alreadyOnThisBank)
        assertTrue(picker.channels.first { it.address == "CIBANK" }.selectable)
    }

    @Test
    fun senderPickerRecordsPermissionDenialAndKeepsTheEditorOpen() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        readPermissionChecker.granted = false
        vm.openEditBank("CIB")
        vm.openSenderPicker()

        vm.onSenderPickerPermissionResult(false)

        val picker = requireNotNull(vm.uiState.value.senderPicker)
        assertTrue(picker.permissionDenied)
        assertFalse(picker.loading)
        assertEquals(0, senderDirectory.calls)
        assertNotNull(vm.uiState.value.bankForm)
    }

    @Test
    fun senderPickerBlocksChannelsOwnedByOtherBanks() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        senderDirectory.result = loaded(
            channel("CIB", count = 1, millis = 1_000L),
            channel("HSBC", count = 1, millis = 2_000L),
        )
        vm.openEditBank("CIB")
        vm.openSenderPicker()
        advanceUntilIdle()

        val picker = requireNotNull(vm.uiState.value.senderPicker)
        val hsbc = picker.channels.first { it.address == "HSBC" }
        assertEquals("HSBC Egypt", hsbc.ownedByBankName)
        assertFalse(hsbc.selectable)

        vm.toggleSenderChannel("HSBC")
        assertTrue(requireNotNull(vm.uiState.value.senderPicker).selected.isEmpty())
    }

    @Test
    fun senderPickerAddsSelectedChannelsWithoutDuplicates() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        senderDirectory.result = loaded(
            channel("CIB", count = 3, millis = 3_000L),
            channel("CIBANK", count = 1, millis = 1_000L),
        )
        vm.openEditBank("CIB")
        vm.openSenderPicker()
        advanceUntilIdle()

        vm.toggleSenderChannel("CIB")
        vm.toggleSenderChannel("CIBANK")

        val picker = requireNotNull(vm.uiState.value.senderPicker)
        assertEquals(setOf("CIBANK"), picker.selected)
        assertEquals(1, picker.selectedCount)

        vm.setSenderQuery("bank")
        assertEquals(
            listOf("CIBANK"),
            requireNotNull(vm.uiState.value.senderPicker).visibleChannels.map { it.address },
        )
        vm.setSenderQuery("")

        vm.addSelectedSenders()

        assertNull(vm.uiState.value.senderPicker)
        assertEquals(
            listOf("CIB", "CIBANK"),
            requireNotNull(vm.uiState.value.bankForm).senders,
        )
    }

    @Test
    fun senderPickerFailureLeavesTheEditorUsable() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        senderDirectory.result = SmsChannelResult.Failed
        vm.openEditBank("CIB")
        vm.openSenderPicker()
        advanceUntilIdle()

        val picker = requireNotNull(vm.uiState.value.senderPicker)
        assertFalse(picker.loading)
        assertEquals(ProfilesText.PICKER_ERROR, picker.error)
        assertNotNull(vm.uiState.value.bankForm)

        vm.closeSenderPicker()

        assertNull(vm.uiState.value.senderPicker)
        assertNotNull(vm.uiState.value.bankForm)
    }

    /** The ViewModel owns a private service; tests drive creation with a local one. */
    private fun ProfilesViewModel.profileServiceForTest(): ProfileManagementService =
        ProfileManagementService(
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            profileRepository = profiles,
        )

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
