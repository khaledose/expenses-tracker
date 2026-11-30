package com.expensetracker.ingest

import com.expensetracker.data.config.BankResolver
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.testing.NoOpSyncOutboxWriter
import com.expensetracker.domain.events.ProfileCreatedEvent
import com.expensetracker.domain.events.ProfileEventSink
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.domain.parse.Fixtures
import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * End-to-end T05 ingestion: unknown sender -> auto-created bank -> generic
 * parse -> profile/category stamping -> transaction + outbox.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IngestionV2Test {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository
    private lateinit var banks: BankRepository
    private lateinit var profiles: ProfileRepository
    private lateinit var categories: CategoryRepository
    private lateinit var settings: SettingsRepository
    private lateinit var ingestor: SmsIngestor
    private lateinit var processor: SmsProcessor
    private val events = RecordingProfileEventSink()

    private val genericBody =
        "Dear customer, card ending 1234 was debited EGP 250.00 at CAFE ROSTA " +
            "on 24/11/2026 18:45. Available balance EGP 4,500.00."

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
        runBlocking { settings.setConfidenceThreshold(0.1) }
        val resolver = BankResolver(banks, SmsTestSupport.bankConfigRepository())

        ingestor = SmsIngestor(
            database = database,
            repository = repository,
            bankResolver = resolver,
            bankRepository = banks,
            senderRouteResolver = SmsTestSupport.senderRouteResolver(database),
            settingsRepository = settings,
        )
        processor = DefaultSmsProcessor(
            database = database,
            repository = repository,
            bankResolver = resolver,
            senderRouteResolver = SmsTestSupport.senderRouteResolver(database),
            settingsRepository = settings,
            llmParserProvider = { null },
            categoryRulesProvider = testCategoryRulesProvider(),
            syncScheduler = object : SyncScheduler {
                override suspend fun scheduleNow() = Unit
            },
            profileRepository = profiles,
            categoryRepository = categories,
            reviewRepository = com.expensetracker.data.repository.ReviewRepository(
                database.reviewDao(),
            ),
            rejectedMessageRepository = com.expensetracker.data.repository
                .RejectedMessageRepository(database.rejectedMessageDao()),
            rawSmsDao = database.rawSmsDao(),
            profileEventSink = events,
            reviewEventSink = NoOpReviewEventSink,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun unknownSenderAutoCreateOnCreatesBankSenderCardAndTransaction() = runBlocking {
        val rawId = ingest("NBE", genericBody)
        val result = processor.process(rawId)
        assertTrue(result is SmsProcessResult.Persisted)

        val bank = requireNotNull(banks.findBySender("NBE"))
        assertEquals("NBE", bank.name)
        assertTrue(bank.autoCreated)
        assertTrue(bank.needsSetup)
        assertTrue(bank.id.startsWith("auto-"))
        assertEquals(listOf("NBE"), banks.sendersFor(bank.id).map { it.sender })
        assertEquals(3, banks.count())

        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertEquals(25000L, stored.amountMinor)
        assertEquals("EGP", stored.currency)
        assertEquals(bank.id, stored.bankId)
        assertEquals(TransactionOrigin.SMS, stored.origin)
        assertNotNull(stored.profileId)
        assertEquals(SeedData.categoryId(Category.DINING), stored.categoryId)
        assertNotNull(repository.findOutbox(stored.id))
        assertEquals(OutboxState.PENDING, repository.findOutbox(stored.id)!!.state)

        val profile = requireNotNull(profiles.findById(stored.profileId!!))
        assertEquals(ProfileType.UNSPECIFIED, profile.type)
        assertEquals("1234", profile.last4)
        assertEquals(bank.id, profile.bankId)
        assertTrue(profile.autoCreated)
        assertTrue(profile.needsSetup)
        assertEquals(1, profiles.count()) // The new card only

        assertEquals(1, events.events.size)
        val event = events.events.single()
        assertEquals(profile.id, event.profileId)
        assertEquals(bank.id, event.bankId)
        assertTrue(event.autoCreatedBank)
    }

    @Test
    fun unknownSenderAutoCreateOffIsIgnored() = runBlocking {
        settings.setAutoCreateEnabled(false)

        assertEquals(SmsIngestResult.UnknownSender, ingestor.ingest(payload("NBE", genericBody)))

        assertEquals(2, banks.count())
        assertEquals(0, repository.rawSmsCount())
        assertEquals(0, repository.transactionCount())
    }

    @Test
    fun otpPromoAndBalanceOnlyUnknownSendersNeverCreateABank() = runBlocking {
        val otp = "Your verification code is 4821 for EGP 200.00 on 24/11/2026. Do not share it."
        val promo = "Exclusive offer: get EGP 100.00 cashback on 24/11/2026. Apply now!"
        val balance = "Your available balance is EGP 4,500.00 on 24/11/2026."

        assertEquals(
            SmsIngestResult.Rejected(SmsRejectionReason.OTP),
            ingestor.ingest(payload("UNKNOWN-OTP", otp)),
        )
        assertEquals(
            SmsIngestResult.Rejected(SmsRejectionReason.MARKETING),
            ingestor.ingest(payload("UNKNOWN-PROMO", promo)),
        )
        assertEquals(
            SmsIngestResult.Rejected(SmsRejectionReason.BALANCE_ONLY),
            ingestor.ingest(payload("UNKNOWN-BALANCE", balance)),
        )

        assertEquals(2, banks.count())
        assertEquals(0, repository.rawSmsCount())
        assertTrue(events.events.isEmpty())
    }

    @Test
    fun aWeakFinancialLookingMessageIsIgnoredNotReviewed() = runBlocking {
        val weak = "EGP 100.00 on 24/11/2026"

        assertEquals(SmsIngestResult.UnknownSender, ingestor.ingest(payload("UNKNOWN-WEAK", weak)))

        assertEquals(2, banks.count())
        assertEquals(0, repository.rawSmsCount())
    }

    @Test
    fun aReplacedLast4CreatesADistinctProfileWithNoMergeSuggestion() = runBlocking {
        val first = ingest("NBE", genericBody)
        val second = ingest(
            "NBE",
            "Card ending 9876 was debited EGP 40.00 at PHARMACY on 24/11/2026 19:00.",
            receivedAt = Instant.parse("2026-11-24T17:00:00Z"),
        )

        assertTrue(processor.process(first) is SmsProcessResult.Persisted)
        assertTrue(processor.process(second) is SmsProcessResult.Persisted)

        val firstProfile = repository.findTransactionForRawSms(first)!!.profileId
        val secondProfile = repository.findTransactionForRawSms(second)!!.profileId
        assertNotNull(firstProfile)
        assertNotNull(secondProfile)
        assertNotEquals(firstProfile, secondProfile)
        assertEquals(2, profiles.count()) // Two cards
    }

    @Test
    fun anExistingBankAndLast4IsReusedWithoutCreatingAnotherProfile() = runBlocking {
        val original = Fixtures.body(Fixtures.CIB_CREDIT_CARD)
        val second = original
            .replace("EGP 87.21", "EGP 91.00")
            .replace("25/11/26", "24/11/26")

        val first = ingest("CIB", original, Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD))
        val secondRaw = ingest(
            "CIB",
            second,
            Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD).plusSeconds(60),
        )

        assertTrue(processor.process(first) is SmsProcessResult.Persisted)
        assertTrue(processor.process(secondRaw) is SmsProcessResult.Persisted)

        val firstTx = repository.findTransactionForRawSms(first)!!
        val secondTx = repository.findTransactionForRawSms(secondRaw)!!
        assertEquals("4017", firstTx.instrumentLast4)
        assertEquals(firstTx.profileId, secondTx.profileId)
        assertEquals(ProfileType.CREDIT, profiles.findById(firstTx.profileId!!)!!.type)
        assertEquals(1, profiles.count()) // CIB 4017
        assertEquals(1, events.events.size)
    }

    @Test
    fun noLast4AutoCreateOnUsesTheGroupAccountWallet() = runBlocking {
        val body = "تم تحويل لحظي بمبلغ 150.00 جم من حسابك بتاريخ 20-11-2026 10:15"
        val rawId = ingest("INSTA BANK", body, Instant.parse("2026-11-20T08:20:00Z"))

        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)

        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertNull(stored.instrumentLast4)
        assertEquals(SeedData.categoryId(Category.TRANSFER), stored.categoryId)

        val profile = requireNotNull(profiles.findById(requireNotNull(stored.profileId)))
        assertEquals("Account", profile.name)
        assertEquals(ProfileType.UNSPECIFIED, profile.type)
        assertNull(profile.last4)
        assertEquals(
            SeedData.bankProfileGroupId(requireNotNull(banks.findBySender("INSTA BANK")).id),
            profile.groupId,
        )
        assertEquals(1, profiles.count()) // The group's Account wallet
    }

    @Test
    fun everyLockedFixtureResolvesItsCategoryId() = runBlocking {
        Fixtures.allIds.forEach { fixtureId ->
            val rawId = ingest(
                Fixtures.sender(fixtureId),
                Fixtures.body(fixtureId),
                Fixtures.receivedAt(fixtureId),
            )
            assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)

            val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
            assertEquals(
                "fixture $fixtureId category ${stored.category}",
                SeedData.categoryId(stored.category),
                stored.categoryId,
            )
        }
        assertEquals(4, repository.transactionCount())
    }

    @Test
    fun retryingIngestionAndProcessingDoesNotDuplicateBanksOrProfiles() = runBlocking {
        val first = ingest("NBE", genericBody)
        assertTrue(processor.process(first) is SmsProcessResult.Persisted)

        val duplicate = ingestor.ingest(payload("NBE", genericBody))
        assertEquals(SmsIngestResult.AlreadyProcessed, duplicate)

        assertTrue(processor.process(first) is SmsProcessResult.AlreadyProcessed)

        assertEquals(3, banks.count())
        assertEquals(1, profiles.count())
        assertEquals(1, repository.rawSmsCount())
        assertEquals(1, repository.transactionCount())
    }

    @Test
    fun profileEventsAndResultsNeverContainTheRawBody() = runBlocking {
        val rawId = ingest("NBE", genericBody)
        val result = processor.process(rawId)

        val rendered = events.events.joinToString(" | ") { it.toString() } + " | " + result.toString()
        assertFalse(rendered.contains("CAFE ROSTA"))
        assertFalse(rendered.contains("250.00"))
        assertFalse(rendered.contains(genericBody))
        assertFalse(rendered.contains("card ending 1234"))
    }

    private fun payload(
        sender: String,
        body: String,
        receivedAt: Instant = Instant.parse("2026-11-24T16:45:00Z"),
    ): SmsPayload = SmsPayload(sender = sender, body = body, receivedAt = receivedAt)

    private suspend fun ingest(
        sender: String,
        body: String,
        receivedAt: Instant = Instant.parse("2026-11-24T16:45:00Z"),
    ): Long = (ingestor.ingest(payload(sender, body, receivedAt)) as SmsIngestResult.Scheduled)
        .rawSmsId

    private class RecordingProfileEventSink : ProfileEventSink {
        val events = mutableListOf<ProfileCreatedEvent>()

        override suspend fun onProfileCreated(event: ProfileCreatedEvent) {
            events += event
        }
    }
}
