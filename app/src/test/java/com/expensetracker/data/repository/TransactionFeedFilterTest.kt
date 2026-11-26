package com.expensetracker.data.repository

import androidx.room.Room
import com.expensetracker.data.local.DatabaseSeeder
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TransactionEntity
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionOrigin
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * SQL coverage for the v5 feed filters: profile (including Unassigned), bank,
 * category, date range, their combinations, joined display names, and the
 * growing-LIMIT pagination boundary. Uses the real Room schema and seeded
 * master data, so the query — not a hand-written predicate — is under test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TransactionFeedFilterTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository

    private val now: Instant = Instant.parse("2026-11-25T10:00:00Z")

    private val cashProfileId = SeedData.CASH_PROFILE_ID
    private val cibProfileId = "profile-cib-4017"
    private val hsbcProfileId = "profile-hsbc-8801"

    private val shoppingCategoryId = SeedData.categoryId(Category.SHOPPING)
    private val diningCategoryId = SeedData.categoryId(Category.DINING)

    private val nov1 = LocalDate.of(2026, 11, 1)
    private val nov10 = LocalDate.of(2026, 11, 10)
    private val nov20 = LocalDate.of(2026, 11, 20)
    private val nov25 = LocalDate.of(2026, 11, 25)
    private val oct25 = LocalDate.of(2026, 10, 25)

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            ExpensesDatabase::class.java,
        )
            .allowMainThreadQueries()
            .build()
        DatabaseSeeder.seed(database.openHelper.writableDatabase, now.toEpochMilli())

        database.profileDao().insert(
            ProfileEntity(
                id = cibProfileId,
                groupId = "profile-group-bank-CIB",
                type = ProfileType.CREDIT,
                name = "CIB 4017",
                bankId = "CIB",
                last4 = "4017",
                closingDate = java.time.LocalDate.of(2026, 11, 20),
                dueDate = java.time.LocalDate.of(2026, 12, 15),
                autoCreated = false,
                needsSetup = false,
                createdAt = now,
                updatedAt = now,
            ),
        )
        database.profileDao().insert(
            ProfileEntity(
                id = hsbcProfileId,
                groupId = "profile-group-bank-HSBC",
                type = ProfileType.DEBIT,
                name = "HSBC 8801",
                bankId = "HSBC",
                last4 = "8801",
                closingDate = null,
                dueDate = null,
                autoCreated = false,
                needsSetup = false,
                createdAt = now,
                updatedAt = now,
            ),
        )

        repository = TransactionRepository(
            database = database,
            rawSmsDao = database.rawSmsDao(),
            transactionDao = database.transactionDao(),
            outboxDao = database.outboxDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun profileFilterSelectsOneProfile() = runBlocking {
        insert(day = nov25, bankId = "CIB", profileId = cibProfileId)
        insert(day = nov25, bankId = "HSBC", profileId = hsbcProfileId)
        insert(day = nov25, bankId = "CIB", profileId = null)

        val rows = repository.observeTransactions(
            TransactionFilter(profile = ProfileFilter.Selected(cibProfileId)),
            limit = 10,
        ).first()

        assertEquals(1, rows.size)
        assertEquals(cibProfileId, rows.single().transaction.profileId)
        assertEquals("CIB 4017", rows.single().profileName)
    }

    @Test
    fun unassignedProfileFilterSelectsNullProfileRows() = runBlocking {
        insert(day = nov25, bankId = "CIB", profileId = cibProfileId)
        insert(day = nov25, bankId = "CIB", profileId = null)
        insert(day = nov25, bankId = null, profileId = null)

        val rows = repository.observeTransactions(
            TransactionFilter(profile = ProfileFilter.Unassigned),
            limit = 10,
        ).first()

        assertEquals(2, rows.size)
        assertTrue(rows.all { it.transaction.profileId == null })
        assertTrue(rows.all { it.profileName == null })
        assertEquals(
            2,
            repository.observeTransactionCount(
                TransactionFilter(profile = ProfileFilter.Unassigned),
            ).first(),
        )
    }

    @Test
    fun categoryAndBankFiltersNarrowInSql() = runBlocking {
        insert(day = nov25, bankId = "CIB", categoryId = shoppingCategoryId)
        insert(day = nov25, bankId = "CIB", categoryId = diningCategoryId)
        insert(day = nov25, bankId = "HSBC", categoryId = shoppingCategoryId)

        val dining = repository.observeTransactions(
            TransactionFilter(categoryId = diningCategoryId),
            limit = 10,
        ).first()
        assertEquals(1, dining.size)
        assertEquals("Dining", dining.single().categoryName)

        val cibShopping = repository.observeTransactions(
            TransactionFilter(bankId = "CIB", categoryId = shoppingCategoryId),
            limit = 10,
        ).first()
        assertEquals(1, cibShopping.size)
        assertEquals("CIB", cibShopping.single().transaction.bankId)
        assertEquals(shoppingCategoryId, cibShopping.single().transaction.categoryId)
    }

    @Test
    fun dateRangeIsInclusiveAtBothBoundaries() = runBlocking {
        insert(day = oct25)
        insert(day = nov1)
        insert(day = nov20)
        insert(day = nov25)

        val rows = repository.observeTransactions(
            TransactionFilter(from = nov1, toInclusive = nov20),
            limit = 10,
        ).first()

        assertEquals(listOf(nov20, nov1), rows.map { it.transaction.occurredOn })
        assertEquals(
            2,
            repository.observeTransactionCount(
                TransactionFilter(from = nov1, toInclusive = nov20),
            ).first(),
        )
    }

    @Test
    fun allFiltersCombineIntoOnePredicate() = runBlocking {
        val match = insert(
            day = nov10,
            bankId = "CIB",
            profileId = cibProfileId,
            categoryId = diningCategoryId,
        )
        insert(day = nov10, bankId = "CIB", profileId = cibProfileId, categoryId = shoppingCategoryId)
        insert(day = nov10, bankId = "HSBC", profileId = hsbcProfileId, categoryId = diningCategoryId)
        insert(day = nov10, bankId = "CIB", profileId = null, categoryId = diningCategoryId)
        insert(day = oct25, bankId = "CIB", profileId = cibProfileId, categoryId = diningCategoryId)

        val filter = TransactionFilter(
            bankId = "CIB",
            profile = ProfileFilter.Selected(cibProfileId),
            categoryId = diningCategoryId,
            from = nov1,
            toInclusive = nov20,
        )
        val rows = repository.observeTransactions(filter, limit = 10).first()

        assertEquals(listOf(match), rows.map { it.transaction.id })
        assertEquals(1, repository.observeTransactionCount(filter).first())
    }

    @Test
    fun invoicePeriodHookUsesConcreteDatesFromTheCaller() = runBlocking {
        insert(day = oct25)
        insert(day = nov1)
        insert(day = nov20)
        insert(day = nov25)

        val period = com.expensetracker.domain.model.InvoicePeriod(
            profileId = cashProfileId,
            label = "21 Oct - 20 Nov",
            from = LocalDate.of(2026, 10, 21),
            toInclusive = nov20,
        )

        val rows = repository.observeTransactions(
            TransactionFilter(invoicePeriod = period),
            limit = 10,
        ).first()

        // 25 Oct is inside 21 Oct - 20 Nov; 25 Nov is outside.
        assertEquals(listOf(nov20, nov1, oct25), rows.map { it.transaction.occurredOn })
    }

    @Test
    fun paginationBoundaryGrowsWithoutSkippingOrDuplicating() = runBlocking {
        val inserted = (1..5).map { index ->
            insert(day = nov1.plusDays(index - 1L))
        }

        val firstPage = repository.observeTransactions(TransactionFilter.ALL, limit = 2).first()
        assertEquals(2, firstPage.size)
        assertEquals(listOf(inserted[4], inserted[3]), firstPage.map { it.transaction.id })

        val secondPage = repository.observeTransactions(TransactionFilter.ALL, limit = 4).first()
        assertEquals(4, secondPage.size)
        assertEquals(inserted.reversed().take(4), secondPage.map { it.transaction.id })

        val full = repository.observeTransactions(TransactionFilter.ALL, limit = 5).first()
        assertEquals(5, full.size)
        assertEquals(inserted.reversed(), full.map { it.transaction.id })
        assertEquals(full.size, full.map { it.transaction.id }.toSet().size)
    }

    @Test
    fun filteredCountAndPageAgreeAtPageBoundaries() = runBlocking {
        repeat(3) { insert(day = nov10, bankId = "CIB") }
        repeat(2) { insert(day = nov10, bankId = "HSBC") }

        val filter = TransactionFilter(bankId = "CIB")
        val page = repository.observeTransactions(filter, limit = 2).first()
        val count = repository.observeTransactionCount(filter).first()

        assertEquals(2, page.size)
        assertEquals(3, count)
        assertTrue(page.size < count)
    }

    @Test
    fun noMatchReturnsEmptyPageAndZeroCount() = runBlocking {
        insert(day = nov10, bankId = "CIB", profileId = cibProfileId)

        val filter = TransactionFilter(
            bankId = "HSBC",
            profile = ProfileFilter.Unassigned,
        )

        assertEquals(
            "Empty page expected",
            true,
            repository.observeTransactions(filter, limit = 10).first().isEmpty(),
        )
        assertEquals(0, repository.observeTransactionCount(filter).first())
    }

    @Test
    fun joinedNamesArePresentWithoutNPlusOneLookups() = runBlocking {
        insert(
            day = nov25,
            bankId = "CIB",
            profileId = cibProfileId,
            categoryId = shoppingCategoryId,
        )

        val row = repository.observeTransactions(TransactionFilter.ALL, limit = 1).first().single()

        assertEquals("CIB 4017", row.profileName)
        assertEquals("Shopping", row.categoryName)
    }

    @Test
    fun manualRowWithoutBankOrProfileIsVisibleAndUnassigned() = runBlocking {
        insert(
            day = nov25,
            bankId = null,
            profileId = null,
            origin = TransactionOrigin.MANUAL,
        )

        val row = repository.observeTransactions(
            TransactionFilter(profile = ProfileFilter.Unassigned),
            limit = 10,
        ).first().single()

        assertNull(row.transaction.bankId)
        assertNull(row.profileName)
        assertEquals(TransactionOrigin.MANUAL, row.transaction.origin)
    }

    @Test
    fun filterOptionsComeFromLiveRowsAndSeededMasterData() = runBlocking {
        insert(day = nov10, bankId = "CIB")
        insert(day = nov10, bankId = "HSBC")

        val store = RoomTransactionFilterOptionsStore(
            transactionDao = database.transactionDao(),
            profileDao = database.profileDao(),
            categoryDao = database.categoryDao(),
        )
        val options = store.observeOptions().first()

        assertEquals(listOf("CIB", "HSBC"), options.banks.map { it.id })
        // Profiles come from live wallets only; the seeded Cash wallet is gone.
        assertFalse(options.profiles.any { it.id == cashProfileId })
        assertTrue(options.profiles.any { it.id == cibProfileId && it.label == "CIB 4017" })
        assertTrue(options.categories.any { it.id == shoppingCategoryId })
    }

    private suspend fun insert(
        day: LocalDate,
        bankId: String? = "CIB",
        profileId: String? = null,
        categoryId: String? = null,
        origin: TransactionOrigin = TransactionOrigin.SMS,
    ): UUID {
        val id = UUID.randomUUID()
        database.transactionDao().insert(
            TransactionEntity(
                id = id.toString(),
                rawSmsId = null,
                bankId = bankId,
                profileId = profileId,
                occurredAt = day.atTime(9, 2).atZone(TransactionFilter.BANK_LOCAL_ZONE).toInstant(),
                occurredOn = day,
                occurredTime = LocalTime.of(11, 2),
                timePrecision = TimePrecision.EXACT,
                receivedAt = now,
                amountMinor = 8721,
                currency = "EGP",
                direction = Direction.DEBIT,
                merchant = "Flash Technolog",
                merchantNormalized = "FLASH TECHNOLOG",
                category = Category.SHOPPING,
                categoryId = categoryId,
                channel = Channel.CARD,
                instrumentType = InstrumentType.CREDIT_CARD,
                instrumentLast4 = "4017",
                reference = null,
                parseStatus = ParseStatus.PARSED,
                confidence = 0.9,
                parserMode = ParserMode.RULES,
                parserVersion = "rules-1",
                llmProvider = null,
                llmModel = null,
                promptVersion = null,
                serverId = null,
                origin = origin,
                notes = null,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return id
    }
}
