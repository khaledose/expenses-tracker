package com.expensetracker.data.repository

import androidx.room.Room
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionDraft
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionFilter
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TransactionFeedStoreTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository

    private val now: Instant = Instant.parse("2026-11-25T10:00:00Z")

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            ExpensesDatabase::class.java,
        )
            .allowMainThreadQueries()
            .build()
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
    fun feedReturnsNewestFirstWithSenderAndLiveSyncState() = runBlocking {
        val olderDraft = draft(
            occurredAt = Instant.parse("2026-11-20T09:00:00Z"),
        )
        val newerDraft = draft(
            occurredAt = Instant.parse("2026-11-24T09:00:00Z"),
        )
        repository.persist(rawSms("fp-older", "CIB"), olderDraft, now)
        repository.persist(rawSms("fp-newer", "HSBC"), newerDraft, now)
        repository.markRetry(newerDraft.id, "TIMEOUT", now.plusSeconds(60))

        val feed = repository.observeTransactions(TransactionFilter.ALL, 10).first()

        assertEquals(listOf(newerDraft.id, olderDraft.id), feed.map { it.transaction.id })
        assertEquals("HSBC", feed[0].sender)
        assertEquals(OutboxState.PENDING, feed[0].syncState)
        assertEquals(1, feed[0].syncAttemptCount)
        assertEquals("TIMEOUT", feed[0].syncLastError)
        assertEquals(now.plusSeconds(60), feed[0].syncNextAttemptAt)
        assertEquals("CIB", feed[1].sender)
        assertEquals(OutboxState.PENDING, feed[1].syncState)
        assertEquals(0, feed[1].syncAttemptCount)
    }

    @Test
    fun feedLimitCapsTheRowsReturned() = runBlocking {
        repeat(3) { index ->
            repository.persist(
                rawSms("fp-$index", "CIB"),
                draft(occurredAt = now.minusSeconds(index.toLong())),
                now,
            )
        }

        val feed = repository.observeTransactions(
            filter = TransactionFilter.ALL,
            limit = 2,
        ).first()

        assertEquals(2, feed.size)
    }

    @Test
    fun transactionWithoutOutboxRowIsStillVisible() = runBlocking {
        val rawSmsId = database.rawSmsDao().insert(rawSms("fp-no-outbox", "CIB").toEntity())
        val draft = draft()
        database.transactionDao().insert(draft.toEntity(rawSmsId))

        val feed = repository.observeTransactions(TransactionFilter.ALL, 10).first()

        assertEquals(1, feed.size)
        assertEquals("CIB", feed.single().sender)
        assertNull(feed.single().syncState)
        assertEquals(0, feed.single().syncAttemptCount)
        assertNull(feed.single().syncLastError)
    }

    @Test
    fun nonPositiveLimitIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            repository.observeTransactions(TransactionFilter.ALL, 0)
        }
    }

    @Test
    fun globalDateFiltersNarrowTheFeed() = runBlocking {
        val cibOld = draft(
            bankId = "CIB",
            occurredAt = Instant.parse("2026-11-20T09:00:00Z"),
        )
        val hsbcNew = draft(
            bankId = "HSBC",
            occurredAt = Instant.parse("2026-11-24T09:00:00Z"),
        )
        val cibNew = draft(
            bankId = "CIB",
            occurredAt = Instant.parse("2026-11-24T10:00:00Z"),
        )
        repository.persist(rawSms("fp-cib-old", "CIB"), cibOld, now)
        repository.persist(rawSms("fp-hsbc-new", "HSBC"), hsbcNew, now)
        repository.persist(rawSms("fp-cib-new", "CIB"), cibNew, now)

        val filtered = repository.observeTransactions(
            filter = TransactionFilter(
                from = LocalDate.of(2026, 11, 21),
                toInclusive = LocalDate.of(2026, 11, 25),
            ),
            limit = 10,
        ).first()

        assertEquals(listOf(cibNew.id, hsbcNew.id), filtered.map { it.transaction.id })
        assertEquals(3, repository.observeTransactionCount(TransactionFilter.ALL).first())
        assertEquals(
            2,
            repository.observeTransactionCount(
                TransactionFilter(from = LocalDate.of(2026, 11, 21)),
            ).first(),
        )
    }

    @Test
    fun sortOrderReachesTheSqlQuery() = runBlocking {
        val small = draft(
            occurredAt = Instant.parse("2026-11-24T09:00:00Z"),
        )
        val large = draft(
            occurredAt = Instant.parse("2026-11-20T09:00:00Z"),
        )
        repository.persist(rawSms("fp-small", "CIB"), small, now)
        repository.persist(rawSms("fp-large", "CIB"), large, now)

        val oldest = repository.observeTransactions(
            TransactionFilter(sort = TransactionSort.OLDEST),
            10,
        ).first()
        assertEquals(listOf(large.id, small.id), oldest.map { it.transaction.id })

        val newest = repository.observeTransactions(
            TransactionFilter(sort = TransactionSort.NEWEST),
            10,
        ).first()
        assertEquals(listOf(small.id, large.id), newest.map { it.transaction.id })
    }

    @Test
    fun editingATransactionUpdatesFieldsAndRequeuesTheOutbox() = runBlocking {
        val original = draft(bankId = "CIB")
        repository.persist(rawSms("fp-edit", "CIB"), original, now)
        repository.markSynced(original.id)
        assertEquals(OutboxState.SYNCED, repository.findOutbox(original.id)?.state)

        val edited = repository.updateTransaction(
            id = original.id,
            edit = TransactionEdit(
                amountMinor = 5000,
                currency = "USD",
                direction = Direction.CREDIT,
                occurredOn = LocalDate.of(2026, 11, 26),
                occurredTime = LocalTime.of(10, 30),
                merchant = "  Corrected   Merchant  ",
                category = Category.DINING,
                instrumentType = InstrumentType.DEBIT_CARD,
                instrumentLast4 = "1234",
                reference = "REF-1",
            ),
            now = now,
        )

        assertTrue(edited)
        val stored = requireNotNull(repository.findTransaction(original.id))
        assertEquals(5000, stored.amountMinor)
        assertEquals("USD", stored.currency)
        assertEquals(Direction.CREDIT, stored.direction)
        assertEquals(LocalDate.of(2026, 11, 26), stored.occurredOn)
        assertEquals(LocalTime.of(10, 30), stored.occurredTime)
        assertEquals(Instant.parse("2026-11-26T08:30:00Z"), stored.occurredAt)
        assertEquals("Corrected Merchant", stored.merchant)
        assertEquals("CORRECTED MERCHANT", stored.merchantNormalized)
        assertEquals(Category.DINING, stored.category)
        assertEquals(InstrumentType.DEBIT_CARD, stored.instrumentType)
        assertEquals("1234", stored.instrumentLast4)
        assertEquals("REF-1", stored.reference)
        assertEquals(ParseStatus.PARSED, stored.parseStatus)
        assertEquals(1.0, stored.confidence, 0.0)
        assertEquals(now, stored.updatedAt)

        val outbox = requireNotNull(repository.findOutbox(original.id))
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(0, outbox.attemptCount)
        assertNull(outbox.lastError)
        assertNull(outbox.nextAttemptAt)
    }

    @Test
    fun editingATransactionWithoutAnOutboxRowCreatesAPendingOne() = runBlocking {
        val rawSmsId = database.rawSmsDao().insert(rawSms("fp-no-outbox-edit", "CIB").toEntity())
        val original = draft(bankId = "CIB")
        database.transactionDao().insert(original.toEntity(rawSmsId))
        assertNull(repository.findOutbox(original.id))

        val edited = repository.updateTransaction(
            id = original.id,
            edit = TransactionEdit(
                amountMinor = 1234,
                currency = "EGP",
                direction = Direction.DEBIT,
                occurredOn = LocalDate.of(2026, 11, 25),
                occurredTime = LocalTime.of(11, 2),
                merchant = "Corrected",
                category = Category.OTHER,
                instrumentType = InstrumentType.ACCOUNT,
                instrumentLast4 = null,
                reference = null,
            ),
            now = now,
        )

        assertTrue(edited)
        val outbox = requireNotNull(repository.findOutbox(original.id))
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(0, outbox.attemptCount)
    }

    @Test
    fun editingAMissingTransactionReturnsFalse() = runBlocking {
        val edited = repository.updateTransaction(
            id = UUID.randomUUID(),
            edit = TransactionEdit(
                amountMinor = 100,
                currency = "EGP",
                direction = Direction.DEBIT,
                occurredOn = LocalDate.of(2026, 11, 25),
                occurredTime = LocalTime.of(11, 2),
                merchant = null,
                category = Category.OTHER,
                instrumentType = InstrumentType.ACCOUNT,
                instrumentLast4 = null,
                reference = null,
            ),
            now = now,
        )

        assertFalse(edited)
    }

    private fun rawSms(fingerprint: String, sender: String): RawSmsDraft = RawSmsDraft(
        fingerprint = fingerprint,
        sender = sender,
        body = "synthetic fixture-free body",
        receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
        subscriptionId = null,
        bankId = sender,
    )

    private fun draft(
        id: UUID = UUID.randomUUID(),
        bankId: String = "CIB",
        occurredAt: Instant = Instant.parse("2026-11-25T09:02:00Z"),
    ): TransactionDraft = TransactionDraft(
        id = id,
        bankId = bankId,
        occurredAt = occurredAt,
        occurredOn = LocalDate.of(2026, 11, 25),
        occurredTime = LocalTime.of(11, 2),
        timePrecision = TimePrecision.EXACT,
        receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
        amountMinor = 8721,
        currency = "EGP",
        direction = Direction.DEBIT,
        merchant = "Flash Technolog",
        merchantNormalized = "FLASH TECHNOLOG",
        category = Category.SHOPPING,
        channel = Channel.CARD,
        instrumentType = InstrumentType.CREDIT_CARD,
        instrumentLast4 = "4017",
        reference = null,
        parseStatus = ParseStatus.PARSED,
        confidence = 0.75,
        parserMode = ParserMode.RULES,
        parserVersion = "rules-1",
        createdAt = Instant.parse("2026-11-25T09:05:00Z"),
        updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
    )
}
