package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Integration coverage for the T09 management services. Room, SQLCipher-free
 * in-memory storage, and the real outbox writer are used so merge/delete
 * re-queueing is exercised end to end.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfileManagementServiceTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var profiles: ProfileRepository
    private lateinit var banks: BankRepository
    private lateinit var overrides: ProfileSenderOverrideRepository
    private lateinit var profileService: ProfileManagementService
    private lateinit var bankService: BankManagementService

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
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
        banks = BankRepository(database, database.bankDao(), database.profileGroupDao())
        overrides = ProfileSenderOverrideRepository(database.profileSenderOverrideDao())
        profileService = ProfileManagementService(
            database = database,
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            overrideRepository = overrides,
            profileRepository = profiles,
        )
        bankService = BankManagementService(
            database = database,
            bankDao = database.bankDao(),
            profileDao = database.profileDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun draft(
        type: ProfileType = ProfileType.DEBIT,
        name: String = "Everyday card",
        bankId: String? = "CIB",
        last4: String? = "4017",
        billingStartDay: Int? = null,
        billingCycleDays: Int? = null,
        groupId: String? = null,
        overrideSender: String? = null,
    ) = ProfileDraft(
        type = type,
        name = name,
        bankId = bankId,
        last4 = last4,
        billingStartDay = billingStartDay,
        billingCycleDays = billingCycleDays,
        groupId = groupId,
        overrideSender = overrideSender,
    )

    @Test
    fun createDerivesSetupFlagAndQueuesTheProfile() = runBlocking {
        val saved = profileService.create(
            draft(type = ProfileType.UNSPECIFIED, name = "  Salary account  "),
            TEST_NOW,
        )
        val profile = (saved as ProfileWriteResult.Saved).profile

        assertEquals("Salary account", profile.name)
        assertEquals(ProfileType.UNSPECIFIED, profile.type)
        assertFalse(profile.autoCreated)
        assertTrue("UNSPECIFIED is incomplete", profile.needsSetup)
        assertNotNull(
            database.outboxDao().findByEntity(OutboxEntityType.PROFILE, profile.id),
        )

        val duplicate = profileService.create(draft(type = ProfileType.DEBIT), TEST_NOW)
        assertEquals(
            listOf(ProfileValidationError.DUPLICATE_LAST4),
            (duplicate as ProfileWriteResult.Invalid).errors,
        )

        val blank = profileService.create(draft(name = "   ", last4 = null), TEST_NOW)
        assertTrue(
            (blank as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.NAME_REQUIRED),
        )

        val shortLast4 = profileService.create(
            draft(bankId = "CIB", last4 = "12"),
            TEST_NOW,
        )
        assertEquals(
            listOf(ProfileValidationError.LAST4_INVALID),
            (shortLast4 as ProfileWriteResult.Invalid).errors,
        )

        val cashType = profileService.create(draft(type = ProfileType.CASH), TEST_NOW)
        assertTrue(
            (cashType as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.TYPE_INVALID),
        )

        val missingBank = profileService.create(draft(bankId = "NOPE"), TEST_NOW)
        assertEquals(
            listOf(ProfileValidationError.BANK_NOT_FOUND),
            (missingBank as ProfileWriteResult.Invalid).errors,
        )
    }

    @Test
    fun creditCycleInputsAreValidatedAndOnlyApplyToCredit() = runBlocking {
        val missingBoth = profileService.create(
            draft(
                type = ProfileType.CREDIT,
                last4 = "1111",
            ),
            TEST_NOW,
        )
        assertEquals(
            listOf(
                ProfileValidationError.CYCLE_START_DAY_INVALID,
                ProfileValidationError.CYCLE_LENGTH_INVALID,
            ),
            (missingBoth as ProfileWriteResult.Invalid).errors,
        )

        val missingLength = profileService.create(
            draft(
                type = ProfileType.CREDIT,
                last4 = "2222",
                billingStartDay = 21,
            ),
            TEST_NOW,
        )
        assertEquals(
            listOf(ProfileValidationError.CYCLE_LENGTH_INVALID),
            (missingLength as ProfileWriteResult.Invalid).errors,
        )

        val outOfRange = profileService.create(
            draft(
                type = ProfileType.CREDIT,
                last4 = "4444",
                billingStartDay = 32,
                billingCycleDays = 61,
            ),
            TEST_NOW,
        )
        assertEquals(
            listOf(
                ProfileValidationError.CYCLE_START_DAY_INVALID,
                ProfileValidationError.CYCLE_LENGTH_INVALID,
            ),
            (outOfRange as ProfileWriteResult.Invalid).errors,
        )

        val debitWithCycle = profileService.create(
            draft(
                type = ProfileType.DEBIT,
                last4 = "3333",
                billingStartDay = 21,
                billingCycleDays = 31,
            ),
            TEST_NOW,
        )
        val profile = (debitWithCycle as ProfileWriteResult.Saved).profile
        assertNull(profile.billingStartDay)
        assertNull(profile.billingCycleDays)
    }

    @Test
    fun updateClearsNeedsSetupOnlyWhenReadinessRulesPass() = runBlocking {
        val created = requireNotNull(
            profiles.findOrCreateForBank("CIB", ProfileType.UNSPECIFIED, "4017", TEST_NOW),
        )
        assertTrue(created.needsSetup)

        // Type alone is enough for a debit card.
        val debit = profileService.update(
            created.id,
            draft(type = ProfileType.DEBIT),
            TEST_NOW.plusSeconds(10),
        )
        val debitProfile = (debit as ProfileWriteResult.Saved).profile
        assertFalse(debitProfile.needsSetup)
        assertTrue("auto-created history is kept", debitProfile.autoCreated)

        // Credit needs both cycle inputs; an incomplete edit is rejected.
        val creditIncomplete = profileService.update(
            created.id,
            draft(type = ProfileType.CREDIT, last4 = "4017"),
            TEST_NOW.plusSeconds(20),
        )
        assertEquals(
            listOf(
                ProfileValidationError.CYCLE_START_DAY_INVALID,
                ProfileValidationError.CYCLE_LENGTH_INVALID,
            ),
            (creditIncomplete as ProfileWriteResult.Invalid).errors,
        )

        val creditComplete = profileService.update(
            created.id,
            draft(
                type = ProfileType.CREDIT,
                last4 = "4017",
                billingStartDay = 21,
                billingCycleDays = 31,
            ),
            TEST_NOW.plusSeconds(30),
        )
        val complete = (creditComplete as ProfileWriteResult.Saved).profile
        assertFalse(complete.needsSetup)
        assertEquals(21, complete.billingStartDay)
        assertEquals(31, complete.billingCycleDays)
    }

    @Test
    fun changedLast4IsANewCardAndDuplicateIsRejected() = runBlocking {
        val first = (profileService.create(draft(last4 = "4017"), TEST_NOW) as
            ProfileWriteResult.Saved).profile
        val second = (profileService.create(
            draft(name = "Second card", last4 = "9999"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile

        val duplicate = profileService.update(
            second.id,
            draft(name = "Second card", last4 = "4017"),
            TEST_NOW.plusSeconds(10),
        )
        assertEquals(
            listOf(ProfileValidationError.DUPLICATE_LAST4),
            (duplicate as ProfileWriteResult.Invalid).errors,
        )

        val changed = profileService.update(
            second.id,
            draft(name = "Replacement card", last4 = "5555"),
            TEST_NOW.plusSeconds(20),
        )
        val replacement = (changed as ProfileWriteResult.Saved).profile
        assertEquals(second.id, replacement.id)
        assertEquals("5555", replacement.last4)
        assertEquals("No merge is suggested or performed", 2, profiles.count())
        assertNotNull(profiles.findById(first.id))
    }

    @Test
    fun cashWalletsCanOnlyBeRenamedAndCannotBeMerged() = runBlocking {
        val cash = createCashWallet()
        val other = (profileService.create(draft(last4 = "4017"), TEST_NOW) as
            ProfileWriteResult.Saved).profile

        val renamed = profileService.update(
            cash.id,
            draft(type = ProfileType.CREDIT, name = "Pocket cash", last4 = "9999"),
            TEST_NOW.plusSeconds(10),
        )
        val savedCash = (renamed as ProfileWriteResult.Saved).profile
        assertEquals("Pocket cash", savedCash.name)
        assertEquals(ProfileType.CASH, savedCash.type)
        assertNull(savedCash.bankId)
        assertNull(savedCash.last4)
        assertFalse(savedCash.needsSetup)

        assertEquals(0, profileService.merge(cash.id, other.id, TEST_NOW))
        assertEquals(0, profileService.merge(other.id, cash.id, TEST_NOW))
        assertNotNull(profiles.findById(cash.id))
        assertEquals(other.id, profiles.findById(other.id)?.id)
    }

    @Test
    fun mergeMovesTransactionsAndRequeuesBothProfilesAndRows() = runBlocking {
        val source = (profileService.create(
            draft(name = "Old card", last4 = "1111"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val target = (profileService.create(
            draft(name = "New card", last4 = "2222"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val moved = testTransaction(profileId = source.id)
        val untouched = testTransaction(profileId = target.id)
        database.transactionDao().insert(moved)
        database.transactionDao().insert(untouched)

        assertEquals(1, profileService.merge(source.id, target.id, TEST_NOW.plusSeconds(30)))

        assertEquals(target.id, database.transactionDao().findById(moved.id)?.profileId)
        assertNull(profiles.findById(source.id))
        assertNotNull(database.profileDao().findById(source.id)?.deletedAt)

        assertEquals(
            OutboxState.PENDING,
            database.outboxDao().findByEntity(OutboxEntityType.PROFILE, source.id)?.state,
        )
        assertEquals(
            OutboxState.PENDING,
            database.outboxDao().findByEntity(OutboxEntityType.PROFILE, target.id)?.state,
        )
        assertEquals(
            OutboxState.PENDING,
            database.outboxDao().findByEntity(OutboxEntityType.TRANSACTION, moved.id)?.state,
        )
    }

    @Test
    fun deleteMovesTransactionsToUnassignedAndRequeuesThem() = runBlocking {
        val profile = (profileService.create(
            draft(name = "Old card", last4 = "1111"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val transaction = testTransaction(profileId = profile.id)
        database.transactionDao().insert(transaction)

        assertEquals(
            1,
            profileService.deleteToUnassigned(profile.id, TEST_NOW.plusSeconds(30)),
        )

        assertNull(database.transactionDao().findById(transaction.id)?.profileId)
        assertNull(profiles.findById(profile.id))
        assertEquals(
            OutboxState.PENDING,
            database.outboxDao().findByEntity(OutboxEntityType.PROFILE, profile.id)?.state,
        )
        assertEquals(
            OutboxState.PENDING,
            database.outboxDao()
                .findByEntity(OutboxEntityType.TRANSACTION, transaction.id)?.state,
        )
    }

    @Test
    fun bankEditUpdatesNameAndSenderIdsAndClearsNeedsSetup() = runBlocking {
        val bank = banks.ensureAutoCreatedBank("VODA", TEST_NOW)
        assertTrue(bank.needsSetup)

        val result = bankService.save(
            bankId = bank.id,
            draft = BankDraft(
                name = "  Vodafone Cash  ",
                senders = listOf("VODA", "vf-cash"),
            ),
            now = TEST_NOW.plusSeconds(10),
        )
        val saved = result as BankWriteResult.Saved
        assertEquals("Vodafone Cash", saved.bank.name)
        assertTrue(saved.bank.autoCreated)
        assertFalse(saved.bank.needsSetup)
        assertEquals(listOf("VODA", "vf-cash"), saved.senders.map { it.sender })

        val again = bankService.save(
            bankId = bank.id,
            draft = BankDraft(name = "Vodafone Cash", senders = listOf("VODA")),
            now = TEST_NOW.plusSeconds(20),
        )
        assertEquals(listOf("VODA"), (again as BankWriteResult.Saved).senders.map { it.sender })
        assertEquals(
            listOf("VODA"),
            banks.sendersFor(bank.id).map { it.sender },
        )
    }

    @Test
    fun bankSenderValidationRejectsBlankNameAndCrossBankDuplicates() = runBlocking {
        val blank = bankService.save(
            "CIB",
            BankDraft(name = "   ", senders = listOf("CIB")),
            TEST_NOW,
        )
        assertEquals(
            listOf(BankValidationError.NAME_REQUIRED),
            (blank as BankWriteResult.Invalid).errors,
        )

        val duplicateInList = bankService.save(
            "CIB",
            BankDraft(name = "CIB", senders = listOf("cib", " CIB ")),
            TEST_NOW,
        )
        assertTrue(
            (duplicateInList as BankWriteResult.Invalid).errors
                .contains(BankValidationError.DUPLICATE_SENDER),
        )

        val ownedByOther = bankService.save(
            "CIB",
            BankDraft(name = "CIB", senders = listOf("CIB", "HSBC")),
            TEST_NOW,
        )
        val conflict = ownedByOther as BankWriteResult.Invalid
        assertTrue(conflict.errors.contains(BankValidationError.SENDER_OWNED_BY_OTHER))
        assertEquals("HSBC", conflict.sender)
        assertEquals("HSBC Egypt", conflict.owningBankName)
    }

    @Test
    fun bankDeleteIsBlockedByLiveProfilesAndReleasesSendersOnceEmpty() = runBlocking {
        val bank = banks.ensureAutoCreatedBank("VODA", TEST_NOW)
        val profile = requireNotNull(
            profiles.findOrCreateForBank(bank.id, ProfileType.WALLET, "1111", TEST_NOW),
        )

        val blocked = bankService.delete(bank.id, TEST_NOW.plusSeconds(10))
        assertEquals(BankDeleteResult.Blocked(1), blocked)
        assertNotNull(banks.findById(bank.id))
        assertNotNull(banks.findBySender("VODA"))

        assertEquals(0, profiles.deleteToUnassigned(profile.id, TEST_NOW.plusSeconds(20)))
        // The profile had no transactions; delete still removes the row.
        assertEquals(BankDeleteResult.Deleted, bankService.delete(bank.id, TEST_NOW.plusSeconds(30)))

        assertNull(banks.findBySender("VODA"))
        assertTrue(banks.listBanks().none { it.id == bank.id })
        assertTrue(banks.sendersFor(bank.id).isEmpty())

        val recreated = banks.ensureAutoCreatedBank("VODA", TEST_NOW.plusSeconds(40))
        assertFalse(bank.id == recreated.id)
        assertEquals("VODA", recreated.name)
        assertEquals(
            listOf("VODA"),
            banks.sendersFor(recreated.id).map { it.sender },
        )
    }

    @Test
    fun walletTypeMustFitItsProfileGroup() = runBlocking {
        val cashGroup = requireNotNull(database.profileGroupDao().findCash()).id
        val cashDebit = profileService.create(
            draft(type = ProfileType.DEBIT, groupId = cashGroup, bankId = null, last4 = "1111"),
            TEST_NOW,
        )
        assertTrue(
            (cashDebit as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.TYPE_NOT_ALLOWED),
        )

        val extraCash = profileService.create(
            draft(
                type = ProfileType.CASH,
                name = "Pocket cash",
                groupId = cashGroup,
                bankId = null,
                last4 = null,
            ),
            TEST_NOW,
        )
        val cashWallet = (extraCash as ProfileWriteResult.Saved).profile
        assertEquals(ProfileType.CASH, cashWallet.type)
        assertEquals(cashGroup, cashWallet.groupId)
        assertNull(cashWallet.bankId)

        val cibGroup = requireNotNull(
            database.profileGroupDao().findActiveByBankId("CIB"),
        ).id
        val bankWallet = profileService.create(
            draft(type = ProfileType.WALLET, groupId = cibGroup, bankId = null, last4 = "2222"),
            TEST_NOW,
        )
        assertTrue(
            (bankWallet as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.TYPE_NOT_ALLOWED),
        )

        val mobileGroup = "profile-group-mobile-test"
        database.profileGroupDao().insert(
            com.expensetracker.data.local.ProfileGroupEntity(
                id = mobileGroup,
                type = com.expensetracker.domain.model.ProfileGroupType.MOBILE_WALLET,
                name = "Vodafone Cash",
                bankId = null,
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )
        listOf(ProfileType.WALLET, ProfileType.PREPAID, ProfileType.UNSPECIFIED).forEachIndexed {
                index,
                type,
            ->
            val saved = profileService.create(
                draft(
                    type = type,
                    name = "Mobile $type",
                    groupId = mobileGroup,
                    bankId = null,
                    last4 = "300$index",
                ),
                TEST_NOW,
            )
            assertTrue("$type should fit a mobile wallet", saved is ProfileWriteResult.Saved)
        }
        val mobileDebit = profileService.create(
            draft(type = ProfileType.DEBIT, groupId = mobileGroup, bankId = null, last4 = "3999"),
            TEST_NOW,
        )
        assertTrue(
            (mobileDebit as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.TYPE_NOT_ALLOWED),
        )
    }

    @Test
    fun last4IsUniquePerGroupAndMergeStaysInsideTheGroup() = runBlocking {
        val cib = (profileService.create(
            draft(name = "CIB card", bankId = "CIB", last4 = "4017"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val hsbc = (profileService.create(
            draft(name = "HSBC card", bankId = "HSBC", last4 = "4017"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        assertNotNull(hsbc)

        val duplicate = profileService.create(
            draft(name = "CIB duplicate", bankId = "CIB", last4 = "4017"),
            TEST_NOW,
        )
        assertEquals(
            listOf(ProfileValidationError.DUPLICATE_LAST4),
            (duplicate as ProfileWriteResult.Invalid).errors,
        )

        val sibling = (profileService.create(
            draft(name = "CIB travel", bankId = "CIB", last4 = "2222"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile

        assertEquals("Other group is not a merge target", 0, profileService.merge(cib.id, hsbc.id))
        assertNotNull(profiles.findById(cib.id))
        assertNotNull(profiles.findById(hsbc.id))

        assertEquals(0, profileService.merge(cib.id, sibling.id, TEST_NOW.plusSeconds(30)))
        assertNull(profiles.findById(cib.id))
        assertNotNull(profiles.findById(sibling.id))
    }

    @Test
    fun overrideFollowsUniquenessAndGroupRules() = runBlocking {
        val mobileGroup = "profile-group-mobile-override"
        database.profileGroupDao().insert(
            com.expensetracker.data.local.ProfileGroupEntity(
                id = mobileGroup,
                type = com.expensetracker.domain.model.ProfileGroupType.MOBILE_WALLET,
                name = "Vodafone Cash",
                bankId = null,
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )

        val first = (profileService.create(
            draft(
                type = ProfileType.WALLET,
                name = "Vodafone wallet",
                groupId = mobileGroup,
                bankId = null,
                last4 = null,
                overrideSender = "VODA-VIP",
            ),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        assertEquals("VODA-VIP", overrides.findForProfile(first.id)?.sender)

        val duplicateOverride = profileService.create(
            draft(
                type = ProfileType.WALLET,
                name = "Second wallet",
                groupId = mobileGroup,
                bankId = null,
                last4 = null,
                overrideSender = "voda-vip",
            ),
            TEST_NOW,
        )
        assertTrue(
            (duplicateOverride as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.OVERRIDE_OWNED_BY_WALLET),
        )

        val cleared = profileService.update(
            first.id,
            draft(
                type = ProfileType.WALLET,
                name = "Vodafone wallet",
                groupId = mobileGroup,
                bankId = null,
                last4 = null,
                overrideSender = null,
            ),
            TEST_NOW.plusSeconds(10),
        )
        assertTrue(cleared is ProfileWriteResult.Saved)
        assertNull(overrides.findForProfile(first.id))

        database.bankDao().insertSender(
            com.expensetracker.data.local.BankSenderEntity(
                bankId = "CIB",
                sender = "CIB-VIP",
                normalizedSender = "CIB-VIP",
            ),
        )
        val cibGroup = requireNotNull(
            database.profileGroupDao().findActiveByBankId("CIB"),
        ).id
        val globalConflict = profileService.create(
            draft(
                type = ProfileType.DEBIT,
                name = "CIB card",
                groupId = cibGroup,
                bankId = null,
                last4 = "4040",
                overrideSender = "CIB-VIP",
            ),
            TEST_NOW,
        )
        assertTrue(
            (globalConflict as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.OVERRIDE_IS_GLOBAL_SENDER),
        )

        val cashGroup = requireNotNull(database.profileGroupDao().findCash()).id
        val cashOverride = profileService.create(
            draft(
                type = ProfileType.CASH,
                name = "Pocket cash",
                groupId = cashGroup,
                bankId = null,
                last4 = null,
                overrideSender = "CASH-VIP",
            ),
            TEST_NOW,
        )
        assertTrue(
            (cashOverride as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.OVERRIDE_NOT_ALLOWED),
        )
    }

    @Test
    fun cashGroupSupportsMultipleWalletsAndTheLastWalletIsDeletable() = runBlocking {
        val cashGroup = requireNotNull(database.profileGroupDao().findCash()).id
        val first = (profileService.create(
            draft(
                type = ProfileType.CASH,
                name = "Pocket cash",
                groupId = cashGroup,
                bankId = null,
                last4 = null,
            ),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val second = (profileService.create(
            draft(
                type = ProfileType.CASH,
                name = "Second cash",
                groupId = cashGroup,
                bankId = null,
                last4 = null,
            ),
            TEST_NOW.plusSeconds(5),
        ) as ProfileWriteResult.Saved).profile
        assertEquals(ProfileType.CASH, first.type)
        assertEquals(ProfileType.CASH, second.type)
        assertEquals(2, profiles.listProfilesForGroup(cashGroup).size)

        val transaction = testTransaction(profileId = first.id)
        database.transactionDao().insert(transaction)
        assertEquals(
            "A Cash wallet moves its transactions to Unassigned",
            1,
            profileService.deleteToUnassigned(first.id, TEST_NOW.plusSeconds(10)),
        )
        assertNull(profiles.findById(first.id))
        assertNull(database.transactionDao().findById(transaction.id)?.profileId)

        assertEquals(
            "The last Cash wallet is deletable; the group stays",
            0,
            profileService.deleteToUnassigned(second.id, TEST_NOW.plusSeconds(20)),
        )
        assertNull(profiles.findById(second.id))
        assertTrue(profiles.listProfilesForGroup(cashGroup).isEmpty())
        assertNotNull(database.profileGroupDao().findActive(cashGroup))
    }

    @Test
    fun seededBankCountIsUnchangedByReadOnlyChecks() = runBlocking {
        assertEquals(2, banks.count())
        assertNull("Cash starts with a group but no wallet", profiles.findCash())
        assertNotNull(database.profileGroupDao().findCash())
    }

    private suspend fun createCashWallet(): Profile {
        val cashGroup = requireNotNull(database.profileGroupDao().findCash()).id
        return (profileService.create(
            draft(
                type = ProfileType.CASH,
                name = "Cash",
                groupId = cashGroup,
                bankId = null,
                last4 = null,
            ),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
    }
}
