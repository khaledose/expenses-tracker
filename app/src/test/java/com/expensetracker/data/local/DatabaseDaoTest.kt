package com.expensetracker.data.local

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Channel
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ParserMode
import com.expensetracker.domain.model.TimePrecision
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseDaoTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var rawSmsDao: RawSmsDao
    private lateinit var transactionDao: TransactionDao
    private lateinit var outboxDao: OutboxDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            ExpensesDatabase::class.java,
        )
            .allowMainThreadQueries()
            .build()
        rawSmsDao = database.rawSmsDao()
        transactionDao = database.transactionDao()
        outboxDao = database.outboxDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun rawSmsInsertIgnoresDuplicateFingerprint() = runBlocking {
        val entity = rawSms(fingerprint = "same-fingerprint")
        assertEquals(1L, rawSmsDao.insert(entity))
        assertEquals(-1L, rawSmsDao.insert(entity.copy(sender = "OTHER")))
        assertEquals(1, rawSmsDao.count())
        assertEquals(entity.sender, rawSmsDao.findByFingerprint("same-fingerprint")?.sender)
    }

    @Test
    fun observedCountsReactToNewRows() = runBlocking {
        val rawSmsId = rawSmsDao.insert(rawSms())
        assertEquals(
            1,
            withTimeout(5_000) {
                rawSmsDao.observeCount().first { it == 1 }
            },
        )
        val transactionId = UUID.randomUUID().toString()
        transactionDao.insert(transaction(id = transactionId, rawSmsId = rawSmsId))
        assertEquals(
            1,
            withTimeout(5_000) {
                transactionDao.observeCount().first { it == 1 }
            },
        )
        outboxDao.insert(
            OutboxEntity(
                entityType = OutboxEntityType.TRANSACTION,
                entityId = transactionId,
                state = OutboxState.PENDING,
                attemptCount = 0,
                lastError = null,
                nextAttemptAt = null,
                createdAt = Instant.parse("2026-11-25T09:05:00Z"),
            ),
        )
        assertEquals(
            1,
            withTimeout(5_000) {
                outboxDao.observeCountByState(OutboxState.PENDING).first { it == 1 }
            },
        )
    }

    @Test
    fun transactionRoundTripPreservesAllTypes() = runBlocking {
        val rawSmsId = rawSmsDao.insert(rawSms())
        val entity = transaction(rawSmsId = rawSmsId)
        transactionDao.insert(entity)

        val loaded = transactionDao.findById(entity.id)
        assertEquals(entity, loaded)
        assertEquals(1, transactionDao.count())
        assertEquals(1, transactionDao.countByParseStatus(ParseStatus.PARSED))
        assertEquals(0, transactionDao.countByParseStatus(ParseStatus.FAILED))
    }

    @Test
    fun deletingRawSmsRetainsTransactionAndNullsReference() = runBlocking {
        val rawSmsId = rawSmsDao.insert(rawSms())
        val transactionId = UUID.randomUUID()
        transactionDao.insert(transaction(id = transactionId.toString(), rawSmsId = rawSmsId))

        assertEquals(1, rawSmsDao.deleteById(rawSmsId))

        val transaction = transactionDao.findById(transactionId.toString())
        assertNotNull(transaction)
        assertNull(transaction!!.rawSmsId)
        assertEquals(1, transactionDao.count())
    }

    @Test
    fun duplicateTransactionIdAborts() = runBlocking {
        val rawSmsId = rawSmsDao.insert(rawSms())
        val entity = transaction(rawSmsId = rawSmsId)
        transactionDao.insert(entity)

        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { transactionDao.insert(entity) }
        }
        Unit
    }

    @Test
    fun duplicateOutboxEntityAbortsButTheSameIdMayExistForAnotherType() = runBlocking {
        val rawSmsId = rawSmsDao.insert(rawSms())
        val transactionId = UUID.randomUUID()
        transactionDao.insert(transaction(id = transactionId.toString(), rawSmsId = rawSmsId))

        val outbox = outbox(entityId = transactionId.toString())
        outboxDao.insert(outbox)
        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { outboxDao.insert(outbox) }
        }
        assertEquals(1, outboxDao.count())

        // The same string id under a different entity type is a different row.
        outboxDao.insert(outbox.copy(entityType = OutboxEntityType.PROFILE))
        assertEquals(2, outboxDao.count())
    }

    @Test
    fun pendingQueryIncludesOnlyDuePendingRowsOfTheRequestedTypeInAgeOrder() = runBlocking {
        val now = Instant.parse("2026-11-25T10:00:00Z")
        val eligible = insertOutbox("eligible", createdAt = now.minusSeconds(30), nextAttemptAt = null)
        val due = insertOutbox("due", createdAt = now.minusSeconds(20), nextAttemptAt = now.minusSeconds(1))
        insertOutbox("future", createdAt = now.minusSeconds(10), nextAttemptAt = now.plusSeconds(60))

        val blocked = insertOutbox("blocked", createdAt = now.minusSeconds(40))
        outboxDao.markBlocked(OutboxEntityType.TRANSACTION, blocked, "400")

        // A category row must not leak into the transaction queue.
        insertOutbox(
            "category-pending",
            createdAt = now.minusSeconds(50),
            entityType = OutboxEntityType.CATEGORY,
            createTransaction = false,
        )

        val pending = outboxDao.pending(
            now = now,
            limit = 10,
            entityType = OutboxEntityType.TRANSACTION,
        )

        assertEquals(listOf(eligible, due), pending.map { it.entityId })
    }

    @Test
    fun stateTransitionsUpdateCountsAndFields() = runBlocking {
        val now = Instant.parse("2026-11-25T10:00:00Z")
        val entityId = insertOutbox("transition", createdAt = now)

        assertEquals(
            1,
            outboxDao.markRetry(OutboxEntityType.TRANSACTION, entityId, "timeout", now.plusSeconds(30)),
        )
        var row = outboxDao.findByEntity(OutboxEntityType.TRANSACTION, entityId)
        assertNotNull(row)
        assertEquals(OutboxState.PENDING, row!!.state)
        assertEquals(1, row.attemptCount)
        assertEquals("timeout", row.lastError)
        assertEquals(now.plusSeconds(30), row.nextAttemptAt)

        assertEquals(
            1,
            outboxDao.markBlocked(OutboxEntityType.TRANSACTION, entityId, "422 unprocessable"),
        )
        row = outboxDao.findByEntity(OutboxEntityType.TRANSACTION, entityId)
        assertEquals(OutboxState.BLOCKED, row!!.state)
        assertEquals("422 unprocessable", row.lastError)
        assertNull(row.nextAttemptAt)

        assertEquals(1, outboxDao.markSynced(OutboxEntityType.TRANSACTION, entityId))
        row = outboxDao.findByEntity(OutboxEntityType.TRANSACTION, entityId)
        assertEquals(OutboxState.SYNCED, row!!.state)
        assertNull(row.lastError)
        assertNull(row.nextAttemptAt)

        assertEquals(1, outboxDao.countByState(OutboxState.SYNCED))
        assertEquals(0, outboxDao.countByState(OutboxState.PENDING))
        assertEquals(0, outboxDao.countByState(OutboxState.BLOCKED))
    }

    @Test
    fun missingOutboxRowTransitionsReportNoChange() = runBlocking {
        assertEquals(0, outboxDao.markSynced(OutboxEntityType.TRANSACTION, "missing"))
        assertEquals(0, outboxDao.markBlocked(OutboxEntityType.TRANSACTION, "missing", "error"))
        assertEquals(0, outboxDao.markRetry(OutboxEntityType.TRANSACTION, "missing", "error", null))
    }

    @Test
    fun markRetryRequeuesABlockedRow() = runBlocking {
        val now = Instant.parse("2026-11-25T10:00:00Z")
        val entityId = insertOutbox("requeue", createdAt = now)

        outboxDao.markBlocked(OutboxEntityType.TRANSACTION, entityId, "500")
        assertEquals(1, outboxDao.countByState(OutboxState.BLOCKED))

        assertEquals(
            1,
            outboxDao.markRetry(OutboxEntityType.TRANSACTION, entityId, "retry", now.plusSeconds(60)),
        )

        val row = outboxDao.findByEntity(OutboxEntityType.TRANSACTION, entityId)!!
        assertEquals(OutboxState.PENDING, row.state)
        assertEquals(1, row.attemptCount)
        assertEquals(now.plusSeconds(60), row.nextAttemptAt)
        assertEquals(0, outboxDao.countByState(OutboxState.BLOCKED))
        assertEquals(1, outboxDao.countByState(OutboxState.PENDING))
    }

    @Test
    fun countDuePendingIgnoresFutureAndBlockedRows() = runBlocking {
        val now = Instant.parse("2026-11-25T10:00:00Z")
        insertOutbox("due", createdAt = now.minusSeconds(30))
        insertOutbox("future", createdAt = now.minusSeconds(20), nextAttemptAt = now.plusSeconds(60))
        val blocked = insertOutbox("blocked", createdAt = now.minusSeconds(10))
        outboxDao.markBlocked(OutboxEntityType.TRANSACTION, blocked, "400")

        assertEquals(1, outboxDao.countDuePending(now))
    }

    private suspend fun insertOutbox(
        label: String,
        createdAt: Instant,
        nextAttemptAt: Instant? = null,
        entityType: OutboxEntityType = OutboxEntityType.TRANSACTION,
        createTransaction: Boolean = true,
    ): String {
        val entityId = if (createTransaction) {
            val uuid = UUID.randomUUID().toString()
            val rawSmsId = rawSmsDao.insert(rawSms(fingerprint = "fp-$label-${UUID.randomUUID()}"))
            transactionDao.insert(transaction(id = uuid, rawSmsId = rawSmsId))
            uuid
        } else {
            "category-$label-${UUID.randomUUID()}"
        }
        outboxDao.insert(
            OutboxEntity(
                entityType = entityType,
                entityId = entityId,
                state = OutboxState.PENDING,
                attemptCount = 0,
                lastError = null,
                nextAttemptAt = nextAttemptAt,
                createdAt = createdAt,
            ),
        )
        return entityId
    }

    private fun rawSms(
        fingerprint: String = UUID.randomUUID().toString(),
    ): RawSmsEntity = RawSmsEntity(
        fingerprint = fingerprint,
        sender = "CIB",
        body = "body",
        receivedAt = Instant.parse("2026-11-25T09:00:00Z"),
        subscriptionId = 1L,
        bankId = "CIB",
    )

    private fun transaction(
        id: String = UUID.randomUUID().toString(),
        rawSmsId: Long,
    ): TransactionEntity = TransactionEntity(
        id = id,
        rawSmsId = rawSmsId,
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
        confidence = 0.9,
        parserMode = ParserMode.RULES,
        parserVersion = "rules-1",
        llmProvider = null,
        llmModel = null,
        promptVersion = null,
        serverId = null,
        createdAt = Instant.parse("2026-11-25T09:05:00Z"),
        updatedAt = Instant.parse("2026-11-25T09:05:00Z"),
    )

    private fun outbox(
        entityId: String = UUID.randomUUID().toString(),
        entityType: OutboxEntityType = OutboxEntityType.TRANSACTION,
    ): OutboxEntity = OutboxEntity(
        entityType = entityType,
        entityId = entityId,
        state = OutboxState.PENDING,
        attemptCount = 0,
        lastError = null,
        nextAttemptAt = null,
        createdAt = Instant.parse("2026-11-25T09:05:00Z"),
    )
}
