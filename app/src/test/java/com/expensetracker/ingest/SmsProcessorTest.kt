package com.expensetracker.ingest

import androidx.room.Room
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParserSettings
import com.expensetracker.domain.parse.Fixtures
import com.expensetracker.domain.parse.ParseFailureCode
import com.expensetracker.domain.parse.llm.LlmParser
import com.expensetracker.testing.NoOpSyncOutboxWriter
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
class SmsProcessorTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository
    private lateinit var ingestor: SmsIngestor
    private lateinit var syncScheduler: RecordingSyncScheduler
    private lateinit var settings: SettingsRepository
    private val provider = FakeLlmParserProvider()
    private val profileEvents = RecordingProfileEventSink()
    private val reviewEvents = RecordingReviewEventSink()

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
        syncScheduler = RecordingSyncScheduler()
        // T05 fixture persistence tests run below the review threshold; T06
        // covers below/at/above routing in ReviewRoutingTest.
        runBlocking { settings.setConfidenceThreshold(0.1) }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun everyLockedFixtureProducesATransactionAndPendingOutboxWithRulesOnly() = runBlocking {
        data class Expectation(
            val amountMinor: Long,
            val currency: String,
            val direction: String,
        )

        val expected = linkedMapOf(
            Fixtures.CIB_CREDIT_CARD to Expectation(8721L, "EGP", "DEBIT"),
            Fixtures.CIB_INSTAPAY to Expectation(20000L, "EGP", "DEBIT"),
            Fixtures.CIB_DEBIT_CARD to Expectation(26116L, "EUR", "DEBIT"),
            Fixtures.HSBC_CREDIT_CARD to Expectation(17999L, "EGP", "DEBIT"),
        )

        expected.entries.forEachIndexed { index, (fixtureId, expectation) ->
            val rawId = ingest(fixtureId)

            val result = processor().process(rawId)

            assertTrue(result is SmsProcessResult.Persisted)
            assertEquals(index + 1, syncScheduler.calls)
            assertEquals(index + 1, provider.calls)

            val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
            assertEquals(expectation.amountMinor, stored.amountMinor)
            assertEquals(expectation.currency, stored.currency)
            assertEquals(expectation.direction, stored.direction.name)
            assertEquals(rawId, stored.rawSmsId)
            assertEquals(Fixtures.sender(fixtureId), stored.bankId)

            val outbox = repository.findOutbox(stored.id)
            assertNotNull(outbox)
            assertEquals(OutboxState.PENDING, outbox!!.state)
            assertEquals(0, outbox.attemptCount)
        }

        assertEquals(4, repository.transactionCount())
        assertEquals(4, repository.outboxCount(OutboxState.PENDING))
    }

    @Test
    fun processingIsIdempotentOnASecondCall() = runBlocking {
        val rawId = ingest(Fixtures.CIB_CREDIT_CARD)
        val processor = processor()

        val first = processor.process(rawId)
        val second = processor.process(rawId)

        assertTrue(first is SmsProcessResult.Persisted)
        assertTrue(second is SmsProcessResult.AlreadyProcessed)
        assertEquals(1, repository.transactionCount())
        assertEquals(1, repository.outboxCount(OutboxState.PENDING))
        assertEquals(1, syncScheduler.calls)
        assertEquals(1, provider.calls)
    }

    @Test
    fun parseFailureCreatesOneReviewItemAndDoesNotRetry() = runBlocking {
        val rawId = repository.insertRawSms(
            SmsTestSupport.rawDraft(
                sender = "CIB",
                bankId = "CIB",
                body = "Dear customer, your monthly statement is ready.",
            ),
        ).let { (it as com.expensetracker.data.repository.RawSmsInsertResult.Inserted).rawSmsId }
        val processor = processor()

        val first = processor.process(rawId)
        val second = processor.process(rawId)

        assertTrue(first is SmsProcessResult.QueuedForReview)
        assertEquals(
            com.expensetracker.domain.model.ReviewReason.PARSE_FAILURE,
            (first as SmsProcessResult.QueuedForReview).reason,
        )
        assertEquals(first.reviewItemId, (second as SmsProcessResult.QueuedForReview).reviewItemId)
        assertNotNull(repository.findRawSms(rawId))
        assertEquals(1, repository.rawSmsCount())
        assertEquals(1, database.reviewDao().count())
        assertEquals(0, repository.transactionCount())
        assertEquals(0, repository.outboxCount(OutboxState.PENDING))
        assertEquals(0, syncScheduler.calls)
        assertEquals(1, reviewEvents.parserFailures.size)
    }

    @Test
    fun missingRawRowIsANoOp() = runBlocking {
        val result = processor().process(404L)

        assertEquals(SmsProcessResult.RawSmsMissing(404L), result)
        assertEquals(0, syncScheduler.calls)
    }

    @Test
    fun storedBankIdIsUsedWhenTheSenderNoLongerResolves() = runBlocking {
        val body = Fixtures.body(Fixtures.CIB_CREDIT_CARD)
        val rawId = repository.insertRawSms(
            SmsTestSupport.rawDraft(
                sender = "LEGACY-SENDER",
                bankId = "CIB",
                body = body,
                receivedAt = Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD),
            ),
        ).let { (it as com.expensetracker.data.repository.RawSmsInsertResult.Inserted).rawSmsId }

        val result = processor().process(rawId)

        assertTrue(result is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertEquals("CIB", stored.bankId)
        assertEquals(8721L, stored.amountMinor)
    }

    @Test
    fun aRawRowWithNeitherBankIdNorKnownSenderFailsCleanly() = runBlocking {
        val rawId = repository.insertRawSms(
            SmsTestSupport.rawDraft(
                sender = "UNKNOWN",
                bankId = null,
                body = "A synthetic body",
            ),
        ).let { (it as com.expensetracker.data.repository.RawSmsInsertResult.Inserted).rawSmsId }

        val result = processor().process(rawId)

        assertEquals(
            ParseFailureCode.UNKNOWN_SENDER,
            (result as SmsProcessResult.ParseFailed).failure?.code,
        )
        assertEquals(0, repository.transactionCount())
    }

    private suspend fun ingest(fixtureId: String): Long {
        val result = ingestor.ingest(
            SmsPayload(
                sender = Fixtures.sender(fixtureId),
                body = Fixtures.body(fixtureId),
                receivedAt = Fixtures.receivedAt(fixtureId),
            ),
        )
        return (result as SmsIngestResult.Scheduled).rawSmsId
    }

    private fun processor(): DefaultSmsProcessor = DefaultSmsProcessor(
        database = database,
        repository = repository,
        bankResolver = SmsTestSupport.bankResolver(database),
        senderRouteResolver = SmsTestSupport.senderRouteResolver(database),
        settingsRepository = settings,
        llmParserProvider = provider,
        categoryRulesProvider = testCategoryRulesProvider(),
        syncScheduler = syncScheduler,
        profileRepository = com.expensetracker.data.repository.ProfileRepository(
            database = database,
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            syncOutboxWriter = NoOpSyncOutboxWriter,
        ),
        categoryRepository = com.expensetracker.data.repository.CategoryRepository(
            database.categoryDao(),
            NoOpSyncOutboxWriter,
        ),
        reviewRepository = com.expensetracker.data.repository.ReviewRepository(
            database.reviewDao(),
        ),
        rejectedMessageRepository = com.expensetracker.data.repository.RejectedMessageRepository(
            database.rejectedMessageDao(),
        ),
        rawSmsDao = database.rawSmsDao(),
        profileEventSink = profileEvents,
        reviewEventSink = reviewEvents,
    )

    private class RecordingProfileEventSink : com.expensetracker.domain.events.ProfileEventSink {
        val events = mutableListOf<com.expensetracker.domain.events.ProfileCreatedEvent>()

        override suspend fun onProfileCreated(
            event: com.expensetracker.domain.events.ProfileCreatedEvent,
        ) {
            events += event
        }
    }

    private class RecordingReviewEventSink : ReviewEventSink {
        val reviewAdded = mutableListOf<ReviewAddedEvent>()
        val parserFailures = mutableListOf<ParserFailureEvent>()

        override suspend fun onReviewAdded(event: ReviewAddedEvent) {
            reviewAdded += event
        }

        override suspend fun onParserFailure(event: ParserFailureEvent) {
            parserFailures += event
        }
    }

    private class RecordingSyncScheduler : SyncScheduler {
        var calls: Int = 0
            private set

        override suspend fun scheduleNow() {
            calls++
        }
    }

    private class FakeLlmParserProvider(
        private val parser: LlmParser? = null,
    ) : LlmParserProvider {
        var calls: Int = 0
            private set
        var lastSettings: ParserSettings? = null
            private set

        override fun parserFor(settings: ParserSettings): LlmParser? {
            calls++
            lastSettings = settings
            return parser
        }
    }
}
