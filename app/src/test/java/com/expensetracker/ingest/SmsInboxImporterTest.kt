package com.expensetracker.ingest

import androidx.room.Room
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.domain.parse.Fixtures
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmsInboxImporterTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository
    private lateinit var scheduler: RecordingSmsWorkScheduler
    private lateinit var ingestor: SmsIngestor
    private lateinit var importer: SmsInboxImporter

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
        scheduler = RecordingSmsWorkScheduler()
        ingestor = SmsIngestor(repository, SmsTestSupport.bankConfigRepository())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun importStoresAllowlistedMessagesAndCountsEveryOutcome() = runBlocking {
        val messages = listOf(
            inbox(1, Fixtures.CIB_CREDIT_CARD),
            inbox(2, Fixtures.HSBC_CREDIT_CARD),
            SmsInboxMessage(
                providerId = 3,
                sender = "CIB",
                body = "Your CIB verification code is 4821 for EGP 200.00. Do not share it.",
                receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
                subscriptionId = 1L,
            ),
            SmsInboxMessage(
                providerId = 4,
                sender = "OTHERBANK",
                body = Fixtures.body(Fixtures.CIB_CREDIT_CARD),
                receivedAt = Instant.parse("2026-11-25T09:06:00Z"),
                subscriptionId = null,
            ),
        )
        val reader = FakeSmsInboxReader(
            SmsInboxReadResult(messages = messages, truncated = true),
        )
        importer = DefaultSmsInboxImporter(
            reader = reader,
            bankConfigRepository = SmsTestSupport.bankConfigRepository(),
            ingestor = ingestor,
            workScheduler = scheduler,
        )

        val result = importer.import(limit = 50)

        assertEquals(4, result.scanned)
        assertEquals(2, result.queued)
        assertEquals(0, result.alreadyQueued)
        assertEquals(1, result.rejected)
        assertEquals(1, result.unknownSender)
        assertTrue(result.truncated)
        assertEquals(2, result.waitingForParsing)
        assertEquals(2, repository.rawSmsCount())
        assertEquals(2, scheduler.enqueuedIds.size)
        assertEquals(
            setOf(Fixtures.sender(Fixtures.CIB_CREDIT_CARD), "HSBC"),
            reader.lastSenders?.toSet(),
        )
        assertEquals(50, reader.lastLimit)
    }

    @Test
    fun reimportQueuesExistingRawRowsButDoesNotDuplicateThem() = runBlocking {
        val reader = FakeSmsInboxReader(
            SmsInboxReadResult(
                messages = listOf(inbox(1, Fixtures.CIB_CREDIT_CARD)),
                truncated = false,
            ),
        )
        importer = DefaultSmsInboxImporter(
            reader = reader,
            bankConfigRepository = SmsTestSupport.bankConfigRepository(),
            ingestor = ingestor,
            workScheduler = scheduler,
        )

        val first = importer.import()
        val second = importer.import()

        assertEquals(1, first.queued)
        assertEquals(1, repository.rawSmsCount())
        assertEquals(1, second.alreadyQueued)
        assertEquals(0, second.queued)
        assertEquals(1, repository.rawSmsCount())
        // The same raw row is enqueued again with ExistingWorkPolicy.KEEP.
        assertEquals(2, scheduler.enqueuedIds.size)
        assertEquals(scheduler.enqueuedIds.first(), scheduler.enqueuedIds.last())
    }

    @Test
    fun alreadyParsedMessagesAreNotQueuedAgain() = runBlocking {
        val reader = FakeSmsInboxReader(
            SmsInboxReadResult(
                messages = listOf(inbox(1, Fixtures.CIB_CREDIT_CARD)),
                truncated = false,
            ),
        )
        importer = DefaultSmsInboxImporter(
            reader = reader,
            bankConfigRepository = SmsTestSupport.bankConfigRepository(),
            ingestor = ingestor,
            workScheduler = scheduler,
        )

        val first = importer.import() as InboxImportResult
        val rawSmsId = scheduler.enqueuedIds.single()
        repository.persistTransactionForRaw(
            rawSmsId = rawSmsId,
            transaction = SmsTestSupport.transactionDraft(),
        )
        scheduler.enqueuedIds.clear()

        val second = importer.import()

        assertEquals(1, first.queued)
        assertEquals(1, second.alreadyProcessed)
        assertTrue(scheduler.enqueuedIds.isEmpty())
        assertEquals(1, repository.transactionCount())
    }

    @Test
    fun emptyInboxReturnsZeroedResult() = runBlocking {
        importer = DefaultSmsInboxImporter(
            reader = FakeSmsInboxReader(SmsInboxReadResult(emptyList(), truncated = false)),
            bankConfigRepository = SmsTestSupport.bankConfigRepository(),
            ingestor = ingestor,
            workScheduler = scheduler,
        )

        val result = importer.import()

        assertEquals(InboxImportResult(), result)
    }

    private fun inbox(providerId: Long, fixtureId: String): SmsInboxMessage =
        SmsInboxMessage(
            providerId = providerId,
            sender = Fixtures.sender(fixtureId),
            body = Fixtures.body(fixtureId),
            receivedAt = Fixtures.receivedAt(fixtureId),
            subscriptionId = 1L,
        )
}

private class FakeSmsInboxReader(
    private val result: SmsInboxReadResult,
) : SmsInboxReader {
    var lastSenders: Collection<String>? = null
    var lastLimit: Int? = null

    override suspend fun read(senders: Collection<String>, limit: Int): SmsInboxReadResult {
        lastSenders = senders
        lastLimit = limit
        return result
    }
}

private class RecordingSmsWorkScheduler : SmsWorkScheduler {
    val enqueuedIds = mutableListOf<Long>()

    override fun enqueue(rawSmsId: Long) {
        enqueuedIds += rawSmsId
    }
}
