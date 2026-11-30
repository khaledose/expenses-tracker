package com.expensetracker.ingest

import com.expensetracker.data.config.BankResolver
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileEntity
import com.expensetracker.data.local.ProfileGroupEntity
import com.expensetracker.data.local.ProfileSenderOverrideEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.repository.BankRepository
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.data.repository.ProfileRepository
import com.expensetracker.data.repository.RejectedMessageRepository
import com.expensetracker.data.repository.ReviewRepository
import com.expensetracker.data.repository.SenderRouteResolver
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.events.ProfileCreatedEvent
import com.expensetracker.domain.events.ProfileEventSink
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.ProfileType
import com.expensetracker.domain.parse.Fixtures
import com.expensetracker.testing.InMemoryPreferencesDataStore
import com.expensetracker.testing.NoOpSyncOutboxWriter
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T03 two-level sender routing: wallet override -> global sender -> group ->
 * last-4 wallet, the auto-create toggle, and the no-last-4 fallbacks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SenderRouteIngestionTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository
    private lateinit var banks: BankRepository
    private lateinit var profiles: ProfileRepository
    private lateinit var settings: SettingsRepository
    private lateinit var routeResolver: SenderRouteResolver
    private lateinit var ingestor: SmsIngestor
    private lateinit var processor: SmsProcessor
    private val events = RecordingProfileEventSink()

    private val cibGroupId = SeedData.bankProfileGroupId("CIB")
    private val hsbcGroupId = SeedData.bankProfileGroupId("HSBC")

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
        settings = SettingsRepository(InMemoryPreferencesDataStore())
        routeResolver = SmsTestSupport.senderRouteResolver(database)
        runBlocking { settings.setConfidenceThreshold(0.1) }
        val bankResolver = BankResolver(banks, SmsTestSupport.bankConfigRepository())

        ingestor = SmsIngestor(
            database = database,
            repository = repository,
            bankResolver = bankResolver,
            bankRepository = banks,
            senderRouteResolver = routeResolver,
            settingsRepository = settings,
        )
        processor = DefaultSmsProcessor(
            database = database,
            repository = repository,
            bankResolver = bankResolver,
            senderRouteResolver = routeResolver,
            settingsRepository = settings,
            llmParserProvider = { null },
            categoryRulesProvider = testCategoryRulesProvider(),
            syncScheduler = object : SyncScheduler {
                override suspend fun scheduleNow() = Unit
            },
            profileRepository = profiles,
            categoryRepository = CategoryRepository(database.categoryDao(), NoOpSyncOutboxWriter),
            reviewRepository = ReviewRepository(database.reviewDao()),
            rejectedMessageRepository = RejectedMessageRepository(database.rejectedMessageDao()),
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
    fun walletOverrideWinsOverAGlobalSenderAndIgnoresTheParsedLast4() = runBlocking {
        val group = insertGroup(
            id = "profile-group-wallet-test",
            type = ProfileGroupType.MOBILE_WALLET,
            name = "Vodafone Wallet",
        )
        val internalBank = requireNotNull(
            banks.ensureInternalBankForGroup(group.id, "WALLETBANK"),
        )
        insertWallet(
            id = "wallet-override",
            groupId = group.id,
            name = "Vodafone",
            type = ProfileType.WALLET,
            bankId = internalBank.id,
        )
        insertOverride("wallet-override", "WALLETOVERRIDE")
        // The same sender is also a global CIB binding; the override must win.
        banks.addSender("CIB", "WALLETOVERRIDE")

        val rawId = ingest("WALLETOVERRIDE", genericBody)

        val raw = requireNotNull(repository.findRawSms(rawId))
        assertEquals(internalBank.id, raw.bankId)

        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertEquals("wallet-override", stored.profileId)
        assertEquals("1234", stored.instrumentLast4)
        // The parsed last-4 never creates or reassigns another wallet.
        assertEquals(1, profiles.count())
        assertTrue(profiles.listProfilesForGroup(cibGroupId).isEmpty())
    }

    @Test
    fun globalSenderAndLast4ResolveTheWalletInsideTheBankGroup() = runBlocking {
        insertWallet(
            id = "wallet-cib-4017",
            groupId = cibGroupId,
            name = "CIB 4017",
            type = ProfileType.CREDIT,
            bankId = "CIB",
            last4 = "4017",
        )

        val rawId = ingestFixture(Fixtures.CIB_CREDIT_CARD)

        assertEquals("CIB", requireNotNull(repository.findRawSms(rawId)).bankId)
        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertEquals("wallet-cib-4017", stored.profileId)
        assertEquals(1, profiles.count())
        assertEquals(OutboxState.PENDING, requireNotNull(repository.findOutbox(stored.id)).state)
    }

    @Test
    fun newLast4CreatesAWalletInsideTheRoutedGroup() = runBlocking {
        val body = Fixtures.body(Fixtures.CIB_CREDIT_CARD).replace("4017", "7788")
        val receivedAt = Fixtures.receivedAt(Fixtures.CIB_CREDIT_CARD).plusSeconds(60)

        val rawId = ingest("CIB", body, receivedAt)

        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        val profile = requireNotNull(profiles.findById(requireNotNull(stored.profileId)))
        assertEquals("7788", profile.last4)
        assertEquals(cibGroupId, profile.groupId)
        assertEquals("CIB", profile.bankId)
        assertEquals(ProfileType.CREDIT, profile.type)
        assertTrue(profile.autoCreated)
        assertTrue(profile.needsSetup)
        assertEquals(1, profiles.count())
        assertEquals(1, events.events.size)
    }

    @Test
    fun autoCreateOffLeavesAnUnknownCardUnassigned() = runBlocking {
        settings.setAutoCreateEnabled(false)

        val rawId = ingestFixture(Fixtures.CIB_CREDIT_CARD)

        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertEquals("4017", stored.instrumentLast4)
        assertNull(stored.profileId)
        assertEquals(0, profiles.count()) // No wallet is created
        assertTrue(profiles.listProfilesForGroup(cibGroupId).isEmpty())
    }

    @Test
    fun noLast4UsesTheSingleWalletWithoutASuffix() = runBlocking {
        insertWallet(
            id = "wallet-cib-account",
            groupId = cibGroupId,
            name = "CIB Account",
            type = ProfileType.UNSPECIFIED,
            bankId = "CIB",
            last4 = null,
        )

        val rawId = ingest("CIB", bodyWithoutLast4(), Instant.parse("2026-11-24T16:45:00Z"))

        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertNull(stored.instrumentLast4)
        assertEquals("wallet-cib-account", stored.profileId)
        assertEquals(1, profiles.count())
    }

    @Test
    fun noLast4WithAutoCreateOnCreatesAGroupAccountWallet() = runBlocking {
        val rawId = ingest("CIB", bodyWithoutLast4(), Instant.parse("2026-11-24T16:45:00Z"))

        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        val profile = requireNotNull(profiles.findById(requireNotNull(stored.profileId)))
        assertEquals("Account", profile.name)
        assertEquals(ProfileType.UNSPECIFIED, profile.type)
        assertNull(profile.last4)
        assertEquals(cibGroupId, profile.groupId)
        assertEquals(1, profiles.count())
    }

    @Test
    fun noLast4WithAutoCreateOffStaysUnassigned() = runBlocking {
        settings.setAutoCreateEnabled(false)

        val rawId = ingest("CIB", bodyWithoutLast4(), Instant.parse("2026-11-24T16:45:00Z"))

        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertNull(stored.profileId)
        assertEquals(0, profiles.count())
    }

    @Test
    fun severalNullLast4WalletsLeaveTheTransactionUnassigned() = runBlocking {
        insertWallet(
            id = "wallet-cib-account-a",
            groupId = cibGroupId,
            name = "CIB Account A",
            type = ProfileType.UNSPECIFIED,
            bankId = "CIB",
            last4 = null,
        )
        insertWallet(
            id = "wallet-cib-account-b",
            groupId = cibGroupId,
            name = "CIB Account B",
            type = ProfileType.UNSPECIFIED,
            bankId = "CIB",
            last4 = null,
        )

        val rawId = ingest("CIB", bodyWithoutLast4(), Instant.parse("2026-11-24T16:45:00Z"))

        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        assertNull(stored.profileId)
        assertEquals(2, profiles.count())
        assertTrue(profiles.listProfilesForGroup(cibGroupId).none { it.name == "Account" })
    }

    @Test
    fun unknownSenderCreatesBankGroupAndSenderBehindTheFinancialGate() = runBlocking {
        val groupsBefore = database.profileGroupDao().count()

        val rawId = ingest("NEWBANK", genericBody)

        val bank = requireNotNull(banks.findBySender("NEWBANK"))
        assertEquals(listOf("NEWBANK"), banks.sendersFor(bank.id).map { it.sender })
        assertEquals(groupsBefore + 1, database.profileGroupDao().count())

        val group = requireNotNull(
            database.profileGroupDao().findActiveByBankId(bank.id),
        )
        assertEquals(SeedData.bankProfileGroupId(bank.id), group.id)
        assertEquals(ProfileGroupType.BANK, group.type)
        assertEquals(bank.id, group.bankId)
        assertEquals(bank.id, requireNotNull(repository.findRawSms(rawId)).bankId)

        val rejected = ingestor.ingest(
            SmsPayload(
                sender = "PROMO-SENDER",
                body = "Exclusive offer: get EGP 100.00 cashback on 24/11/2026. Apply now!",
                receivedAt = Instant.parse("2026-11-24T16:50:00Z"),
            ),
        )
        assertEquals(SmsIngestResult.Rejected(SmsRejectionReason.MARKETING), rejected)
        assertNull(banks.findBySender("PROMO-SENDER"))
        assertEquals(groupsBefore + 1, database.profileGroupDao().count())
    }

    @Test
    fun unknownSenderWithAutoCreateOffNeverCreatesABankOrGroup() = runBlocking {
        settings.setAutoCreateEnabled(false)
        val groupsBefore = database.profileGroupDao().count()

        val result = ingestor.ingest(
            SmsPayload(
                sender = "NEWBANK",
                body = genericBody,
                receivedAt = Instant.parse("2026-11-24T16:45:00Z"),
            ),
        )

        assertEquals(SmsIngestResult.UnknownSender, result)
        assertNull(banks.findBySender("NEWBANK"))
        assertEquals(groupsBefore, database.profileGroupDao().count())
        assertEquals(0, repository.rawSmsCount())
    }

    @Test
    fun aDeletedOverrideFallsThroughToTheGlobalRoute() = runBlocking {
        banks.addSender("CIB", "DELETED-OVERRIDE")
        insertWallet(
            id = "wallet-deleted-override",
            groupId = cibGroupId,
            name = "Old wallet",
            type = ProfileType.WALLET,
            bankId = "CIB",
            last4 = null,
            deletedAt = Instant.parse("2026-11-24T12:00:00Z"),
        )
        insertOverride("wallet-deleted-override", "DELETED-OVERRIDE")

        val rawId = ingestFixture(Fixtures.CIB_CREDIT_CARD, sender = "DELETED-OVERRIDE")

        assertEquals("CIB", requireNotNull(repository.findRawSms(rawId)).bankId)
        assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)
        val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
        val profile = requireNotNull(profiles.findById(requireNotNull(stored.profileId)))
        assertEquals(cibGroupId, profile.groupId)
        assertEquals("4017", profile.last4)
        assertTrue(profile.id != "wallet-deleted-override")
        assertEquals(1, profiles.count())
    }

    @Test
    fun everyLockedFixtureStillParsesExactlyAndRoutesToItsBankGroup() = runBlocking {
        data class Expectation(
            val amountMinor: Long,
            val currency: String,
            val direction: String,
            val last4: String,
            val groupId: String,
        )

        val expected = linkedMapOf(
            Fixtures.CIB_CREDIT_CARD to Expectation(8721L, "EGP", "DEBIT", "4017", cibGroupId),
            Fixtures.CIB_INSTAPAY to Expectation(20000L, "EGP", "DEBIT", "3248", cibGroupId),
            Fixtures.CIB_DEBIT_CARD to Expectation(26116L, "EUR", "DEBIT", "4816", cibGroupId),
            Fixtures.HSBC_CREDIT_CARD to Expectation(17999L, "EGP", "DEBIT", "9701", hsbcGroupId),
        )

        expected.forEach { (fixtureId, expectation) ->
            val rawId = ingestFixture(fixtureId)
            assertTrue(processor.process(rawId) is SmsProcessResult.Persisted)

            val stored = requireNotNull(repository.findTransactionForRawSms(rawId))
            assertEquals("fixture $fixtureId amount", expectation.amountMinor, stored.amountMinor)
            assertEquals("fixture $fixtureId currency", expectation.currency, stored.currency)
            assertEquals("fixture $fixtureId direction", expectation.direction, stored.direction.name)
            assertEquals("fixture $fixtureId last4", expectation.last4, stored.instrumentLast4)

            val profile = requireNotNull(profiles.findById(requireNotNull(stored.profileId)))
            assertEquals("fixture $fixtureId group", expectation.groupId, profile.groupId)
            assertEquals("fixture $fixtureId wallet last4", expectation.last4, profile.last4)
        }

        assertEquals(4, repository.transactionCount())
        assertEquals(4, repository.outboxCount(OutboxState.PENDING))
    }

    @Test
    fun resultsAndProfileEventsNeverContainTheRawBody() = runBlocking {
        val body = "Dear customer, card ending 1234 was debited EGP 250.00 at SECRET MERCHANT " +
            "on 24/11/2026 18:45."
        val rawId = ingest("NEWBANK", body)

        val result = processor.process(rawId)
        val rendered = events.events.joinToString(" | ") { it.toString() } + " | " + result

        assertFalse(rendered.contains(body))
        assertFalse(rendered.contains("SECRET MERCHANT"))
        assertFalse(rendered.contains("250.00"))
        assertFalse(rendered.contains("card ending 1234"))
    }

    private suspend fun ingestFixture(
        fixtureId: String,
        sender: String = Fixtures.sender(fixtureId),
    ): Long = ingest(sender, Fixtures.body(fixtureId), Fixtures.receivedAt(fixtureId))

    private suspend fun ingest(
        sender: String,
        body: String,
        receivedAt: Instant = Instant.parse("2026-11-24T16:45:00Z"),
    ): Long {
        val result = ingestor.ingest(
            SmsPayload(sender = sender, body = body, receivedAt = receivedAt),
        )
        return (result as SmsIngestResult.Scheduled).rawSmsId
    }

    private fun bodyWithoutLast4(): String =
        Fixtures.body(Fixtures.CIB_CREDIT_CARD).replace(" ending with#4017", "")

    private suspend fun insertGroup(
        id: String,
        type: ProfileGroupType,
        name: String,
    ): ProfileGroupEntity {
        val group = ProfileGroupEntity(
            id = id,
            type = type,
            name = name,
            bankId = null,
            autoCreated = false,
            needsSetup = false,
            createdAt = Instant.parse("2026-11-24T10:00:00Z"),
            updatedAt = Instant.parse("2026-11-24T10:00:00Z"),
        )
        database.profileGroupDao().insert(group)
        return group
    }

    private suspend fun insertWallet(
        id: String,
        groupId: String,
        name: String,
        type: ProfileType,
        bankId: String?,
        last4: String? = null,
        deletedAt: Instant? = null,
    ) {
        database.profileDao().insert(
            ProfileEntity(
                id = id,
                groupId = groupId,
                type = type,
                name = name,
                bankId = bankId,
                last4 = last4,
                billingStartDay = null,
                billingCycleDays = null,
                autoCreated = false,
                needsSetup = false,
                createdAt = Instant.parse("2026-11-24T10:00:00Z"),
                updatedAt = Instant.parse("2026-11-24T10:00:00Z"),
                deletedAt = deletedAt,
            ),
        )
    }

    private suspend fun insertOverride(profileId: String, sender: String) {
        database.profileSenderOverrideDao().insert(
            ProfileSenderOverrideEntity(
                profileId = profileId,
                sender = sender,
                normalizedSender = SeedData.normalizeSender(sender),
            ),
        )
    }

    private class RecordingProfileEventSink : ProfileEventSink {
        val events = mutableListOf<ProfileCreatedEvent>()

        override suspend fun onProfileCreated(event: ProfileCreatedEvent) {
            events += event
        }
    }
}
