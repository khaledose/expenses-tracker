package com.expensetracker.data.sync

import androidx.room.Room
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.ProfileGroupEntity
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.toEntity
import com.expensetracker.data.repository.PersistResult
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxItem
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.CategoryRecord
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileGroupType
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.domain.model.Transaction
import com.expensetracker.testing.FakeSecretStore
import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DefaultSyncEngineTest {

    private lateinit var database: ExpensesDatabase
    private lateinit var repository: TransactionRepository
    private lateinit var store: DatabaseSyncStore
    private lateinit var writer: DefaultSyncOutboxWriter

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
        store = DatabaseSyncStore(
            database = database,
            transactionDao = database.transactionDao(),
            outboxDao = database.outboxDao(),
            profileDao = database.profileDao(),
            categoryDao = database.categoryDao(),
        )
        writer = DefaultSyncOutboxWriter(
            database = database,
            outboxDao = database.outboxDao(),
            transactionDao = database.transactionDao(),
        )
        // Profiles reference their group; this test builds an otherwise empty
        // database, so only the Cash group the fixtures use is seeded.
        runBlocking {
            database.profileGroupDao().insert(
                ProfileGroupEntity(
                    id = SeedData.CASH_PROFILE_GROUP_ID,
                    type = ProfileGroupType.CASH,
                    name = SeedData.CASH_PROFILE_GROUP_NAME,
                    bankId = null,
                    autoCreated = false,
                    needsSetup = false,
                    createdAt = SYNC_TEST_NOW,
                    updatedAt = SYNC_TEST_NOW,
                ),
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun acceptedBatchMarksSyncedAndStoresServerId() = runBlocking {
        val first = persist(sequence = 1)
        val second = persist(sequence = 2)
        val sender = RecordingSyncSender()

        val result = engine(sender).syncOnce()

        assertEquals(SyncRunResult.Completed, result)
        assertEquals(1, sender.callCount)
        assertEquals(setOf(first, second), sender.batches.single().map { it.id }.toSet())

        listOf(first, second).forEach { id ->
            val outbox = repository.findOutbox(id)!!
            assertEquals(OutboxState.SYNCED, outbox.state)
            assertNull(outbox.lastError)
            assertNull(outbox.nextAttemptAt)
            assertEquals("srv-$id", repository.findTransaction(id)!!.serverId)
        }
    }

    @Test
    fun batchingStopsAtFiftyRowsPerRequest() = runBlocking {
        repeat(55) { persist(sequence = it) }
        val sender = RecordingSyncSender()

        val result = engine(sender).syncOnce()

        assertEquals(SyncRunResult.Completed, result)
        assertEquals(listOf(50, 5), sender.batches.map { it.size })
        assertEquals(0, repository.outboxCount(OutboxState.PENDING))
        assertEquals(55, repository.outboxCount(OutboxState.SYNCED))
    }

    @Test
    fun retryableRejectionSchedulesExponentialBackoff() = runBlocking {
        val id = persist(sequence = 1)
        val sender = RecordingSyncSender {
            SyncBatchResult.Parsed(
                accepted = emptyList(),
                rejected = listOf(
                    SyncRejectedItem(it.single().id.toString(), "UPSTREAM", retryable = true),
                ),
            )
        }

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())

        val outbox = repository.findOutbox(id)!!
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(1, outbox.attemptCount)
        assertEquals("UPSTREAM", outbox.lastError)
        assertEquals(SYNC_TEST_NOW.plusSeconds(60), outbox.nextAttemptAt)
    }

    @Test
    fun nonRetryableRejectionBlocksWithSafeCode() = runBlocking {
        val id = persist(sequence = 1)
        val sender = RecordingSyncSender {
            SyncBatchResult.Parsed(
                accepted = emptyList(),
                rejected = listOf(
                    SyncRejectedItem(
                        clientId = it.single().id.toString(),
                        code = "BAD DATA\nwith newline",
                        retryable = false,
                    ),
                ),
            )
        }

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())

        val outbox = repository.findOutbox(id)!!
        assertEquals(OutboxState.BLOCKED, outbox.state)
        assertEquals("BAD_DATA_with_newline", outbox.lastError)
        assertNull(outbox.nextAttemptAt)
    }

    @Test
    fun missingPerItemResultIsRetried() = runBlocking {
        val id = persist(sequence = 1)
        val sender = RecordingSyncSender {
            SyncBatchResult.Parsed(accepted = emptyList(), rejected = emptyList())
        }

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())

        val outbox = repository.findOutbox(id)!!
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(1, outbox.attemptCount)
        assertEquals(DefaultSyncEngine.CODE_NO_RESULT, outbox.lastError)
        assertEquals(SYNC_TEST_NOW.plusSeconds(60), outbox.nextAttemptAt)
    }

    @Test
    fun wholeBatchRejectionSplitsAndBlocksOnlyTheBadItem() = runBlocking {
        val bad = persist(sequence = 1, amountMinor = 100)
        val good = persist(sequence = 2, amountMinor = 200)
        val sender = RecordingSyncSender { transactions ->
            when {
                transactions.size > 1 -> SyncBatchResult.WholeBatchRejected(400)
                transactions.single().amountMinor == 100L -> SyncBatchResult.WholeBatchRejected(422)
                else -> SyncBatchResult.Parsed(
                    accepted = listOf(
                        SyncAcceptedItem(transactions.single().id.toString(), "srv-ok"),
                    ),
                    rejected = emptyList(),
                )
            }
        }

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())

        assertEquals(3, sender.callCount)
        assertEquals(OutboxState.BLOCKED, repository.findOutbox(bad)!!.state)
        assertEquals("HTTP_422", repository.findOutbox(bad)!!.lastError)
        assertEquals(OutboxState.SYNCED, repository.findOutbox(good)!!.state)
        assertEquals("srv-ok", repository.findTransaction(good)!!.serverId)
    }

    @Test
    fun conflictTreatsTheBatchAsAlreadyAccepted() = runBlocking {
        val id = persist(sequence = 1)
        val sender = RecordingSyncSender { SyncBatchResult.Conflict }

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())

        assertEquals(OutboxState.SYNCED, repository.findOutbox(id)!!.state)
        assertNull(repository.findTransaction(id)!!.serverId)
    }

    @Test
    fun authFailureLeavesRowsPendingWithoutAttempt() = runBlocking {
        val id = persist(sequence = 1)
        val sender = RecordingSyncSender { SyncBatchResult.AuthFailure }

        assertEquals(SyncRunResult.AuthFailure, engine(sender).syncOnce())

        val outbox = repository.findOutbox(id)!!
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(0, outbox.attemptCount)
        assertNull(outbox.nextAttemptAt)
    }

    @Test
    fun rateLimitFeedsRetryAfterIntoNextAttempt() = runBlocking {
        val id = persist(sequence = 1)
        val sender = RecordingSyncSender { SyncBatchResult.RateLimited(120) }

        assertEquals(SyncRunResult.Transient, engine(sender).syncOnce())

        val outbox = repository.findOutbox(id)!!
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(1, outbox.attemptCount)
        assertEquals(DefaultSyncEngine.CODE_HTTP_429, outbox.lastError)
        assertEquals(SYNC_TEST_NOW.plusSeconds(120), outbox.nextAttemptAt)
    }

    @Test
    fun rateLimitWithoutHeaderUsesDefaultCooldown() = runBlocking {
        val id = persist(sequence = 1)
        val sender = RecordingSyncSender { SyncBatchResult.RateLimited(null) }

        assertEquals(SyncRunResult.Transient, engine(sender).syncOnce())

        assertEquals(
            SYNC_TEST_NOW.plusSeconds(60),
            repository.findOutbox(id)!!.nextAttemptAt,
        )
    }

    @Test
    fun serverFailureIsTransientAndDoesNotMarkRows() = runBlocking {
        val id = persist(sequence = 1)
        val sender = RecordingSyncSender { SyncBatchResult.ServerFailure(500) }

        assertEquals(SyncRunResult.Transient, engine(sender).syncOnce())

        val outbox = repository.findOutbox(id)!!
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(0, outbox.attemptCount)
    }

    @Test
    fun malformedResponseIsTransientAndDoesNotMarkRows() = runBlocking {
        val id = persist(sequence = 1)
        val sender = RecordingSyncSender { SyncBatchResult.MalformedResponse }

        assertEquals(SyncRunResult.Transient, engine(sender).syncOnce())

        assertEquals(OutboxState.PENDING, repository.findOutbox(id)!!.state)
        assertEquals(0, repository.findOutbox(id)!!.attemptCount)
    }

    @Test
    fun blankBaseUrlIsNotConfiguredAndSendsNothing() = runBlocking {
        persist(sequence = 1)
        val sender = RecordingSyncSender()

        val result = engine(sender, baseUrl = "   ").syncOnce()

        assertEquals(SyncRunResult.NotConfigured, result)
        assertEquals(0, sender.callCount)
        assertEquals(1, repository.outboxCount(OutboxState.PENDING))
    }

    @Test
    fun invalidBaseUrlIsNotConfigured() = runBlocking {
        persist(sequence = 1)
        val sender = RecordingSyncSender()

        val result = engine(sender, baseUrl = "ftp://sync.example.test").syncOnce()

        assertEquals(SyncRunResult.NotConfigured, result)
        assertEquals(0, sender.callCount)
    }

    @Test
    fun blankTokenIsNotConfiguredAndSendsNothing() = runBlocking {
        persist(sequence = 1)
        val sender = RecordingSyncSender()

        val result = engine(sender, token = null).syncOnce()

        assertEquals(SyncRunResult.NotConfigured, result)
        assertEquals(0, sender.callCount)
        assertEquals(1, repository.outboxCount(OutboxState.PENDING))
    }

    @Test
    fun runReturnsHasMoreWhenBatchLimitLeavesDueRows() = runBlocking {
        repeat(55) { persist(sequence = it) }
        val sender = RecordingSyncSender()

        val result = engine(sender, maxBatchesPerRun = 1).syncOnce()

        assertEquals(SyncRunResult.HasMore, result)
        assertEquals(listOf(50), sender.batches.map { it.size })
        assertEquals(5, repository.outboxCount(OutboxState.PENDING))
    }

    @Test
    fun orphanOutboxRowIsBlockedInsteadOfLooping() = runBlocking {
        val transactionId = UUID.randomUUID()
        val item = OutboxItem(
            id = 1,
            entityType = OutboxEntityType.TRANSACTION,
            entityId = transactionId.toString(),
            state = OutboxState.PENDING,
            attemptCount = 0,
            lastError = null,
            nextAttemptAt = null,
            createdAt = SYNC_TEST_NOW,
        )
        val blocked = mutableMapOf<String, String?>()
        val store = object : SyncStore {
            override suspend fun pendingOutbox(
                now: Instant,
                limit: Int,
                entityType: OutboxEntityType,
            ): List<OutboxItem> =
                if (blocked.isEmpty() && entityType == OutboxEntityType.TRANSACTION) {
                    listOf(item)
                } else {
                    emptyList()
                }

            override suspend fun outboxFor(
                entityType: OutboxEntityType,
                entityId: String,
            ): OutboxItem? = null

            override suspend fun findTransaction(id: UUID): Transaction? = null

            override suspend fun findProfile(id: String): Profile? = null

            override suspend fun findCategory(id: String): CategoryRecord? = null

            override suspend fun markSynced(
                item: OutboxItem,
                serverId: String?,
                now: Instant,
            ): Boolean = false

            override suspend fun markBlocked(item: OutboxItem, error: String?): Boolean {
                blocked[item.entityId] = error
                return true
            }

            override suspend fun markRetry(
                item: OutboxItem,
                error: String?,
                nextAttemptAt: Instant?,
            ): Boolean = false
        }
        val sender = RecordingSyncSender()

        val result = engine(sender, store = store).syncOnce()

        assertEquals(SyncRunResult.Completed, result)
        assertEquals(0, sender.callCount)
        assertEquals(
            DefaultSyncEngine.CODE_LOCAL_TRANSACTION_MISSING,
            blocked[transactionId.toString()],
        )
    }

    @Test
    fun sanitizeErrorCodeKeepsOnlyShortIdentifierCharacters() {
        assertEquals("VALIDATION_ERROR", DefaultSyncEngine.sanitizeErrorCode("VALIDATION_ERROR"))
        assertEquals("http_409", DefaultSyncEngine.sanitizeErrorCode(" http 409 "))
        assertEquals(
            "UNKNOWN",
            DefaultSyncEngine.sanitizeErrorCode("   "),
        )
        assertTrue(
            DefaultSyncEngine.sanitizeErrorCode("x".repeat(500)).length <= 64,
        )
    }

    @Test
    fun drainsCategoriesThenProfilesThenTransactions() = runBlocking {
        database.categoryDao().insert(syncCategory(id = "category-1").toEntity())
        database.profileDao().insert(
            syncProfile(id = "profile-1", bankId = null).toEntity(),
        )
        persist(sequence = 1, profileId = "profile-1", categoryId = "category-1")
        // No explicit enqueue: the engine must bootstrap parent rows that
        // predate the multi-entity outbox (seeded/upgraded data).

        val sender = RecordingSyncSender()

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())
        assertEquals(
            listOf(
                OutboxEntityType.CATEGORY,
                OutboxEntityType.PROFILE,
                OutboxEntityType.TRANSACTION,
            ),
            sender.callOrder,
        )
        assertEquals(1, sender.categoryBatches.single().size)
        assertEquals(1, sender.profileBatches.single().size)
        assertEquals(1, sender.batches.single().size)
    }

    @Test
    fun transactionWaitsWhileItsCategoryIsStillPending() = runBlocking {
        database.categoryDao().insert(syncCategory(id = "category-wait").toEntity())
        writer.enqueueCategory("category-wait", SYNC_TEST_NOW)
        database.outboxDao().markRetry(
            OutboxEntityType.CATEGORY,
            "category-wait",
            "UPSTREAM",
            SYNC_TEST_NOW.plusSeconds(120),
        )
        val transactionId = persist(sequence = 1, categoryId = "category-wait")
        val sender = RecordingSyncSender()

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())

        assertEquals(0, sender.totalCalls)
        val outbox = repository.findOutbox(transactionId)!!
        assertEquals(OutboxState.PENDING, outbox.state)
        assertEquals(0, outbox.attemptCount)
    }

    @Test
    fun blockedParentBlocksTheDependentTransactionInsteadOfDeadlocking() = runBlocking {
        database.categoryDao().insert(syncCategory(id = "category-blocked").toEntity())
        writer.enqueueCategory("category-blocked", SYNC_TEST_NOW)
        database.outboxDao().markBlocked(
            OutboxEntityType.CATEGORY,
            "category-blocked",
            "VALIDATION_ERROR",
        )
        val transactionId = persist(sequence = 1, categoryId = "category-blocked")
        val sender = RecordingSyncSender()

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())

        assertEquals(0, sender.totalCalls)
        val outbox = repository.findOutbox(transactionId)!!
        assertEquals(OutboxState.BLOCKED, outbox.state)
        assertEquals(DefaultSyncEngine.CODE_PARENT_BLOCKED, outbox.lastError)
    }

    @Test
    fun profileAndCategorySoftDeletesUploadTombstones() = runBlocking {
        val deletedAt = SYNC_TEST_NOW.minusSeconds(5)
        database.categoryDao().insert(
            syncCategory(id = "category-deleted", deletedAt = deletedAt).toEntity(),
        )
        database.profileDao().insert(
            syncProfile(
                id = "profile-deleted",
                bankId = null,
                deletedAt = deletedAt,
            ).toEntity(),
        )
        writer.enqueueCategory("category-deleted", SYNC_TEST_NOW)
        writer.enqueueProfile("profile-deleted", SYNC_TEST_NOW)

        val sender = RecordingSyncSender()

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())

        assertEquals(deletedAt, sender.categoryBatches.single().single().deletedAt)
        assertEquals(deletedAt, sender.profileBatches.single().single().deletedAt)
    }

    @Test
    fun missingProfileOrCategoryRowIsBlockedNotRetriedForever() = runBlocking {
        writer.enqueueProfile("missing-profile", SYNC_TEST_NOW)
        writer.enqueueCategory("missing-category", SYNC_TEST_NOW)
        val sender = RecordingSyncSender()

        assertEquals(SyncRunResult.Completed, engine(sender).syncOnce())

        assertEquals(0, sender.totalCalls)
        assertEquals(
            DefaultSyncEngine.CODE_LOCAL_PROFILE_MISSING,
            database.outboxDao()
                .findByEntity(OutboxEntityType.PROFILE, "missing-profile")!!
                .lastError,
        )
        assertEquals(
            DefaultSyncEngine.CODE_LOCAL_CATEGORY_MISSING,
            database.outboxDao()
                .findByEntity(OutboxEntityType.CATEGORY, "missing-category")!!
                .lastError,
        )
    }

    private suspend fun persist(
        sequence: Int,
        id: UUID = UUID.randomUUID(),
        amountMinor: Long = 8_721,
        profileId: String? = "profile-cib-primary",
        categoryId: String? = "category-shopping",
    ): UUID {
        val rawSms = RawSmsDraft(
            fingerprint = "fp-sync-$sequence-$id",
            sender = "CIB",
            body = "synthetic sync fixture $sequence",
            receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
            subscriptionId = null,
            bankId = "CIB",
        )
        val result = repository.persist(
            rawSms = rawSms,
            transaction = syncTransactionDraft(
                id = id,
                amountMinor = amountMinor,
                profileId = profileId,
                categoryId = categoryId,
            ),
            now = SYNC_TEST_NOW,
        )
        assertTrue(result is PersistResult.Inserted)
        return id
    }

    private suspend fun engine(
        sender: SyncBatchSender,
        store: SyncStore = this.store,
        baseUrl: String = SYNC_TEST_BASE_URL,
        token: String? = SYNC_TEST_TOKEN,
        maxBatchesPerRun: Int = DefaultSyncEngine.DEFAULT_MAX_BATCHES_PER_RUN,
    ): DefaultSyncEngine {
        val settingsRepository = SettingsRepository(InMemoryPreferencesDataStore())
        settingsRepository.setSyncBaseUrl(baseUrl)

        val secretStore = FakeSecretStore()
        if (token != null) secretStore.setSyncToken(token)

        return DefaultSyncEngine(
            store = store,
            settingsRepository = settingsRepository,
            secretStore = secretStore,
            sender = sender,
            clock = { SYNC_TEST_NOW },
            maxBatchesPerRun = maxBatchesPerRun,
        )
    }
}
