package com.expensetracker.data.repository

import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testCashProfile
import com.expensetracker.data.sync.buildTransactionsBody
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.ui.transactions.TransactionCreateDraft
import com.expensetracker.ui.transactions.TransactionCreateParseResult
import com.expensetracker.ui.transactions.TransactionCreateParser
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ManualTransactionPersistenceTest {

    private lateinit var database: com.expensetracker.data.local.ExpensesDatabase
    private lateinit var repository: TransactionRepository

    private val now: Instant = Instant.parse("2026-11-26T11:45:00Z")

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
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
    fun createWritesTheRowAndAPendingOutboxRowAtomically() = runBlocking {
        val cashId = insertCashWallet()
        val categoryId = SeedData.categoryId(Category.GROCERIES)

        val created = repository.createManualTransaction(
            ManualTransaction(
                amountMinor = 45075,
                currency = "EGP",
                direction = Direction.DEBIT,
                occurredOn = LocalDate.of(2026, 11, 26),
                occurredTime = LocalTime.of(13, 45),
                merchant = "Corner Shop",
                category = Category.GROCERIES,
                categoryId = categoryId,
                profileId = cashId,
                notes = "Weekly shop",
            ),
            now = now,
        )

        assertEquals(1, database.transactionDao().count())
        assertEquals(0, database.rawSmsDao().count())

        val stored = requireNotNull(repository.findTransaction(created.id))
        assertNull(stored.rawSmsId)
        assertNull(stored.bankId)
        assertEquals(cashId, stored.profileId)
        assertEquals(categoryId, stored.categoryId)
        assertEquals(Category.GROCERIES, stored.category)
        assertEquals(45075, stored.amountMinor)
        assertEquals("EGP", stored.currency)
        assertEquals(Direction.DEBIT, stored.direction)
        assertEquals(LocalDate.of(2026, 11, 26), stored.occurredOn)
        assertEquals(LocalTime.of(13, 45), stored.occurredTime)
        // Cairo is UTC+2 in November.
        assertEquals(Instant.parse("2026-11-26T11:45:00Z"), stored.occurredAt)
        assertEquals(TimePrecision.EXACT, stored.timePrecision)
        assertEquals("Corner Shop", stored.merchant)
        assertEquals("CORNER SHOP", stored.merchantNormalized)
        assertEquals("Weekly shop", stored.notes)
        assertEquals(TransactionOrigin.MANUAL, stored.origin)
        assertEquals(ParseStatus.PARSED, stored.parseStatus)
        assertEquals(1.0, stored.confidence, 0.0)
        assertEquals(ParserMode.RULES, stored.parserMode)
        assertEquals(ManualTransaction.PARSER_VERSION, stored.parserVersion)
        assertEquals(now, stored.createdAt)
        assertEquals(now, stored.updatedAt)

        val outbox = requireNotNull(repository.findOutbox(created.id))
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(0, outbox.attemptCount)
        assertNull(outbox.lastError)
        assertNull(outbox.nextAttemptAt)
        assertEquals(1, repository.outboxCount(OutboxState.PENDING))
    }

    @Test
    fun syncPayloadCarriesOriginNotesAndANullBank() = runBlocking {
        val cashId = insertCashWallet()
        val categoryId = SeedData.categoryId(Category.GROCERIES)
        val created = repository.createManualTransaction(
            ManualTransaction(
                amountMinor = 1250,
                currency = "EGP",
                direction = Direction.DEBIT,
                occurredOn = LocalDate.of(2026, 11, 26),
                occurredTime = LocalTime.of(8, 30),
                merchant = null,
                category = Category.GROCERIES,
                categoryId = categoryId,
                profileId = cashId,
                notes = "Bakery",
            ),
            now = now,
        )

        val body = Json.parseToJsonElement(buildTransactionsBody(listOf(created)))
            .jsonObject["transactions"]!!
            .jsonArray
            .single()
            .jsonObject

        assertEquals(JsonNull, body["bankCode"])
        assertEquals("MANUAL", body["origin"]!!.jsonPrimitive.content)
        assertEquals("Bakery", body["notes"]!!.jsonPrimitive.content)
        assertEquals(cashId, body["profileClientId"]!!.jsonPrimitive.content)
        assertEquals(categoryId, body["categoryClientId"]!!.jsonPrimitive.content)
        // Raw SMS identity and sender never cross the wire.
        assertNull(body["rawSmsId"])
        assertNull(body["sender"])
        assertNull(body["body"])
    }

    @Test
    fun editingKeepsTheRawLinkAndProvenanceAndRequeues() = runBlocking {
        val original = com.expensetracker.data.local.testTransaction(
            rawSmsId = database.rawSmsDao().insert(com.expensetracker.data.local.rawSmsEntity()),
            bankId = "CIB",
            origin = TransactionOrigin.SMS,
        )
        database.transactionDao().insert(original)
        database.outboxDao().insert(
            com.expensetracker.data.local.OutboxEntity(
                entityType = com.expensetracker.domain.model.OutboxEntityType.TRANSACTION,
                entityId = original.id,
                state = OutboxState.SYNCED,
                createdAt = now,
            ),
        )

        val cashId = insertCashWallet()
        val categoryId = SeedData.categoryId(Category.DINING)
        val updated = repository.updateTransaction(
            id = java.util.UUID.fromString(original.id),
            edit = TransactionEdit(
                amountMinor = 9900,
                currency = "EGP",
                direction = Direction.DEBIT,
                occurredOn = LocalDate.of(2026, 11, 26),
                occurredTime = LocalTime.of(20, 15),
                merchant = "Dinner",
                category = Category.DINING,
                instrumentType = InstrumentType.CREDIT_CARD,
                instrumentLast4 = "4017",
                reference = "REF-9",
                categoryId = categoryId,
                profileId = cashId,
                notes = "Birthday",
            ),
            now = now,
        )

        assertTrue(updated)
        val stored = requireNotNull(repository.findTransaction(java.util.UUID.fromString(original.id)))
        assertEquals(original.rawSmsId, stored.rawSmsId)
        assertEquals("CIB", stored.bankId)
        assertEquals(TransactionOrigin.SMS, stored.origin)
        assertEquals(original.parserVersion, stored.parserVersion)
        assertEquals(categoryId, stored.categoryId)
        assertEquals(cashId, stored.profileId)
        assertEquals("Birthday", stored.notes)
        assertEquals("Dinner", stored.merchant)
        assertEquals(9900, stored.amountMinor)
        assertEquals(ParseStatus.PARSED, stored.parseStatus)
        assertEquals(1.0, stored.confidence, 0.0)

        val outbox = requireNotNull(repository.findOutbox(java.util.UUID.fromString(original.id)))
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(0, outbox.attemptCount)
    }

    @Test
    fun manualEntryWithNoCashWalletStaysUnassignedAndCreatesNoWallet() = runBlocking {
        assertNull("fresh install has no Cash wallet", database.profileDao().findCash())

        val options = RoomTransactionEditorOptionsStore(
            profileDao = database.profileDao(),
            categoryDao = database.categoryDao(),
            merchantDao = database.merchantDao(),
        ).observeOptions().first()
        assertNull(options.cashProfileId)
        assertTrue(options.profiles.isEmpty())

        val today = LocalDate.of(2026, 11, 26)
        val draft = TransactionCreateDraft.initial(
            today = today,
            time = LocalTime.of(9, 30),
            cashProfileId = options.cashProfileId,
        ).copy(
            amount = "45.00",
            merchant = "Corner Shop",
            categoryId = SeedData.categoryId(Category.GROCERIES),
        )
        assertNull("the create draft starts Unassigned", draft.profileId)
        val manual = (
            TransactionCreateParser.parse(draft, options, today = today) as
                TransactionCreateParseResult.Valid
            ).manual
        assertNull(manual.profileId)

        val created = repository.createManualTransaction(manual, now)
        assertNull(repository.findTransaction(created.id)?.profileId)
        assertEquals("manual entry never auto-creates a Cash wallet", 0, database.profileDao().count())
    }

    @Test
    fun merchantAndNotesStayNullWhenTheUserLeavesThemBlank() = runBlocking {
        val cashId = insertCashWallet()
        val created = repository.createManualTransaction(
            ManualTransaction(
                amountMinor = 100,
                currency = "EGP",
                direction = Direction.CREDIT,
                occurredOn = LocalDate.of(2026, 11, 26),
                occurredTime = LocalTime.of(0, 0),
                merchant = "   ",
                category = Category.INCOME,
                categoryId = SeedData.categoryId(Category.INCOME),
                profileId = cashId,
                notes = "  ",
            ),
            now = now,
        )

        val stored = requireNotNull(repository.findTransaction(created.id))
        assertNull(stored.merchant)
        assertNull(stored.merchantNormalized)
        assertNull(stored.notes)
        assertEquals(Channel.CARD, stored.channel)
        assertEquals(InstrumentType.ACCOUNT, stored.instrumentType)
    }

    @Test
    fun manualReferenceIsNormalizedAndPersisted() = runBlocking {
        val cashId = insertCashWallet()
        val created = repository.createManualTransaction(
            ManualTransaction(
                amountMinor = 2500,
                currency = "EGP",
                direction = Direction.DEBIT,
                occurredOn = LocalDate.of(2026, 11, 26),
                occurredTime = LocalTime.of(8, 30),
                merchant = "Corner Shop",
                category = Category.GROCERIES,
                categoryId = SeedData.categoryId(Category.GROCERIES),
                profileId = cashId,
                notes = null,
                reference = "  Ref   8842 ",
            ),
            now = now,
        )

        val stored = requireNotNull(repository.findTransaction(created.id))
        assertEquals("Ref 8842", stored.reference)
    }

    @Test
    fun blankManualReferenceStaysNull() = runBlocking {
        val cashId = insertCashWallet()
        val created = repository.createManualTransaction(
            ManualTransaction(
                amountMinor = 2500,
                currency = "EGP",
                direction = Direction.DEBIT,
                occurredOn = LocalDate.of(2026, 11, 26),
                occurredTime = LocalTime.of(8, 30),
                merchant = "Corner Shop",
                category = Category.GROCERIES,
                categoryId = SeedData.categoryId(Category.GROCERIES),
                profileId = cashId,
                notes = null,
                reference = "   ",
            ),
            now = now,
        )

        assertNull(requireNotNull(repository.findTransaction(created.id)).reference)
    }

    private suspend fun insertCashWallet(): String {
        val profile = testCashProfile()
        database.profileDao().insert(profile)
        return profile.id
    }
}
