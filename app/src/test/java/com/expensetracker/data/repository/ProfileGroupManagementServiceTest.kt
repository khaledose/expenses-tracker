package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.ProfileGroupType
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
 * Integration coverage for the two-level Profiles services over a real
 * in-memory Room database: global senders, internal banks, type rules,
 * overrides, last-4 scoping, single-sender enforcement, merge/delete rules,
 * and Cash groups with zero wallets.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfileGroupManagementServiceTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var profiles: ProfileRepository
    private lateinit var banks: BankRepository
    private lateinit var overrides: ProfileSenderOverrideRepository
    private lateinit var groupService: ProfileGroupManagementService
    private lateinit var profileService: ProfileManagementService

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
        groupService = ProfileGroupManagementService(
            database = database,
            profileGroupDao = database.profileGroupDao(),
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            overrideDao = database.profileSenderOverrideDao(),
            bankRepository = banks,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun draft(
        type: ProfileGroupType = ProfileGroupType.MOBILE_WALLET,
        name: String = "Vodafone Cash",
        senders: List<String> = emptyList(),
    ) = ProfileGroupDraft(type = type, name = name, senders = senders)

    private fun walletDraft(
        groupId: String,
        type: ProfileType = ProfileType.WALLET,
        name: String = "Wallet",
        last4: String? = null,
        overrideSender: String? = null,
    ) = ProfileDraft(
        type = type,
        name = name,
        bankId = null,
        last4 = last4,
        billingStartDay = null,
        billingCycleDays = null,
        groupId = groupId,
        overrideSender = overrideSender,
    )

    @Test
    fun createsGroupWithNoSenderOrOneSenderAndInternalBank() = runBlocking {
        val empty = groupService.create(
            draft(type = ProfileGroupType.OTHER, name = "Brokerage"),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved
        assertEquals("Brokerage", empty.group.name)
        assertTrue(empty.senders.isEmpty())
        assertNull(empty.group.bankId)

        val result = groupService.create(
            draft(name = "  Vodafone Cash  ", senders = listOf("VODA")),
            TEST_NOW,
        )
        val saved = result as ProfileGroupWriteResult.Saved
        assertEquals("Vodafone Cash", saved.group.name)
        assertEquals(ProfileGroupType.MOBILE_WALLET, saved.group.type)
        assertFalse(saved.group.autoCreated)
        assertFalse(saved.group.needsSetup)
        val bankId = requireNotNull(saved.group.bankId)
        assertEquals(listOf("VODA"), saved.senders.map { it.sender })
        assertEquals("Vodafone Cash", banks.findById(bankId)?.name)
        assertEquals(bankId, banks.findSender("VODA")?.bankId)
    }

    @Test
    fun rejectsTwoSendersBeforeWriting() = runBlocking {
        val groupsBefore = database.profileGroupDao().count()
        val result = groupService.create(
            draft(name = "Vodafone Cash", senders = listOf("VODA", "VF-PAY")),
            TEST_NOW,
        )
        val invalid = result as ProfileGroupWriteResult.Invalid
        assertEquals(
            listOf(ProfileGroupValidationError.TOO_MANY_SENDERS),
            invalid.errors,
        )
        assertEquals("VF-PAY", invalid.sender)
        assertEquals(groupsBefore, database.profileGroupDao().count())
        assertNull(banks.findSender("VODA"))
        assertNull(banks.findSender("VF-PAY"))
    }

    @Test
    fun editsNameAndReplacesTheSingleSenderAndRenamesTheLinkedBank() = runBlocking {
        val created = (groupService.create(
            draft(name = "Vodafone Cash", senders = listOf("VODA")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved).group

        val updated = groupService.update(
            created.id,
            draft(
                type = ProfileGroupType.MOBILE_WALLET,
                name = "Vodafone Wallet",
                senders = listOf("VF-PAY"),
            ),
            TEST_NOW.plusSeconds(10),
        ) as ProfileGroupWriteResult.Saved

        assertEquals("Vodafone Wallet", updated.group.name)
        assertEquals(created.bankId, updated.group.bankId)
        assertEquals(listOf("VF-PAY"), updated.senders.map { it.sender })
        assertEquals("Vodafone Wallet", banks.findById(requireNotNull(created.bankId))?.name)
        assertNull(banks.findSender("VODA"))
        assertNotNull(banks.findSender("VF-PAY"))

        val removed = groupService.update(
            created.id,
            draft(name = "Vodafone Wallet", senders = emptyList()),
            TEST_NOW.plusSeconds(20),
        ) as ProfileGroupWriteResult.Saved
        assertTrue(removed.senders.isEmpty())
        assertNull(banks.findSender("VF-PAY"))
    }

    @Test
    fun nextSaveReplacesALegacyMultiSenderBindingWithOne() = runBlocking {
        val created = (groupService.create(
            draft(name = "Vodafone Cash", senders = listOf("VODA")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved).group
        val bankId = requireNotNull(created.bankId)
        // Simulates a pre-v7 development database that still holds two rows.
        database.bankDao().insertSender(
            com.expensetracker.data.local.BankSenderEntity(
                bankId = bankId,
                sender = "VODA-LEGACY",
                normalizedSender = "VODA-LEGACY",
            ),
        )
        assertEquals(2, banks.sendersFor(bankId).size)

        val saved = groupService.update(
            created.id,
            draft(name = "Vodafone Cash", senders = listOf("VODA-LEGACY")),
            TEST_NOW.plusSeconds(10),
        ) as ProfileGroupWriteResult.Saved

        assertEquals(listOf("VODA-LEGACY"), saved.senders.map { it.sender })
        assertEquals(1, banks.sendersFor(bankId).size)
        assertNull(banks.findSender("VODA"))
    }

    @Test
    fun rejectsDuplicateAndAlreadyOwnedSenders() = runBlocking {
        val duplicate = groupService.create(
            draft(senders = listOf("VODA", " voda ")),
            TEST_NOW,
        )
        assertEquals(
            ProfileGroupValidationError.DUPLICATE_SENDER,
            (duplicate as ProfileGroupWriteResult.Invalid).errors.single(),
        )

        val ownedByBank = groupService.create(
            draft(name = "Clash", senders = listOf("CIB")),
            TEST_NOW,
        )
        val clash = ownedByBank as ProfileGroupWriteResult.Invalid
        assertEquals(
            ProfileGroupValidationError.SENDER_OWNED_BY_OTHER,
            clash.errors.single(),
        )
        assertEquals("Commercial International Bank (CIB)", clash.owningName)

        val group = (groupService.create(
            draft(name = "Vodafone", senders = listOf("VODA")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved).group
        val wallet = (profileService.create(
            walletDraft(group.id, overrideSender = "VODA-VIP"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val ownedByWallet = groupService.create(
            draft(name = "Clash wallet", senders = listOf("VODA-VIP")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Invalid
        assertEquals(
            ProfileGroupValidationError.SENDER_OWNED_BY_WALLET,
            ownedByWallet.errors.single(),
        )
        assertEquals(wallet.name, ownedByWallet.owningName)
    }

    @Test
    fun cashGroupIsTypeLockedCannotOwnSendersAndCannotBeDeleted() = runBlocking {
        val cashGroup = requireNotNull(database.profileGroupDao().findCash())
        assertNull("Cash starts with no wallet", profiles.findCash())

        val renamed = groupService.update(
            cashGroup.id,
            draft(type = ProfileGroupType.BANK, name = "Pocket money"),
            TEST_NOW.plusSeconds(10),
        ) as ProfileGroupWriteResult.Saved
        assertEquals("Pocket money", renamed.group.name)
        assertEquals(ProfileGroupType.CASH, renamed.group.type)
        assertNull(renamed.group.bankId)

        val withSender = groupService.update(
            cashGroup.id,
            draft(type = ProfileGroupType.CASH, name = "Cash", senders = listOf("VODA")),
            TEST_NOW.plusSeconds(20),
        )
        assertTrue(
            (withSender as ProfileGroupWriteResult.Invalid).errors
                .contains(ProfileGroupValidationError.CASH_SENDERS_NOT_ALLOWED),
        )

        assertEquals(
            ProfileGroupDeleteResult.Protected,
            groupService.delete(cashGroup.id, TEST_NOW.plusSeconds(30)),
        )
        assertNotNull(database.profileGroupDao().findCash())
    }

    @Test
    fun deleteIsBlockedWhileWalletsExistThenReleasesSenders() = runBlocking {
        val group = (groupService.create(
            draft(name = "Vodafone", senders = listOf("VODA")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved).group
        val wallet = (profileService.create(
            walletDraft(group.id, name = "Vodafone wallet"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile

        assertEquals(
            ProfileGroupDeleteResult.Blocked(1),
            groupService.delete(group.id, TEST_NOW.plusSeconds(10)),
        )
        assertNotNull(profiles.findById(wallet.id))

        assertEquals(0, profileService.deleteToUnassigned(wallet.id, TEST_NOW.plusSeconds(20)))
        assertEquals(
            ProfileGroupDeleteResult.Deleted,
            groupService.delete(group.id, TEST_NOW.plusSeconds(30)),
        )
        assertNull(database.profileGroupDao().findActive(group.id))
        assertNull(banks.findSender("VODA"))
    }

    @Test
    fun successfulEditClearsNeedsSetup() = runBlocking {
        val group = (groupService.create(
            draft(name = "Vodafone", senders = listOf("VODA")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved).group
        database.profileGroupDao().setNeedsSetup(group.id, true, TEST_NOW)

        val updated = groupService.update(
            group.id,
            draft(name = "Vodafone Cash", senders = listOf("VODA")),
            TEST_NOW.plusSeconds(10),
        ) as ProfileGroupWriteResult.Saved
        assertFalse(updated.group.needsSetup)
    }

    @Test
    fun walletTypeAndOverrideRulesAreEnforcedThroughTheGroup() = runBlocking {
        val group = (groupService.create(
            draft(name = "Vodafone", senders = listOf("VODA")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved).group

        val debit = profileService.create(
            walletDraft(group.id, type = ProfileType.DEBIT),
            TEST_NOW,
        )
        assertTrue(
            (debit as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.TYPE_NOT_ALLOWED),
        )

        val globalOverride = profileService.create(
            walletDraft(group.id, overrideSender = "VODA"),
            TEST_NOW,
        )
        assertTrue(
            (globalOverride as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.OVERRIDE_IS_GLOBAL_SENDER),
        )

        val first = (profileService.create(
            walletDraft(group.id, name = "First", overrideSender = "VODA-VIP"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        assertEquals("VODA-VIP", overrides.findForProfile(first.id)?.sender)

        val second = profileService.create(
            walletDraft(group.id, name = "Second", overrideSender = "voda-vip"),
            TEST_NOW,
        )
        assertTrue(
            (second as ProfileWriteResult.Invalid).errors
                .contains(ProfileValidationError.OVERRIDE_OWNED_BY_WALLET),
        )
    }

    @Test
    fun last4IsScopedToTheGroupAndMergeRequiresTheSameGroup() = runBlocking {
        val firstGroup = (groupService.create(
            draft(name = "Vodafone", senders = listOf("VODA")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved).group
        val secondGroup = (groupService.create(
            draft(name = "Etisalat", senders = listOf("ETISALAT")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved).group

        val first = (profileService.create(
            walletDraft(firstGroup.id, name = "First 4017", last4 = "4017"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val second = (profileService.create(
            walletDraft(secondGroup.id, name = "Second 4017", last4 = "4017"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        assertNotNull(second)

        val duplicate = profileService.create(
            walletDraft(firstGroup.id, name = "Duplicate", last4 = "4017"),
            TEST_NOW,
        )
        assertEquals(
            listOf(ProfileValidationError.DUPLICATE_LAST4),
            (duplicate as ProfileWriteResult.Invalid).errors,
        )

        val sibling = (profileService.create(
            walletDraft(firstGroup.id, name = "Sibling", last4 = "2222"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        assertEquals(0, profileService.merge(first.id, second.id, TEST_NOW))
        assertNotNull(profiles.findById(first.id))
        assertEquals(0, profileService.merge(first.id, sibling.id, TEST_NOW))
        assertNull(profiles.findById(first.id))
    }

    @Test
    fun deletingAndMergingWalletsReleasesTheirOverrides() = runBlocking {
        val group = (groupService.create(
            draft(name = "Vodafone", senders = listOf("VODA")),
            TEST_NOW,
        ) as ProfileGroupWriteResult.Saved).group
        val source = (profileService.create(
            walletDraft(group.id, name = "Source", last4 = "1111", overrideSender = "VODA-1"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val target = (profileService.create(
            walletDraft(group.id, name = "Target", last4 = "2222"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile

        val transaction = testTransaction(profileId = source.id)
        database.transactionDao().insert(transaction)
        profileService.merge(source.id, target.id, TEST_NOW.plusSeconds(10))
        assertEquals(target.id, database.transactionDao().findById(transaction.id)?.profileId)
        assertNull(overrides.findForProfile(source.id))

        val scratch = (profileService.create(
            walletDraft(group.id, name = "Scratch", last4 = "3333", overrideSender = "VODA-2"),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        profileService.deleteToUnassigned(scratch.id, TEST_NOW.plusSeconds(20))
        assertNull(overrides.findForProfile(scratch.id))
        assertNull(banks.findSender("VODA-2"))
    }

    @Test
    fun cashGroupSupportsMultipleWalletsAndEveryWalletIsDeletable() = runBlocking {
        val cashGroup = requireNotNull(database.profileGroupDao().findCash())
        val first = (profileService.create(
            walletDraft(
                groupId = cashGroup.id,
                type = ProfileType.CASH,
                name = "Pocket cash",
            ),
            TEST_NOW,
        ) as ProfileWriteResult.Saved).profile
        val second = (profileService.create(
            walletDraft(
                groupId = cashGroup.id,
                type = ProfileType.CASH,
                name = "Second cash",
            ),
            TEST_NOW.plusSeconds(5),
        ) as ProfileWriteResult.Saved).profile
        assertEquals(ProfileType.CASH, first.type)
        assertEquals(ProfileType.CASH, second.type)
        assertEquals(2, profiles.listProfilesForGroup(cashGroup.id).size)

        assertEquals(0, profileService.deleteToUnassigned(first.id, TEST_NOW.plusSeconds(10)))
        assertNull(profiles.findById(first.id))
        assertEquals(
            0,
            profileService.deleteToUnassigned(second.id, TEST_NOW.plusSeconds(20)),
        )
        assertNull(profiles.findById(second.id))
        assertTrue(profiles.listProfilesForGroup(cashGroup.id).isEmpty())
        assertNotNull(database.profileGroupDao().findActive(cashGroup.id))
    }

    @Test
    fun groupOrderingIsCashBanksMobileThenOther() = runBlocking {
        groupService.create(
            draft(type = ProfileGroupType.OTHER, name = "Brokerage", senders = listOf("BROKER")),
            TEST_NOW.plusSeconds(30),
        )
        groupService.create(
            draft(
                type = ProfileGroupType.MOBILE_WALLET,
                name = "Vodafone Cash",
                senders = listOf("VODA"),
            ),
            TEST_NOW.plusSeconds(20),
        )
        groupService.create(
            draft(type = ProfileGroupType.BANK, name = "NBE", senders = listOf("NBE")),
            TEST_NOW.plusSeconds(10),
        )

        val ordered = database.profileGroupDao().listActive()
            .sortedWith(
                compareBy(
                    {
                        when (it.type) {
                            ProfileGroupType.CASH -> 0
                            ProfileGroupType.BANK -> 1
                            ProfileGroupType.MOBILE_WALLET -> 2
                            ProfileGroupType.OTHER -> 3
                        }
                    },
                    { it.name.lowercase() },
                ),
            )
            .map { it.type }

        assertEquals(
            listOf(
                ProfileGroupType.CASH,
                ProfileGroupType.BANK,
                ProfileGroupType.BANK,
                ProfileGroupType.BANK,
                ProfileGroupType.MOBILE_WALLET,
                ProfileGroupType.OTHER,
            ),
            ordered,
        )
    }
}
