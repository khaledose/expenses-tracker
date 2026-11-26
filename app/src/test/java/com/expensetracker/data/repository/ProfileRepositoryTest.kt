package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testCashProfile
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.ProfileType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProfileRepositoryTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var profiles: ProfileRepository

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        profiles = ProfileRepository(
            database = database,
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            syncOutboxWriter = DefaultSyncOutboxWriter(
                database = database,
                outboxDao = database.outboxDao(),
                transactionDao = database.transactionDao(),
            ),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun cashStartsWithNoWalletButAnyCreatedCashWalletCanBeDeletedAndNotMerged() = runBlocking {
        assertNull("fresh install has a Cash group but no wallet", profiles.findCash())

        database.profileDao().insert(testCashProfile())
        val cash = requireNotNull(profiles.findCash())
        assertEquals(ProfileType.CASH, cash.type)
        assertFalse(cash.autoCreated)
        assertFalse(cash.needsSetup)

        val other = requireNotNull(
            profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "1111", TEST_NOW),
        )
        assertEquals(0, profiles.merge(cash.id, other.id, TEST_NOW))
        assertNotNull(profiles.findById(cash.id))

        val transaction = testTransaction(profileId = cash.id)
        database.transactionDao().insert(transaction)
        assertEquals(1, profiles.deleteToUnassigned(cash.id, TEST_NOW.plusSeconds(10)))
        assertNull(profiles.findById(cash.id))
        assertNull(database.transactionDao().findById(transaction.id)?.profileId)
    }

    @Test
    fun findOrCreateCreatesAutoProfileAndIsIdempotent() = runBlocking {
        val created = requireNotNull(
            profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "4017", TEST_NOW),
        )
        assertEquals(ProfileType.CREDIT, created.type)
        assertEquals("CIB", created.bankId)
        assertEquals(SeedData.bankProfileGroupId("CIB"), created.groupId)
        assertEquals("4017", created.last4)
        assertTrue(created.autoCreated)
        assertTrue(created.needsSetup)
        assertEquals("Commercial International Bank (CIB) 4017", created.name)

        val again = requireNotNull(
            profiles.findOrCreateForBank("CIB", ProfileType.DEBIT, "4017", TEST_NOW.plusSeconds(5)),
        )
        assertEquals("existing profile wins over a new inferred type", created.id, again.id)
        assertEquals(ProfileType.CREDIT, again.type)

        val caseInsensitive = requireNotNull(
            profiles.findOrCreateForBank("cib", ProfileType.CREDIT, "4017", TEST_NOW),
        )
        assertEquals(created.id, caseInsensitive.id)
        assertEquals(1, profiles.count())
    }

    @Test
    fun findOnlyAndDetailedReportWhetherAProfileWasCreated() = runBlocking {
        assertNull(profiles.findByBankAndLast4("CIB", "4017"))
        assertNull(profiles.findByBankAndLast4("CIB", null))
        assertNull(profiles.findByBankAndLast4(null, "4017"))

        val created = profiles.findOrCreateDetailed("CIB", ProfileType.UNSPECIFIED, "4017", TEST_NOW)
        assertTrue(created.created)
        assertEquals("4017", created.profile?.last4)

        val existing = profiles.findOrCreateDetailed("cib", ProfileType.CREDIT, "4017", TEST_NOW)
        assertFalse(existing.created)
        assertEquals(created.profile?.id, existing.profile?.id)

        assertEquals(created.profile, profiles.findByBankAndLast4("CIB", "4017"))
    }

    @Test
    fun findOrCreateReturnsUnassignedForMissingBankOrLast4() = runBlocking {
        assertNull(profiles.findOrCreateForBank(null, ProfileType.UNSPECIFIED, "4017", TEST_NOW))
        assertNull(profiles.findOrCreateForBank("CIB", ProfileType.UNSPECIFIED, null, TEST_NOW))
        assertNull(profiles.findOrCreateForBank("CIB", ProfileType.UNSPECIFIED, "  ", TEST_NOW))
        assertNull(profiles.findOrCreateForBank("UNKNOWN", ProfileType.UNSPECIFIED, "4017", TEST_NOW))
    }

    @Test
    fun distinctCardsCreateDistinctProfiles() = runBlocking {
        val first = requireNotNull(profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "4017", TEST_NOW))
        val second = requireNotNull(profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "9999", TEST_NOW))
        assertNotEquals(first.id, second.id)
        assertEquals(2, profiles.count())
    }

    @Test
    fun setAndClearNeedsSetupUpdatesTimestamp() = runBlocking {
        val profile = requireNotNull(profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "4017", TEST_NOW))
        assertTrue(profiles.clearNeedsSetup(profile.id, TEST_NOW.plusSeconds(10)))
        val cleared = requireNotNull(profiles.findById(profile.id))
        assertFalse(cleared.needsSetup)
        assertEquals(TEST_NOW.plusSeconds(10), cleared.updatedAt)

        assertTrue(profiles.setNeedsSetup(profile.id, true, TEST_NOW.plusSeconds(20)))
        assertTrue(requireNotNull(profiles.findById(profile.id)).needsSetup)
    }

    @Test
    fun mergeMovesTransactionsAndSoftDeletesTheSource() = runBlocking {
        val source = requireNotNull(profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "4017", TEST_NOW))
        val target = requireNotNull(profiles.findOrCreateForBank("CIB", ProfileType.DEBIT, "5555", TEST_NOW))
        val moved = testTransaction(profileId = source.id)
        val untouched = testTransaction(profileId = target.id)
        database.transactionDao().insert(moved)
        database.transactionDao().insert(untouched)

        assertEquals(1, profiles.merge(source.id, target.id, TEST_NOW.plusSeconds(30)))

        assertEquals(target.id, database.transactionDao().findById(moved.id)?.profileId)
        assertEquals(target.id, database.transactionDao().findById(untouched.id)?.profileId)
        assertNull(profiles.findById(source.id))
        assertNotNull(database.profileDao().findById(source.id)?.deletedAt)
        assertEquals(1, profiles.count())
    }

    @Test
    fun deleteToUnassignedNullsTransactionsAndSoftDeletesProfile() = runBlocking {
        val profile = requireNotNull(profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "4017", TEST_NOW))
        val transaction = testTransaction(profileId = profile.id)
        database.transactionDao().insert(transaction)

        assertEquals(1, profiles.deleteToUnassigned(profile.id, TEST_NOW.plusSeconds(30)))

        assertNull(database.transactionDao().findById(transaction.id)?.profileId)
        assertNull(profiles.findById(profile.id))
        assertEquals(0, profiles.count())
    }

    @Test
    fun groupAwareFindOrCreateScopesTheSameLast4PerGroup() = runBlocking {
        val cibGroup = SeedData.bankProfileGroupId("CIB")
        val hsbcGroup = SeedData.bankProfileGroupId("HSBC")

        val cib = requireNotNull(
            profiles.findOrCreate(cibGroup, ProfileType.CREDIT, "4017", TEST_NOW),
        )
        val hsbc = requireNotNull(
            profiles.findOrCreate(hsbcGroup, ProfileType.DEBIT, "4017", TEST_NOW),
        )

        assertEquals(cibGroup, cib.groupId)
        assertEquals(hsbcGroup, hsbc.groupId)
        assertEquals("CIB", cib.bankId)
        assertEquals("HSBC", hsbc.bankId)
        assertNotEquals(cib.id, hsbc.id)

        val again = requireNotNull(
            profiles.findOrCreate(cibGroup, ProfileType.DEBIT, "4017", TEST_NOW),
        )
        assertEquals("the same group + last4 reuses the wallet", cib.id, again.id)
        assertEquals(2, profiles.count())
        assertEquals(listOf(cib.id), profiles.listProfilesForGroup(cibGroup).map { it.id })
        assertEquals(1, database.profileDao().countActiveByGroupAndLast4(cibGroup, "4017"))
    }

    @Test
    fun groupAwareFindOrCreateReturnsUnassignedForMissingGroupOrLast4() = runBlocking {
        val cibGroup = SeedData.bankProfileGroupId("CIB")
        assertNull(profiles.findOrCreate(null, ProfileType.CREDIT, "4017", TEST_NOW))
        assertNull(profiles.findOrCreate("  ", ProfileType.CREDIT, "4017", TEST_NOW))
        assertNull(profiles.findOrCreate("profile-group-missing", ProfileType.CREDIT, "4017", TEST_NOW))
        assertNull(profiles.findOrCreate(cibGroup, ProfileType.CREDIT, null, TEST_NOW))
        assertNull(profiles.findOrCreate(cibGroup, ProfileType.CREDIT, "  ", TEST_NOW))
        assertEquals(0, profiles.count())
    }

    @Test
    fun bankCompatibilitySeamCreatesAMissingBankGroupAtomically() = runBlocking {
        database.bankDao().insert(
            com.expensetracker.data.local.BankEntity(
                id = "CUSTOM",
                name = "Custom Bank",
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )

        val profile = requireNotNull(
            profiles.findOrCreateForBank("CUSTOM", ProfileType.DEBIT, "1234", TEST_NOW),
        )

        val group = requireNotNull(database.profileGroupDao().findActive(profile.groupId))
        assertEquals("profile-group-bank-CUSTOM", group.id)
        assertEquals(com.expensetracker.domain.model.ProfileGroupType.BANK, group.type)
        assertEquals("CUSTOM", group.bankId)
    }

    @Test
    fun softDeletedCardCanBeCreatedAgain() = runBlocking {
        val original = requireNotNull(profiles.findOrCreateForBank("CIB", ProfileType.CREDIT, "4017", TEST_NOW))
        profiles.deleteToUnassigned(original.id, TEST_NOW.plusSeconds(5))

        val replacement = requireNotNull(
            profiles.findOrCreateForBank("CIB", ProfileType.DEBIT, "4017", TEST_NOW.plusSeconds(10)),
        )
        assertNotEquals(original.id, replacement.id)
        assertEquals(ProfileType.DEBIT, replacement.type)
        assertEquals(1, profiles.count())
    }
}
