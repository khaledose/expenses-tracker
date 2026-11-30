package com.expensetracker.ingest

import com.expensetracker.data.config.BankResolver
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.MerchantLearningService
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.RawSmsInsertResult
import com.expensetracker.data.repository.RejectedMessageRepository
import com.expensetracker.data.repository.ReviewApprovalResult
import com.expensetracker.data.repository.ReviewApprovalService
import com.expensetracker.data.repository.ReviewQueueStore
import com.expensetracker.data.repository.ReviewRejectionResult
import com.expensetracker.data.repository.ReviewRepository
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.testing.NoOpSyncOutboxWriter
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.events.NoOpProfileEventSink
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.ReviewMessageHash
import com.expensetracker.domain.model.ReviewParsedDraft
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.domain.parse.Fixtures
import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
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
import org.robolectric.annotation.Config

/**
 * T06 routing: below/at/above threshold, parse failure, rejected tombstones,
 * approve/reject state, idempotency, and privacy of the raw body.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReviewRoutingTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository
    private lateinit var banks: BankRepository
    private lateinit var profiles: ProfileRepository
    private lateinit var categories: CategoryRepository
    private lateinit var settings: SettingsRepository
    private lateinit var reviews: ReviewRepository
    private lateinit var rejected: RejectedMessageRepository
    private lateinit var approvalService: ReviewApprovalService
    private lateinit var ingestor: SmsIngestor
    private lateinit var queueStore: ReviewQueueStore
    private val reviewEvents = RecordingReviewEventSink()
    private val syncScheduler = RecordingSyncScheduler()

    private val fixtureBody = Fixtures.body(Fixtures.CIB_CREDIT_CARD)
    private val fixtureReceivedAt = Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD)

    @Before
    fun setUp() {
        database = seededInMemoryDatabase()
        repository = TransactionRepository(
            database = database,
            rawSmsDao = database.rawSmsDao(),
            transactionDao = database.transactionDao(),
            outboxDao = database.outboxDao(),
        )
        banks = BankRepository(database, database.bankDao(), database.profileGroupDao())
        profiles = ProfileRepository(
            database = database,
            profileDao = database.profileDao(),
            bankDao = database.bankDao(),
            profileGroupDao = database.profileGroupDao(),
            syncOutboxWriter = NoOpSyncOutboxWriter,
        )
        categories = CategoryRepository(database.categoryDao(), NoOpSyncOutboxWriter)
        settings = SettingsRepository(InMemoryPreferencesDataStore())
        reviews = ReviewRepository(database.reviewDao())
        rejected = RejectedMessageRepository(database.rejectedMessageDao())
        approvalService = ReviewApprovalService(
            database = database,
            transactionRepository = repository,
            reviewDao = database.reviewDao(),
            rejectedMessageDao = database.rejectedMessageDao(),
            rawSmsDao = database.rawSmsDao(),
            transactionDao = database.transactionDao(),
            profileRepository = profiles,
            categoryRepository = categories,
            settingsRepository = settings,
            syncScheduler = syncScheduler,
            merchantLearningService = MerchantLearningService(
                database.transactionDao(),
                database.merchantDao(),
            ),
        )
        queueStore = com.expensetracker.data.repository.RoomReviewQueueStore(
            reviews,
            repository,
            com.expensetracker.data.repository.MerchantRepository(database.merchantDao()),
            categories,
        )

        val resolver = BankResolver(banks, SmsTestSupport.bankConfigRepository())
        ingestor = SmsIngestor(
            database = database,
            repository = repository,
            bankResolver = resolver,
            bankRepository = banks,
            senderRouteResolver = SmsTestSupport.senderRouteResolver(database),
            settingsRepository = settings,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun belowThresholdQueuesWithParsedFieldsAndNoTransaction() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        val rawId = ingest("CIB", fixtureBody, fixtureReceivedAt)

        val result = processor().process(rawId)

        assertTrue(result is SmsProcessResult.QueuedForReview)
        val queued = result as SmsProcessResult.QueuedForReview
        assertEquals(ReviewReason.LOW_CONFIDENCE, queued.reason)
        assertEquals(0, repository.transactionCount())
        assertEquals(0, repository.outboxCount(OutboxState.PENDING))

        val item = requireNotNull(reviews.findByRawSmsId(rawId))
        assertTrue(item.confidence < 0.99)
        val parsed = requireNotNull(ReviewParsedDraft.decode(item.parsedJson))
        assertEquals(8721L, parsed.amountMinor)
        assertEquals("EGP", parsed.currency)
        assertEquals("Flash Technolog", parsed.merchant)
        assertEquals("2026-11-25", parsed.occurredOn)
        assertFalse(requireNotNull(item.parsedJson).contains(fixtureBody))
        assertEquals(1, reviewEvents.reviewAdded.size)
        assertEquals("Flash Technolog", reviewEvents.reviewAdded.single().merchantLabel)
    }

    @Test
    fun atThresholdPersistsImmediately() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        val probeRaw = ingest("CIB", fixtureBody, fixtureReceivedAt)
        assertTrue(processor().process(probeRaw) is SmsProcessResult.QueuedForReview)
        val confidence = requireNotNull(reviews.findByRawSmsId(probeRaw)).confidence

        settings.setConfidenceThreshold(confidence)
        val rawId = ingest(
            "CIB",
            fixtureBody,
            fixtureReceivedAt.plusSeconds(1),
        )
        val result = processor().process(rawId)

        assertTrue(result is SmsProcessResult.Persisted)
        assertEquals(1, repository.transactionCountFor(rawId))
        assertEquals(1, repository.outboxCount(OutboxState.PENDING))
        assertNull(reviews.findByRawSmsId(rawId))
    }

    @Test
    fun aboveThresholdPersistsImmediately() = runBlocking {
        settings.setConfidenceThreshold(0.1)
        val rawId = ingest("CIB", fixtureBody, fixtureReceivedAt)

        val result = processor().process(rawId)

        assertTrue(result is SmsProcessResult.Persisted)
        assertEquals(1, repository.transactionCount())
        assertEquals(0, reviews.count())
    }

    @Test
    fun recognizedFinancialMessageWithoutDraftQueuesAParseFailure() = runBlocking {
        val body = "Dear customer, your monthly statement is ready."
        val rawId = insertRaw("CIB", "CIB", body)

        val first = processor().process(rawId)
        val second = processor().process(rawId)

        assertTrue(first is SmsProcessResult.QueuedForReview)
        assertEquals(ReviewReason.PARSE_FAILURE, (first as SmsProcessResult.QueuedForReview).reason)
        assertEquals(first.reviewItemId, (second as SmsProcessResult.QueuedForReview).reviewItemId)
        val item = requireNotNull(reviews.findByRawSmsId(rawId))
        assertEquals(ReviewReason.PARSE_FAILURE, item.reason)
        assertEquals(0.0, item.confidence, 0.0)
        assertNull(item.parsedJson)
        assertEquals(1, reviews.count())
        assertEquals(0, repository.transactionCount())
        assertEquals(1, reviewEvents.parserFailures.size)
    }

    @Test
    fun nonFinancialAndUnknownMessagesNeverEnterReview() = runBlocking {
        settings.setAutoCreateEnabled(false)

        assertEquals(
            SmsIngestResult.Rejected(SmsRejectionReason.OTP),
            ingestor.ingest(
                SmsPayload(
                    sender = "UNKNOWN",
                    body = "Your verification code is 4821 for EGP 200.00 on 24/11/2026.",
                    receivedAt = Instant.parse("2026-11-24T16:45:00Z"),
                ),
            ),
        )
        assertEquals(
            SmsIngestResult.Rejected(SmsRejectionReason.NOT_TRANSACTION),
            ingestor.ingest(
                SmsPayload(
                    sender = "UNKNOWN",
                    body = "General bank notice on 24/11/2026.",
                    receivedAt = Instant.parse("2026-11-24T16:45:00Z"),
                ),
            ),
        )
        val unknownRaw = insertRaw("UNKNOWN", null, "A synthetic body")
        val result = processor().process(unknownRaw)

        assertTrue(result is SmsProcessResult.ParseFailed)
        assertEquals(0, reviews.count())
        assertEquals(0, repository.transactionCount())
    }

    @Test
    fun rejectStoresHashDeletesRowsAndNeverReparses() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        val rawId = ingest("CIB", fixtureBody, fixtureReceivedAt)
        assertTrue(processor().process(rawId) is SmsProcessResult.QueuedForReview)
        val item = requireNotNull(reviews.findByRawSmsId(rawId))

        val rejectedResult = approvalService.reject(item.id, now = Instant.parse("2026-11-26T08:00:00Z"))

        assertTrue(rejectedResult is ReviewRejectionResult.Rejected)
        val expectedHash = ReviewMessageHash.compute("CIB", fixtureBody)
        assertEquals(expectedHash, (rejectedResult as ReviewRejectionResult.Rejected).messageHash)
        assertEquals(64, expectedHash.length)
        assertTrue(rejected.exists(expectedHash))
        assertEquals(0, reviews.count())
        assertEquals(0, repository.rawSmsCount())

        // A re-delivery gets a new raw row/fingerprint but is skipped before
        // parsing and removed again.
        val redelivered = ingest("CIB", fixtureBody, fixtureReceivedAt.plusSeconds(30))
        val result = processor().process(redelivered)
        assertEquals(SmsProcessResult.SkippedRejected(redelivered), result)
        assertEquals(0, reviews.count())
        assertEquals(0, repository.transactionCount())
        assertEquals(0, repository.rawSmsCount())
        assertEquals(1, rejected.count())
    }

    @Test
    fun approveCreatesExactlyOneTransactionAndOutboxWithProvenance() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        val rawId = ingest("CIB", fixtureBody, fixtureReceivedAt)
        assertTrue(processor().process(rawId) is SmsProcessResult.QueuedForReview)
        val item = requireNotNull(reviews.findByRawSmsId(rawId))
        val parsed = requireNotNull(ReviewParsedDraft.decode(item.parsedJson))

        val edit = TransactionEdit(
            amountMinor = 9900L,
            currency = "EGP",
            direction = Direction.DEBIT,
            occurredOn = LocalDate.of(2026, 11, 25),
            occurredTime = LocalTime.of(12, 30),
            merchant = "Corner Cafe",
            category = Category.DINING,
            instrumentType = InstrumentType.CREDIT_CARD,
            instrumentLast4 = "4017",
            reference = "REF-99",
        )
        val result = approvalService.approve(item.id, edit, now = Instant.parse("2026-11-26T09:00:00Z"))

        assertTrue(result is ReviewApprovalResult.Approved)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertEquals(9900L, stored.amountMinor)
        assertEquals("Corner Cafe", stored.merchant)
        assertEquals(Category.DINING, stored.category)
        assertEquals(SeedData.categoryId(Category.DINING), stored.categoryId)
        assertEquals("REF-99", stored.reference)
        assertEquals(rawId, stored.rawSmsId)
        assertEquals(TransactionOrigin.SMS, stored.origin)
        assertEquals(ParseStatus.PARSED, stored.parseStatus)
        assertEquals(1.0, stored.confidence, 0.0)
        assertEquals(parsed.parserMode, stored.parserMode.name)
        assertEquals(parsed.parserVersion, stored.parserVersion)
        assertNotNull(stored.profileId)
        val profile = requireNotNull(profiles.findById(stored.profileId!!))
        assertEquals("4017", profile.last4)
        assertEquals(ProfileType.CREDIT, profile.type)
        assertEquals(OutboxState.PENDING, requireNotNull(repository.findOutbox(stored.id)).state)
        assertEquals(0, reviews.count())
        assertEquals(1, syncScheduler.calls)
    }

    @Test
    fun approveKeepsTheUsersCategoryAndTeachesTheMerchantMapping() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        val rawId = ingest("CIB", fixtureBody, fixtureReceivedAt)
        assertTrue(processor().process(rawId) is SmsProcessResult.QueuedForReview)
        val item = requireNotNull(reviews.findByRawSmsId(rawId))

        database.merchantDao().insert(
            com.expensetracker.data.local.MerchantEntity(
                id = "merchant-corner",
                name = "Corner Cafe",
                normalizedName = "CORNER CAFE",
                alias = "Cafe",
                categoryId = SeedData.categoryId(Category.SHOPPING),
                createdAt = Instant.parse("2026-11-01T00:00:00Z"),
                updatedAt = Instant.parse("2026-11-01T00:00:00Z"),
            ),
        )
        val edit = TransactionEdit(
            amountMinor = 9900L,
            currency = "EGP",
            direction = Direction.DEBIT,
            occurredOn = LocalDate.of(2026, 11, 25),
            occurredTime = LocalTime.of(12, 30),
            merchant = " corner   cafe ",
            category = Category.DINING,
            instrumentType = InstrumentType.CREDIT_CARD,
            instrumentLast4 = "4017",
            reference = null,
        )

        val result = approvalService.approve(item.id, edit, now = Instant.parse("2026-11-26T09:00:00Z"))

        assertTrue(result is ReviewApprovalResult.Approved)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        // An explicit review category wins for the row, and approval teaches the
        // merchant mapping so the next SMS from that merchant files itself.
        assertEquals(SeedData.categoryId(Category.DINING), stored.categoryId)
        assertEquals("merchant-corner", stored.merchantId)
        assertEquals("corner cafe", stored.merchant)
        val mapping = requireNotNull(database.merchantDao().findById("merchant-corner"))
        assertEquals(SeedData.categoryId(Category.DINING), mapping.categoryId)
        assertEquals("Cafe", mapping.alias)
        assertEquals("Corner Cafe", mapping.name)
    }

    @Test
    fun doubleApproveAndSecondRejectAreIdempotent() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        val rawId = ingest("CIB", fixtureBody, fixtureReceivedAt)
        assertTrue(processor().process(rawId) is SmsProcessResult.QueuedForReview)
        val item = requireNotNull(reviews.findByRawSmsId(rawId))
        val edit = TransactionEdit(
            amountMinor = 8721L,
            currency = "EGP",
            direction = Direction.DEBIT,
            occurredOn = LocalDate.of(2026, 11, 25),
            occurredTime = LocalTime.of(11, 2),
            merchant = "Flash Technolog",
            category = Category.SHOPPING,
            instrumentType = InstrumentType.CREDIT_CARD,
            instrumentLast4 = "4017",
            reference = null,
        )

        assertTrue(approvalService.approve(item.id, edit) is ReviewApprovalResult.Approved)
        val second = approvalService.approve(item.id, edit)

        assertEquals(ReviewApprovalResult.ReviewItemMissing, second)
        assertEquals(1, repository.transactionCount())
        assertEquals(1, repository.outboxCount(OutboxState.PENDING))
        assertEquals(ReviewRejectionResult.ReviewItemMissing, approvalService.reject(item.id))
    }

    @Test
    fun queueEntriesExposeParsedFieldsButNoBodyAndDetailDoes() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        val rawId = ingest("CIB", fixtureBody, fixtureReceivedAt)
        assertTrue(processor().process(rawId) is SmsProcessResult.QueuedForReview)
        val item = requireNotNull(reviews.findByRawSmsId(rawId))

        val entry = queueStore.observeQueue().first().single()
        assertEquals(item.id, entry.reviewItemId)
        assertEquals("CIB", entry.sender)
        assertEquals("Flash Technolog", entry.merchant)
        assertEquals(ReviewReason.LOW_CONFIDENCE, entry.reason)
        assertFalse(entry.toString().contains(fixtureBody))

        database.merchantDao().insert(
            com.expensetracker.data.local.MerchantEntity(
                id = "merchant-flash",
                name = "Flash Technolog",
                normalizedName = "FLASH TECHNOLOG",
                alias = null,
                categoryId = SeedData.categoryId(Category.SHOPPING),
                createdAt = Instant.parse("2026-11-01T00:00:00Z"),
                updatedAt = Instant.parse("2026-11-01T00:00:00Z"),
            ),
        )
        val detail = requireNotNull(queueStore.loadDetail(item.id))
        assertEquals(fixtureBody, detail.body)
        assertEquals("CIB", detail.sender)
        assertNotNull(detail.parsed)
        // The helper is read-only; approval still uses the explicit category.
        assertEquals("Shopping", detail.merchantCategoryHints["FLASH TECHNOLOG"])
    }

    @Test
    fun notificationFailureDoesNotBreakReviewPersistence() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        val rawId = ingest("CIB", fixtureBody, fixtureReceivedAt)

        val result = processor(reviewEventSink = ThrowingReviewEventSink()).process(rawId)

        assertTrue(result is SmsProcessResult.QueuedForReview)
        assertEquals(1, reviews.count())
        assertNotNull(reviews.findByRawSmsId(rawId))
    }

    @Test
    fun notificationPayloadsNeverContainTheBody() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        ingest("CIB", fixtureBody, fixtureReceivedAt).let { processor().process(it) }
        val failureRaw = insertRaw("CIB", "CIB", "Dear customer, your statement is ready.")
        processor().process(failureRaw)

        val rendered = reviewEvents.reviewAdded.joinToString(" | ") { it.toString() } +
            " | " + reviewEvents.parserFailures.joinToString(" | ") { it.toString() }
        assertFalse(rendered.contains(fixtureBody))
        assertFalse(rendered.contains("charged"))
        assertFalse(rendered.contains("statement"))
    }

    @Test
    fun lockedFixturesStillParseExactlyWhenRoutedToReview() = runBlocking {
        settings.setConfidenceThreshold(0.99)
        Fixtures.allIds.forEach { fixtureId ->
            val rawId = ingest(
                Fixtures.sender(fixtureId),
                Fixtures.body(fixtureId),
                Fixtures.receivedAt(fixtureId),
            )
            processor().process(rawId)

            val item = requireNotNull(reviews.findByRawSmsId(rawId))
            val parsed = requireNotNull(ReviewParsedDraft.decode(item.parsedJson))
            val expected = expectedFixture(fixtureId)
            assertEquals("fixture $fixtureId amount", expected.first, parsed.amountMinor)
            assertEquals("fixture $fixtureId currency", expected.second, parsed.currency)
            assertEquals("fixture $fixtureId direction", expected.third, parsed.direction)
        }
        assertEquals(4, reviews.count())
    }

    private fun expectedFixture(fixtureId: String): Triple<Long, String, String> =
        when (fixtureId) {
            Fixtures.CIB_CREDIT_CARD -> Triple(8721L, "EGP", "DEBIT")
            Fixtures.CIB_INSTAPAY -> Triple(20000L, "EGP", "DEBIT")
            Fixtures.CIB_DEBIT_CARD -> Triple(26116L, "EUR", "DEBIT")
            Fixtures.HSBC_CREDIT_CARD -> Triple(17999L, "EGP", "DEBIT")
            else -> error("Unknown fixture $fixtureId")
        }

    private fun processor(
        reviewEventSink: ReviewEventSink = reviewEvents,
    ): DefaultSmsProcessor = DefaultSmsProcessor(
        database = database,
        repository = repository,
        bankResolver = BankResolver(banks, SmsTestSupport.bankConfigRepository()),
        senderRouteResolver = SmsTestSupport.senderRouteResolver(database),
        settingsRepository = settings,
        llmParserProvider = { null },
        categoryRulesProvider = testCategoryRulesProvider(),
        syncScheduler = syncScheduler,
        profileRepository = profiles,
        categoryRepository = categories,
        reviewRepository = reviews,
        rejectedMessageRepository = rejected,
        rawSmsDao = database.rawSmsDao(),
        profileEventSink = NoOpProfileEventSink,
        reviewEventSink = reviewEventSink,
    )

    private suspend fun ingest(
        sender: String,
        body: String,
        receivedAt: Instant,
    ): Long {
        val result = ingestor.ingest(
            SmsPayload(sender = sender, body = body, receivedAt = receivedAt),
        )
        return when (result) {
            is SmsIngestResult.Scheduled -> result.rawSmsId
            is SmsIngestResult.Pending -> result.rawSmsId
            else -> error("Unexpected ingest result: $result")
        }
    }

    private suspend fun insertRaw(
        sender: String,
        bankId: String?,
        body: String,
    ): Long = (
        repository.insertRawSms(
            SmsTestSupport.rawDraft(
                sender = sender,
                bankId = bankId,
                body = body,
                receivedAt = Instant.parse("2026-11-24T16:45:00Z"),
            ),
        ) as RawSmsInsertResult.Inserted
        ).rawSmsId

    private suspend fun TransactionRepository.transactionCountFor(rawSmsId: Long): Int =
        if (findTransactionForRawSms(rawSmsId) != null) 1 else 0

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

    private class ThrowingReviewEventSink : ReviewEventSink {
        override suspend fun onReviewAdded(event: ReviewAddedEvent) {
            error("notification failed")
        }

        override suspend fun onParserFailure(event: ParserFailureEvent) {
            error("notification failed")
        }
    }

    private class RecordingSyncScheduler : SyncScheduler {
        var calls: Int = 0
            private set

        override suspend fun scheduleNow() {
            calls++
        }
    }
}
