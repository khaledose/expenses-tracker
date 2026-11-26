package com.expensetracker.ingest

import androidx.room.Room
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.repository.RawSmsInsertResult
import com.expensetracker.data.repository.RawTransactionPersistResult
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.domain.model.SmsFingerprint
import com.expensetracker.domain.parse.Fixtures
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmsIngestorTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository
    private lateinit var ingestor: SmsIngestor
    private lateinit var settings: com.expensetracker.data.settings.SettingsRepository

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
        settings = SmsTestSupport.settingsRepository()
        ingestor = SmsIngestor(
            database = database,
            repository = repository,
            bankResolver = SmsTestSupport.bankResolver(database),
            bankRepository = SmsTestSupport.bankRepository(database),
            senderRouteResolver = SmsTestSupport.senderRouteResolver(database),
            settingsRepository = settings,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun eachLockedFixtureCreatesOneRawRowWithItsBankId() = runBlocking {
        Fixtures.allIds.forEachIndexed { index, fixtureId ->
            val sender = Fixtures.sender(fixtureId)
            val receivedAt = Fixtures.receivedAt(fixtureId)
            val body = Fixtures.body(fixtureId)

            val result = ingestor.ingest(
                SmsPayload(sender, body, receivedAt, subscriptionId = 1L),
            )

            val scheduled = result as SmsIngestResult.Scheduled
            val stored = requireNotNull(repository.findRawSms(scheduled.rawSmsId))

            assertEquals(if (sender == "HSBC") "HSBC" else "CIB", stored.bankId)
            assertEquals(sender, stored.sender)
            assertEquals(receivedAt, stored.receivedAt)
            assertEquals(1L, stored.subscriptionId)
            // The fingerprint covers sender + timestamp + body, so this also
            // proves the raw body was stored without printing it.
            assertEquals(SmsFingerprint.compute(sender, receivedAt, body), stored.fingerprint)
            assertEquals(index + 1, repository.rawSmsCount())
        }
    }

    @Test
    fun unknownSenderIsDroppedBeforeStorageWhenAutoCreateIsOff() = runBlocking {
        settings.setAutoCreateEnabled(false)

        val result = ingestor.ingest(
            SmsPayload(
                sender = "OTHERBANK",
                body = Fixtures.body(Fixtures.CIB_CREDIT_CARD),
                receivedAt = Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD),
            ),
        )

        assertEquals(SmsIngestResult.UnknownSender, result)
        assertEquals(0, repository.rawSmsCount())
        assertEquals(0, SmsTestSupport.bankRepository(database).count())
    }

    @Test
    fun senderMatchingIsTrimmedCaseInsensitiveAndExact() = runBlocking {
        settings.setAutoCreateEnabled(false)
        val body = Fixtures.body(Fixtures.HSBC_CREDIT_CARD)
        val receivedAt = Fixtures.receivedAt(Fixtures.HSBC_CREDIT_CARD)

        val mixedCase = ingestor.ingest(SmsPayload(" hsbc ", body, receivedAt))
        assertTrue(mixedCase is SmsIngestResult.Scheduled)

        val nearMatch = ingestor.ingest(
            SmsPayload("HSBCBANK", body, receivedAt.plusSeconds(1)),
        )
        assertEquals(SmsIngestResult.UnknownSender, nearMatch)
        assertEquals(1, repository.rawSmsCount())
    }

    @Test
    fun otpMessagesAreRejectedBeforeStorage() = runBlocking {
        val result = ingestor.ingest(
            SmsPayload(
                sender = "CIB",
                body = "Your CIB verification code is 4821 for EGP 200.00. Do not share it.",
                receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
            ),
        )

        assertEquals(SmsIngestResult.Rejected(SmsRejectionReason.OTP), result)
        assertEquals(0, repository.rawSmsCount())
    }

    @Test
    fun marketingMessagesAreRejectedBeforeStorage() = runBlocking {
        val result = ingestor.ingest(
            SmsPayload(
                sender = "CIB",
                body = "Exclusive offer from CIB: 20% discount on all purchases. Apply now!",
                receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
            ),
        )

        assertEquals(SmsIngestResult.Rejected(SmsRejectionReason.MARKETING), result)
        assertEquals(0, repository.rawSmsCount())
    }

    @Test
    fun duplicateDeliveryCreatesOnlyOneRawRow() = runBlocking {
        val payload = SmsPayload(
            sender = Fixtures.sender(Fixtures.CIB_INSTAPAY),
            body = Fixtures.body(Fixtures.CIB_INSTAPAY),
            receivedAt = Fixtures.receivedAt(Fixtures.CIB_INSTAPAY),
        )

        val first = ingestor.ingest(payload) as SmsIngestResult.Scheduled
        val second = ingestor.ingest(payload)

        assertEquals(SmsIngestResult.Pending(first.rawSmsId), second)
        assertEquals(1, repository.rawSmsCount())
        assertEquals(0, repository.transactionCount())
    }

    @Test
    fun duplicateAfterProcessingIsReportedAsAlreadyProcessed() = runBlocking {
        val payload = SmsPayload(
            sender = Fixtures.sender(Fixtures.CIB_CREDIT_CARD),
            body = Fixtures.body(Fixtures.CIB_CREDIT_CARD),
            receivedAt = Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD),
        )
        val scheduled = ingestor.ingest(payload) as SmsIngestResult.Scheduled
        repository.persistTransactionForRaw(
            rawSmsId = scheduled.rawSmsId,
            transaction = SmsTestSupport.transactionDraft(receivedAt = payload.receivedAt),
        )

        val duplicate = ingestor.ingest(payload)

        assertEquals(SmsIngestResult.AlreadyProcessed, duplicate)
        assertEquals(1, repository.rawSmsCount())
        assertEquals(1, repository.transactionCount())
    }

    @Test
    fun repositoryInsertRawSmsReturnsTheExistingRowForDuplicateFingerprints() = runBlocking {
        val draft = SmsTestSupport.rawDraft("fixture-free synthetic body")

        val first = repository.insertRawSms(draft) as RawSmsInsertResult.Inserted
        val second = repository.insertRawSms(draft)

        assertEquals(RawSmsInsertResult.Existing(first.rawSmsId), second)
        assertEquals(1, repository.rawSmsCount())
    }

    @Test
    fun persistTransactionForRawIsAtomicAndDuplicateSafe() = runBlocking {
        val raw = repository.insertRawSms(
            SmsTestSupport.rawDraft("synthetic transaction body"),
        ) as RawSmsInsertResult.Inserted
        val draft = SmsTestSupport.transactionDraft()

        val first = repository.persistTransactionForRaw(raw.rawSmsId, draft)
        val second = repository.persistTransactionForRaw(raw.rawSmsId, draft.copy(id = draft.id))

        assertEquals(RawTransactionPersistResult.Inserted(draft.id), first)
        assertEquals(RawTransactionPersistResult.AlreadyExists(draft.id), second)
        assertEquals(1, repository.rawSmsCount())
        assertEquals(1, repository.transactionCount())
        assertEquals(1, repository.outboxCount(com.expensetracker.domain.model.OutboxState.PENDING))

        val stored = repository.findTransactionForRawSms(raw.rawSmsId)
        assertNotNull(stored)
        assertEquals(raw.rawSmsId, stored!!.rawSmsId)
        assertEquals(draft.id, stored.id)
    }

    @Test
    fun persistTransactionForRawReportsAPurgedRawRow() = runBlocking {
        val result = repository.persistTransactionForRaw(
            rawSmsId = 999L,
            transaction = SmsTestSupport.transactionDraft(),
        )

        assertEquals(RawTransactionPersistResult.RawSmsMissing, result)
        assertEquals(0, repository.transactionCount())
        assertEquals(0, repository.rawSmsCount())
    }

    @Test
    fun onlyStoredOrPendingRowsAskForWorkerScheduling() {
        assertEquals(7L, SmsIngestResult.Scheduled(7L).rawSmsIdToSchedule)
        assertEquals(7L, SmsIngestResult.Pending(7L).rawSmsIdToSchedule)
        assertEquals(null, SmsIngestResult.AlreadyProcessed.rawSmsIdToSchedule)
        assertEquals(null, SmsIngestResult.UnknownSender.rawSmsIdToSchedule)
        assertEquals(
            null,
            SmsIngestResult.Rejected(SmsRejectionReason.OTP).rawSmsIdToSchedule,
        )
    }
}
