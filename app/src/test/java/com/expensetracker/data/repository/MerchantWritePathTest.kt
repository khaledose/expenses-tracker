package com.expensetracker.data.repository

import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.MerchantEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.sync.buildTransactionsBody
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionDraft
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.ui.transactions.TransactionsText
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
 * T04 merchant write path: creation/dedupe, parser-vs-merchant category
 * precedence, explicit user category, edit attachment, alias display, and the
 * local-only guarantee for merchant columns.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MerchantWritePathTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository

    private val now: Instant = Instant.parse("2026-11-26T10:00:00Z")
    private val shoppingId = SeedData.categoryId(Category.SHOPPING)
    private val diningId = SeedData.categoryId(Category.DINING)
    private val incomeId = SeedData.categoryId(Category.INCOME)

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        repository = TransactionRepository(
            database = database,
            rawSmsDao = database.rawSmsDao(),
            transactionDao = database.transactionDao(),
            outboxDao = database.outboxDao(),
            merchantDao = database.merchantDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun newMerchantIsCreatedOnceAndDeduplicatedByNormalizedName() = runBlocking {
        val first = draft(
            merchant = "  Flash   Technolog ",
            category = Category.SHOPPING,
            categoryId = shoppingId,
        )
        val second = draft(
            merchant = "flash technolog",
            category = Category.DINING,
            categoryId = diningId,
        )

        repository.persist(rawSms("fp-first"), first, now)
        repository.persist(rawSms("fp-second"), second, now)

        assertEquals(1, database.merchantDao().count())
        val merchant = database.merchantDao().listActive().single()
        assertEquals("Flash Technolog", merchant.name)
        assertEquals("FLASH TECHNOLOG", merchant.normalizedName)
        assertNull(merchant.alias)
        assertEquals(shoppingId, merchant.categoryId)

        val storedFirst = requireNotNull(repository.findTransaction(first.id))
        val storedSecond = requireNotNull(repository.findTransaction(second.id))
        assertEquals(merchant.id, storedFirst.merchantId)
        assertEquals(merchant.id, storedSecond.merchantId)
        assertEquals("Flash Technolog", storedFirst.merchant)
        // The raw spelling is kept on the row even when the canonical merchant
        // already exists.
        assertEquals("flash technolog", storedSecond.merchant)
        assertEquals("FLASH TECHNOLOG", storedSecond.merchantNormalized)
    }

    @Test
    fun automaticRowUsesTheMerchantCategoryAndKeepsTheAlias() = runBlocking {
        insertMerchant(
            id = "merchant-flash",
            name = "Flash Technolog",
            alias = "Flash",
            categoryId = shoppingId,
        )
        val row = draft(
            merchant = "FLASH TECHNOLOG",
            category = Category.DINING,
            categoryId = diningId,
        )

        repository.persist(rawSms("fp-automatic"), row, now)

        val stored = requireNotNull(repository.findTransaction(row.id))
        assertEquals("merchant-flash", stored.merchantId)
        // Merchant mapping wins over the parser category.
        assertEquals(shoppingId, stored.categoryId)
        val merchant = requireNotNull(database.merchantDao().findById("merchant-flash"))
        assertEquals("Flash", merchant.alias)
        assertEquals(shoppingId, merchant.categoryId)

        val feedRow = repository.observeTransactions(TransactionFilter.ALL, 10).first().single()
        assertEquals("Flash", feedRow.merchantAlias)
        assertEquals("Flash Technolog", feedRow.merchantName)
        assertEquals("Flash", TransactionsText.merchantOrCategory(feedRow))
        assertEquals("Shopping", feedRow.categoryName)
    }

    @Test
    fun manualCreateKeepsTheExplicitCategoryWithoutRewritingTheMerchant() = runBlocking {
        insertMerchant(
            id = "merchant-flash",
            name = "Flash Technolog",
            alias = "Flash",
            categoryId = shoppingId,
        )

        val created = repository.createManualTransaction(
            ManualTransaction(
                amountMinor = 45075,
                currency = "EGP",
                direction = Direction.DEBIT,
                occurredOn = LocalDate.of(2026, 11, 26),
                occurredTime = LocalTime.of(13, 45),
                merchant = " Flash   Technolog ",
                category = Category.DINING,
                categoryId = diningId,
                profileId = null,
                notes = null,
            ),
            now = now,
        )

        val stored = requireNotNull(repository.findTransaction(created.id))
        assertEquals("merchant-flash", stored.merchantId)
        assertEquals("Flash Technolog", stored.merchant)
        // The user's explicit row category wins.
        assertEquals(diningId, stored.categoryId)

        val merchant = requireNotNull(database.merchantDao().findById("merchant-flash"))
        assertEquals(shoppingId, merchant.categoryId)
        assertEquals("Flash", merchant.alias)
    }

    @Test
    fun editAttachesTheMerchantButNeverMovesTheMapping() = runBlocking {
        insertMerchant(
            id = "merchant-new-shop",
            name = "New Shop",
            alias = "The Shop",
            categoryId = shoppingId,
        )
        val original = testTransaction(origin = TransactionOrigin.SMS)
        database.transactionDao().insert(original)

        val updated = repository.updateTransaction(
            id = UUID.fromString(original.id),
            edit = edit(merchant = "new   shop", category = Category.DINING, categoryId = diningId),
            now = now,
        )

        assertTrue(updated)
        val stored = requireNotNull(repository.findTransaction(UUID.fromString(original.id)))
        // Edit preserves the user's chosen category and only attaches the
        // existing merchant identity.
        assertEquals(diningId, stored.categoryId)
        assertEquals("merchant-new-shop", stored.merchantId)
        assertEquals("new shop", stored.merchant)
        val mapping = requireNotNull(database.merchantDao().findById("merchant-new-shop"))
        assertEquals(shoppingId, mapping.categoryId)
        assertEquals("The Shop", mapping.alias)

        // A brand-new name creates a merchant seeded from the edit's category;
        // the mapping is not touched again afterwards.
        val renamed = repository.updateTransaction(
            id = UUID.fromString(original.id),
            edit = edit(merchant = "Brand New", category = Category.INCOME, categoryId = incomeId),
            now = now.plusSeconds(5),
        )
        assertTrue(renamed)
        val storedRenamed = requireNotNull(repository.findTransaction(UUID.fromString(original.id)))
        assertEquals(incomeId, storedRenamed.categoryId)
        val newMapping = requireNotNull(
            database.merchantDao().findActiveByNormalizedName("BRAND NEW"),
        )
        assertEquals(storedRenamed.merchantId, newMapping.id)
        assertEquals(incomeId, newMapping.categoryId)
        assertEquals(shoppingId, mapping.categoryId)
    }

    @Test
    fun feedShowsTheAliasWhileSyncKeepsOnlyTheRawMerchant() = runBlocking {
        insertMerchant(
            id = "merchant-flash",
            name = "Flash Technolog",
            alias = "Flash",
            categoryId = shoppingId,
        )
        val row = draft(merchant = "Flash Technolog", categoryId = shoppingId)

        repository.persist(rawSms("fp-sync"), row, now)
        val stored = requireNotNull(repository.findTransaction(row.id))

        val feedRow = repository.observeTransactions(TransactionFilter.ALL, 10).first().single()
        assertEquals("Flash", TransactionsText.merchantOrCategory(feedRow))
        assertEquals("Flash Technolog", feedRow.transaction.merchant)

        val payload = Json.parseToJsonElement(buildTransactionsBody(listOf(stored)))
            .jsonObject["transactions"]!!
            .jsonArray
            .single()
            .jsonObject
        assertEquals("Flash Technolog", payload["merchant"]!!.jsonPrimitive.content)
        // Merchant mapping columns and identifiers stay local.
        assertFalse(payload.containsKey("merchantId"))
        assertFalse(payload.containsKey("merchantName"))
        assertFalse(payload.containsKey("merchantNormalized"))
        assertFalse(payload.containsKey("alias"))
    }

    @Test
    fun smsPersistenceForRawAttachesTheMerchantAtomically() = runBlocking {
        val raw = repository.insertRawSms(rawSms("fp-raw")) as RawSmsInsertResult.Inserted
        val row = draft(merchant = "Flash Technolog", categoryId = shoppingId)

        val result = repository.persistTransactionForRaw(raw.rawSmsId, row, now)

        assertTrue(result is RawTransactionPersistResult.Inserted)
        val stored = requireNotNull(repository.findTransaction(row.id))
        val merchant = requireNotNull(database.merchantDao().findActiveByNormalizedName("FLASH TECHNOLOG"))
        assertEquals(merchant.id, stored.merchantId)
        assertEquals(shoppingId, merchant.categoryId)
        assertEquals(shoppingId, stored.categoryId)
    }

    @Test
    fun blankMerchantLeavesTheRowUnlinked() = runBlocking {
        val row = draft(merchant = "   ", categoryId = shoppingId)

        repository.persist(rawSms("fp-blank"), row, now)

        val stored = requireNotNull(repository.findTransaction(row.id))
        assertNull(stored.merchant)
        assertNull(stored.merchantNormalized)
        assertNull(stored.merchantId)
        assertEquals(0, database.merchantDao().count())
    }

    private suspend fun insertMerchant(
        id: String,
        name: String,
        alias: String?,
        categoryId: String,
    ) {
        database.merchantDao().insert(
            MerchantEntity(
                id = id,
                name = name,
                normalizedName = name.uppercase(),
                alias = alias,
                categoryId = categoryId,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    private fun rawSms(fingerprint: String): RawSmsDraft = RawSmsDraft(
        fingerprint = fingerprint,
        sender = "CIB",
        body = "Your credit card ending with#4017 was charged for EGP 87.21",
        receivedAt = Instant.parse("2026-11-26T09:05:00Z"),
        subscriptionId = null,
        bankId = "CIB",
    )

    private fun draft(
        id: UUID = UUID.randomUUID(),
        merchant: String?,
        category: Category = Category.SHOPPING,
        categoryId: String? = shoppingId,
    ): TransactionDraft = TransactionDraft(
        id = id,
        bankId = "CIB",
        occurredAt = Instant.parse("2026-11-26T09:02:00Z"),
        occurredOn = LocalDate.of(2026, 11, 26),
        occurredTime = LocalTime.of(11, 2),
        timePrecision = TimePrecision.EXACT,
        receivedAt = Instant.parse("2026-11-26T09:05:00Z"),
        amountMinor = 8721,
        currency = "EGP",
        direction = Direction.DEBIT,
        merchant = merchant,
        category = category,
        categoryId = categoryId,
        channel = Channel.CARD,
        instrumentType = InstrumentType.CREDIT_CARD,
        instrumentLast4 = "4017",
        reference = null,
        parseStatus = ParseStatus.PARSED,
        confidence = 0.75,
        parserMode = ParserMode.RULES,
        parserVersion = "rules-1",
        createdAt = Instant.parse("2026-11-26T09:05:00Z"),
        updatedAt = Instant.parse("2026-11-26T09:05:00Z"),
    )

    private fun edit(
        merchant: String?,
        category: Category,
        categoryId: String?,
    ): TransactionEdit = TransactionEdit(
        amountMinor = 9900,
        currency = "EGP",
        direction = Direction.DEBIT,
        occurredOn = LocalDate.of(2026, 11, 26),
        occurredTime = LocalTime.of(20, 15),
        merchant = merchant,
        category = category,
        instrumentType = InstrumentType.CREDIT_CARD,
        instrumentLast4 = "4017",
        reference = null,
        categoryId = categoryId,
        profileId = null,
        notes = null,
    )
}
