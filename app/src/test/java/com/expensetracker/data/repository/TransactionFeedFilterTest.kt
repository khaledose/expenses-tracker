package com.expensetracker.data.repository

import androidx.room.Room
import com.expensetracker.data.local.DatabaseSeeder
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.MerchantEntity
import com.expensetracker.data.local.OutboxEntity
import com.expensetracker.data.local.ProfileEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TransactionEntity
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.domain.model.TransactionSort
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * SQL coverage for the v7.1 feed filters: wallet (including Unassigned),
 * category, merchant, EGP amount range, sync state, date range, all five sort
 * orders, their combinations, joined display names, and the growing-LIMIT
 * pagination boundary. Uses the real Room schema and seeded master data, so the
 * query — not a hand-written predicate — is under test.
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
                billingStartDay = 21,
                billingCycleDays = 31,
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
                billingStartDay = null,
                billingCycleDays = null,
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
    fun categoryAndProfileFiltersNarrowInSql() = runBlocking {
        insert(day = nov25, bankId = "CIB", profileId = cibProfileId, categoryId = shoppingCategoryId)
        insert(day = nov25, bankId = "CIB", profileId = cibProfileId, categoryId = diningCategoryId)
        insert(day = nov25, bankId = "HSBC", profileId = hsbcProfileId, categoryId = shoppingCategoryId)

        val dining = repository.observeTransactions(
            TransactionFilter(categoryId = diningCategoryId),
            limit = 10,
        ).first()
        assertEquals(1, dining.size)
        assertEquals("Dining", dining.single().categoryName)

        val cibShopping = repository.observeTransactions(
            TransactionFilter(
                profile = ProfileFilter.Selected(cibProfileId),
                categoryId = shoppingCategoryId,
            ),
            limit = 10,
        ).first()
        assertEquals(1, cibShopping.size)
        assertEquals(cibProfileId, cibShopping.single().transaction.profileId)
        assertEquals(shoppingCategoryId, cibShopping.single().transaction.categoryId)
    }

    @Test
    fun merchantFilterNarrowsInSql() = runBlocking {
        insertMerchant(id = "m-flash", name = "Flash Technolog")
        insertMerchant(id = "m-uber", name = "Uber")
        insert(day = nov25, merchantId = "m-flash")
        insert(day = nov25, merchantId = "m-uber")
        insert(day = nov25, merchantId = null)

        val filter = TransactionFilter(merchantId = "m-uber")
        val rows = repository.observeTransactions(filter, limit = 10).first()

        assertEquals(1, rows.size)
        assertEquals("m-uber", rows.single().transaction.merchantId)
        assertEquals("Uber", rows.single().merchantName)
        assertEquals(1, repository.observeTransactionCount(filter).first())
    }

    @Test
    fun amountRangeMatchesOnlyEgpRows() = runBlocking {
        val low = insert(day = nov10, amountMinor = 5_000, currency = "EGP")
        val high = insert(day = nov10, amountMinor = 9_000, currency = "EGP")
        val usd = insert(day = nov10, amountMinor = 7_000, currency = "USD")

        val bounded = TransactionFilter(minAmountMinor = 6_000, maxAmountMinor = 10_000)
        assertEquals(
            setOf(high),
            repository.observeTransactions(bounded, limit = 10).first()
                .map { it.transaction.id }.toSet(),
        )
        assertEquals(1, repository.observeTransactionCount(bounded).first())

        // An open lower bound still excludes non-EGP rows, even when their
        // numeric amount would fit.
        val minOnly = TransactionFilter(minAmountMinor = 1)
        val minOnlyRows = repository.observeTransactions(minOnly, limit = 10).first()
        assertEquals(setOf(low, high), minOnlyRows.map { it.transaction.id }.toSet())
        assertFalse(minOnlyRows.any { it.transaction.id == usd })
        assertEquals(2, repository.observeTransactionCount(minOnly).first())
    }

    @Test
    fun syncStateFilterReadsTheOutboxJoin() = runBlocking {
        val pending = insert(day = nov10, syncState = OutboxState.PENDING)
        val synced = insert(day = nov10, syncState = OutboxState.SYNCED)
        val blocked = insert(day = nov10, syncState = OutboxState.BLOCKED)
        insert(day = nov10, syncState = null)

        val pendingFilter = TransactionFilter(syncState = OutboxState.PENDING)
        val pendingRows = repository.observeTransactions(pendingFilter, limit = 10).first()
        assertEquals(listOf(pending), pendingRows.map { it.transaction.id })
        assertEquals(OutboxState.PENDING, pendingRows.single().syncState)
        assertEquals(1, repository.observeTransactionCount(pendingFilter).first())

        val blockedFilter = TransactionFilter(syncState = OutboxState.BLOCKED)
        assertEquals(
            listOf(blocked),
            repository.observeTransactions(blockedFilter, limit = 10).first()
                .map { it.transaction.id },
        )

        val syncedFilter = TransactionFilter(syncState = OutboxState.SYNCED)
        assertEquals(
            listOf(synced),
            repository.observeTransactions(syncedFilter, limit = 10).first()
                .map { it.transaction.id },
        )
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
        insertMerchant(id = "m-flash", name = "Flash Technolog")
        val match = insert(
            day = nov10,
            profileId = cibProfileId,
            categoryId = diningCategoryId,
            merchantId = "m-flash",
            amountMinor = 5_000,
            syncState = OutboxState.PENDING,
        )
        insert(day = nov10, profileId = cibProfileId, categoryId = shoppingCategoryId, merchantId = "m-flash", amountMinor = 5_000, syncState = OutboxState.PENDING)
        insert(day = nov10, profileId = hsbcProfileId, categoryId = diningCategoryId, merchantId = "m-flash", amountMinor = 5_000, syncState = OutboxState.PENDING)
        insert(day = nov10, profileId = cibProfileId, categoryId = diningCategoryId, merchantId = null, amountMinor = 5_000, syncState = OutboxState.PENDING)
        insert(day = nov10, profileId = cibProfileId, categoryId = diningCategoryId, merchantId = "m-flash", amountMinor = 9_000, syncState = OutboxState.PENDING)
        insert(day = nov10, profileId = cibProfileId, categoryId = diningCategoryId, merchantId = "m-flash", amountMinor = 5_000, syncState = OutboxState.SYNCED)
        insert(day = oct25, profileId = cibProfileId, categoryId = diningCategoryId, merchantId = "m-flash", amountMinor = 5_000, syncState = OutboxState.PENDING)

        val filter = TransactionFilter(
            profile = ProfileFilter.Selected(cibProfileId),
            categoryId = diningCategoryId,
            merchantId = "m-flash",
            from = nov1,
            toInclusive = nov20,
            minAmountMinor = 4_000,
            maxAmountMinor = 6_000,
            syncState = OutboxState.PENDING,
        )
        val rows = repository.observeTransactions(filter, limit = 10).first()

        assertEquals(listOf(match), rows.map { it.transaction.id })
        assertEquals(1, repository.observeTransactionCount(filter).first())
    }

    @Test
    fun newestAndOldestSortByOccurredAt() = runBlocking {
        val first = insert(day = nov1)
        val third = insert(day = nov20)
        val second = insert(day = nov10)

        val newest = repository.observeTransactions(
            TransactionFilter(sort = TransactionSort.NEWEST),
            limit = 10,
        ).first()
        assertEquals(listOf(third, second, first), newest.map { it.transaction.id })

        val oldest = repository.observeTransactions(
            TransactionFilter(sort = TransactionSort.OLDEST),
            limit = 10,
        ).first()
        assertEquals(listOf(first, second, third), oldest.map { it.transaction.id })
    }

    @Test
    fun amountSortsUseMinorUnits() = runBlocking {
        val middle = insert(day = nov10, amountMinor = 5_000)
        val highest = insert(day = nov10, amountMinor = 9_000)
        val lowest = insert(day = nov10, amountMinor = 1_000)

        val descending = repository.observeTransactions(
            TransactionFilter(sort = TransactionSort.AMOUNT_DESC),
            limit = 10,
        ).first()
        assertEquals(listOf(highest, middle, lowest), descending.map { it.transaction.id })

        val ascending = repository.observeTransactions(
            TransactionFilter(sort = TransactionSort.AMOUNT_ASC),
            limit = 10,
        ).first()
        assertEquals(listOf(lowest, middle, highest), ascending.map { it.transaction.id })
    }

    @Test
    fun merchantSortUsesTheAliasThenTheNameCaseInsensitively() = runBlocking {
        insertMerchant(id = "m-zebra", name = "AAA Store", alias = "zebra")
        insertMerchant(id = "m-middle", name = "MMM Store", alias = null)
        insertMerchant(id = "m-alpha", name = "zzz", alias = "alpha")
        insert(day = nov10, merchantId = "m-zebra")
        insert(day = nov10, merchantId = "m-middle")
        insert(day = nov10, merchantId = "m-alpha")

        val rows = repository.observeTransactions(
            TransactionFilter(sort = TransactionSort.MERCHANT_ASC),
            limit = 10,
        ).first()

        assertEquals(
            listOf("alpha", "MMM Store", "zebra"),
            rows.map { it.merchantAlias ?: it.merchantName },
        )
    }

    @Test
    fun everySortKeepsAStableTieBreaker() = runBlocking {
        repeat(3) { insert(day = nov10, amountMinor = 5_000) }

        TransactionSort.entries.forEach { sort ->
            val first = repository.observeTransactions(
                TransactionFilter(sort = sort),
                limit = 10,
            ).first().map { it.transaction.id }
            val second = repository.observeTransactions(
                TransactionFilter(sort = sort),
                limit = 10,
            ).first().map { it.transaction.id }

            assertEquals("$sort must be deterministic", first, second)
            assertEquals("$sort must not duplicate rows", 3, first.toSet().size)
        }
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
        repeat(3) { insert(day = nov10, categoryId = shoppingCategoryId) }
        repeat(2) { insert(day = nov10, categoryId = diningCategoryId) }

        val filter = TransactionFilter(categoryId = shoppingCategoryId)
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
            profile = ProfileFilter.Unassigned,
            merchantId = "missing-merchant",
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
        insertMerchant(id = "m-flash", name = "Flash Technolog")
        insertMerchant(id = "m-uber", name = "Uber Pay", alias = "Uber")
        insert(day = nov10, bankId = "CIB", merchantId = "m-flash")

        val store = RoomTransactionFilterOptionsStore(
            profileDao = database.profileDao(),
            categoryDao = database.categoryDao(),
            merchantDao = database.merchantDao(),
        )
        val options = store.observeOptions().first()

        // Wallets come from live profiles only; the seeded Cash group has no
        // wallet of its own.
        assertFalse(options.profiles.any { it.id == cashProfileId })
        assertTrue(options.profiles.any { it.id == cibProfileId && it.label == "CIB 4017" })

        val shopping = options.categories.first { it.id == shoppingCategoryId }
        assertEquals("Shopping", shopping.label)
        assertNotNull("category icon is carried for the picker swatch", shopping.iconKey)
        assertNotNull("category color is carried for the picker swatch", shopping.colorHex)

        // Alias wins over the raw merchant spelling.
        assertEquals(
            listOf("Flash Technolog", "Uber"),
            options.merchants.map { it.label },
        )
        assertEquals("m-uber", options.merchants.first { it.label == "Uber" }.id)
    }

    private suspend fun insertMerchant(
        id: String,
        name: String,
        alias: String? = null,
    ) {
        database.merchantDao().insert(
            MerchantEntity(
                id = id,
                name = name,
                normalizedName = name.uppercase(),
                alias = alias,
                categoryId = shoppingCategoryId,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    private suspend fun insert(
        day: LocalDate,
        bankId: String? = "CIB",
        profileId: String? = null,
        categoryId: String? = null,
        merchantId: String? = null,
        amountMinor: Long = 8721,
        currency: String = "EGP",
        syncState: OutboxState? = null,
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
                amountMinor = amountMinor,
                currency = currency,
                direction = Direction.DEBIT,
                merchant = "Flash Technolog",
                merchantNormalized = "FLASH TECHNOLOG",
                merchantId = merchantId,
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
        if (syncState != null) {
            database.outboxDao().insert(
                OutboxEntity(
                    entityType = OutboxEntityType.TRANSACTION,
                    entityId = id.toString(),
                    state = syncState,
                    createdAt = now,
                ),
            )
        }
        return id
    }
}
