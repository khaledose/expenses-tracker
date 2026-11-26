package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TEST_NOW
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.sync.DefaultSyncOutboxWriter
import com.expensetracker.domain.model.Bank
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.CategoryRecord
import java.util.UUID
import kotlinx.coroutines.flow.first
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BankAndCategoryRepositoryTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var banks: BankRepository
    private lateinit var categories: CategoryRepository

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        banks = BankRepository(database, database.bankDao(), database.profileGroupDao())
        categories = CategoryRepository(
            database.categoryDao(),
            DefaultSyncOutboxWriter(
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
    fun banksAreListedObservedAndFoundByNormalizedSender() = runBlocking {
        val listed = banks.listBanks()
        assertEquals(listOf("CIB", "HSBC"), listed.map { it.id })
        assertEquals(listOf("CIB", "HSBC"), banks.observeBanks().first().map { it.id })

        assertEquals("CIB", banks.findBySender(" cib ")?.id)
        assertEquals("HSBC", banks.findBySender("hsbc")?.id)
        assertNull(banks.findBySender("UNKNOWN"))

        assertEquals(listOf("CIB"), banks.sendersFor("CIB").map { it.sender })
        assertEquals("CIB", banks.findByIdIgnoreCase("cib")?.id)
    }

    @Test
    fun autoCreatedBankRoundTripsAndFlagsAreEditable() = runBlocking {
        val bank = Bank(
            id = "WALLET",
            name = "New Wallet",
            autoCreated = true,
            needsSetup = true,
            createdAt = TEST_NOW,
            updatedAt = TEST_NOW,
        )
        banks.insert(bank)
        assertEquals(listOf("WALLET"), banks.listAutoCreatedBanks().map { it.id })

        assertTrue(banks.update(bank.copy(needsSetup = false, updatedAt = TEST_NOW.plusSeconds(1))))
        val stored = requireNotNull(banks.findById("WALLET"))
        assertFalse(stored.needsSetup)
        assertTrue(stored.autoCreated)
        assertEquals(3, banks.count())
    }

    @Test
    fun autoCreatedBankCreationIsIdempotentAndKeepsTheRawSender() = runBlocking {
        val first = banks.ensureAutoCreatedBank("  Vodafone Cash  ", TEST_NOW)
        val second = banks.ensureAutoCreatedBank("vodafone cash", TEST_NOW.plusSeconds(5))

        assertEquals(first.id, second.id)
        assertEquals("Vodafone Cash", first.name)
        assertTrue(first.autoCreated)
        assertTrue(first.needsSetup)
        assertEquals("auto-vodafone-cash", first.id)
        assertEquals(
            listOf("Vodafone Cash"),
            banks.sendersFor(first.id).map { it.sender },
        )
        assertEquals(3, banks.count())

        val group = requireNotNull(database.profileGroupDao().findActiveByBankId(first.id))
        assertEquals(SeedData.bankProfileGroupId(first.id), group.id)
        assertEquals(com.expensetracker.domain.model.ProfileGroupType.BANK, group.type)
        assertEquals(first.id, group.bankId)
        assertTrue(group.autoCreated)
        assertTrue(group.needsSetup)
    }

    @Test
    fun seededBanksHaveOneBankGroupEach() = runBlocking {
        val groups = database.profileGroupDao().listActive()
        assertEquals(
            setOf(SeedData.CASH_PROFILE_GROUP_ID)
                + SeedData.banks.map { SeedData.bankProfileGroupId(it.id) },
            groups.map { it.id }.toSet(),
        )
        assertEquals(
            2,
            groups.count { it.type == com.expensetracker.domain.model.ProfileGroupType.BANK },
        )
    }

    @Test
    fun groupSenderGetsAnInternalBankAndLinksItAtomically() = runBlocking {
        val groupId = "profile-group-mobile-wallet"
        database.profileGroupDao().insert(
            com.expensetracker.data.local.ProfileGroupEntity(
                id = groupId,
                type = com.expensetracker.domain.model.ProfileGroupType.MOBILE_WALLET,
                name = "Mobile wallet",
                bankId = null,
                autoCreated = false,
                needsSetup = false,
                createdAt = TEST_NOW,
                updatedAt = TEST_NOW,
            ),
        )

        val bank = requireNotNull(banks.ensureInternalBankForGroup(groupId, "VODA CASH", TEST_NOW))
        assertEquals("auto-voda-cash", bank.id)
        assertTrue(bank.autoCreated)
        assertEquals(
            listOf("VODA CASH"),
            banks.sendersFor(bank.id).map { it.sender },
        )
        assertEquals(bank.id, database.profileGroupDao().findActive(groupId)?.bankId)

        val again = requireNotNull(
            banks.ensureInternalBankForGroup(groupId, "VODA CASH", TEST_NOW.plusSeconds(5)),
        )
        assertEquals(bank.id, again.id)
        assertEquals(1, database.bankDao().sendersFor(bank.id).size)
        // A group-owned internal bank does not spawn a second BANK group.
        assertNull(database.profileGroupDao().findActive(SeedData.bankProfileGroupId(bank.id)))
    }

    @Test
    fun everyParserCategoryResolvesToItsSeededRow() = runBlocking {
        Category.entries.forEach { category ->
            val resolved = categories.resolve(category)
            assertNotNull("missing seeded category for $category", resolved)
            assertEquals(category.name, resolved!!.systemKey)
            assertEquals(SeedData.categoryId(category), resolved.id)
        }
        assertEquals("Groceries", categories.findByName("groceries")?.name)
        assertNull(categories.findByName("not a category"))

        val observed = categories.observeCategories().first()
        assertEquals(Category.entries.size, observed.size)
        assertEquals(Category.entries.size, categories.count())
    }

    @Test
    fun userCategoryCanBeInsertedAndUpdated() = runBlocking {
        val custom = CategoryRecord(
            id = UUID.randomUUID().toString(),
            systemKey = null,
            name = "Pets",
            icon = "pets",
            color = "#336699",
            createdAt = TEST_NOW,
            updatedAt = TEST_NOW,
        )
        categories.insert(custom)
        assertEquals(custom, categories.findById(custom.id))
        assertNull(categories.findByName("Pets")?.systemKey)

        val renamed = custom.copy(name = "Vet", updatedAt = TEST_NOW.plusSeconds(1))
        assertTrue(categories.update(renamed))
        assertEquals("Vet", categories.findById(custom.id)?.name)
        assertEquals(Category.entries.size + 1, categories.count())
    }
}
