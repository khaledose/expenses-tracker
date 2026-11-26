package com.expensetracker.data.repository

import androidx.room.Room
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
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
import com.expensetracker.domain.model.TransactionOrigin
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class TransactionRepositoryTest {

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
    fun persistInsertsRawSmsTransactionAndOutboxTogether() = runBlocking {
        val draft = draft()
        val result = repository.persist(rawSms("fp-1"), draft, now)

        assertTrue(result is PersistResult.Inserted)
        result as PersistResult.Inserted
        assertEquals(draft.id, result.transactionId)
        assertEquals(1, repository.rawSmsCount())
        assertEquals(1, repository.transactionCount())
        assertEquals(1, repository.outboxCount(OutboxState.PENDING))

        val stored = repository.findTransaction(draft.id)
        assertNotNull(stored)
        assertEquals(result.rawSmsId, stored!!.rawSmsId)
        assertEquals(draft.amountMinor, stored.amountMinor)
        assertEquals(draft.occurredAt, stored.occurredAt)
        assertEquals("Flash Technolog", stored.merchant)

        val outbox = repository.findOutbox(draft.id)
        assertNotNull(outbox)
        assertEquals(OutboxState.PENDING, outbox!!.state)
        assertEquals(0, outbox.attemptCount)
        assertNull(outbox.nextAttemptAt)
        assertEquals(now, outbox.createdAt)
    }

    @Test
    fun duplicateFingerprintIsReportedAndWritesNothing() = runBlocking {
        repository.persist(rawSms("fp-1"), draft(), now)

        val duplicate = repository.persist(rawSms("fp-1"), draft(), now.plusSeconds(5))

        assertEquals(PersistResult.DuplicateRawSms, duplicate)
        assertEquals(1, repository.rawSmsCount())
        assertEquals(1, repository.transactionCount())
        assertEquals(1, repository.outboxCount(OutboxState.PENDING))
    }

    @Test
    fun transactionFailureRollsBackTheRawSmsInsert() {
        val first = draft()
        runBlocking {
            repository.persist(rawSms("fp-1"), first, now)
        }

        // Reusing the transaction UUID violates the primary key after the raw
        // SMS row has already been inserted in the same DB transaction.
        assertThrows(Exception::class.java) {
            runBlocking {
                repository.persist(rawSms("fp-2"), draft(id = first.id), now)
            }
        }

        runBlocking {
            assertEquals("rollback must remove the second raw SMS", 1, repository.rawSmsCount())
            assertEquals(1, repository.transactionCount())
            assertEquals(1, repository.outboxCount(OutboxState.PENDING))
            assertNull(database.rawSmsDao().findByFingerprint("fp-2"))
        }
    }

    @Test
    fun pendingOutboxRespectsStateAndBackoff() = runBlocking {
        val first = draft()
        val second = draft()
        val third = draft()
        repository.persist(rawSms("fp-1"), first, now.minusSeconds(30))
        repository.persist(rawSms("fp-2"), second, now.minusSeconds(20))
        repository.persist(rawSms("fp-3"), third, now.minusSeconds(10))

        repository.markBlocked(second.id, "422")
        repository.markRetry(third.id, "timeout", now.plusSeconds(120))

        val pendingNow = repository.pendingOutbox(now, TransactionRepository.DEFAULT_BATCH_SIZE)
        assertEquals(listOf(first.id.toString()), pendingNow.map { it.entityId })

        repository.markRetry(first.id, "timeout", now.plusSeconds(60))
        assertTrue(repository.pendingOutbox(now, TransactionRepository.DEFAULT_BATCH_SIZE).isEmpty())

        val dueLater = repository.pendingOutbox(
            now.plusSeconds(60),
            TransactionRepository.DEFAULT_BATCH_SIZE,
        )
        assertEquals(listOf(first.id.toString()), dueLater.map { it.entityId })
        assertEquals(1, dueLater.single().attemptCount)
        assertEquals("timeout", dueLater.single().lastError)
    }

    @Test
    fun markSyncedMovesRowOutOfPending() = runBlocking {
        val draft = draft()
        repository.persist(rawSms("fp-1"), draft, now)

        assertEquals(1, repository.outboxCount(OutboxState.PENDING))
        assertTrue(repository.markSynced(draft.id))

        val outbox = repository.findOutbox(draft.id)
        assertEquals(OutboxState.SYNCED, outbox!!.state)
        assertNull(outbox.lastError)
        assertNull(outbox.nextAttemptAt)
        assertEquals(0, repository.outboxCount(OutboxState.PENDING))
        assertEquals(1, repository.outboxCount(OutboxState.SYNCED))
    }

    @Test
    fun transactionForRawSmsCanBeLookedUp() = runBlocking {
        val draft = draft()
        val result = repository.persist(rawSms("fp-1"), draft, now) as PersistResult.Inserted

        val stored = repository.findTransactionForRawSms(result.rawSmsId)
        assertNotNull(stored)
        assertEquals(draft.id, stored!!.id)
    }

    @Test
    fun v2FieldsPersistAndMapBack() = runBlocking {
        val draft = draft().copy(
            bankId = null,
            profileId = "profile-123",
            category = Category.DINING,
            categoryId = SeedData.categoryId(Category.DINING),
            origin = TransactionOrigin.MANUAL,
            notes = "split with a friend",
        )

        val result = repository.persist(rawSms("fp-v2"), draft, now)

        assertTrue(result is PersistResult.Inserted)
        val stored = requireNotNull(repository.findTransaction(draft.id))
        assertNull(stored.bankId)
        assertEquals("profile-123", stored.profileId)
        assertEquals(SeedData.categoryId(Category.DINING), stored.categoryId)
        assertEquals(TransactionOrigin.MANUAL, stored.origin)
        assertEquals("split with a friend", stored.notes)
        assertEquals(Category.DINING, stored.category)
        assertEquals(draft.instrumentType, stored.instrumentType)
        assertEquals(draft.instrumentLast4, stored.instrumentLast4)
    }

    private fun rawSms(fingerprint: String): RawSmsDraft = RawSmsDraft(
        fingerprint = fingerprint,
        sender = "CIB",
        body = "Your credit card ending with#4017 was charged for EGP 87.21",
        receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
        subscriptionId = null,
        bankId = "CIB",
    )

    private fun draft(id: UUID = UUID.randomUUID()): TransactionDraft = TransactionDraft(
        id = id,
        bankId = "CIB",
        occurredAt = Instant.parse("2026-11-25T09:02:00Z"),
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
