package com.expensetracker.data.sync

import androidx.room.Room
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.repository.PersistResult
import com.expensetracker.data.repository.TransactionRepository
import com.expensetracker.data.settings.SettingsRepository
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.testing.FakeSecretStore
import com.expensetracker.testing.InMemoryPreferencesDataStore
import java.time.Instant
import java.util.UUID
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

/**
 * The queue is the durability boundary: a process restart must not lose a
 * PENDING row, and a retried batch must reuse the same client id instead of
 * inserting a duplicate.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncDurabilityTest {

    private val context = RuntimeEnvironment.getApplication()
    private var database: ExpensesDatabase? = null
    private val transactionId = UUID.randomUUID()

    @Before
    fun setUp() {
        context.deleteDatabase(DATABASE_NAME)
    }

    @After
    fun tearDown() {
        database?.close()
        database = null
        context.deleteDatabase(DATABASE_NAME)
    }

    @Test
    fun pendingRowSurvivesRestartAndRetryReusesTheSameClientId() = runBlocking {
        open()
        persistPending()
        close()

        // First process run: transport dies before the server sees anything.
        open()
        val failing = RecordingSyncSender(transactionResponder = { SyncBatchResult.NetworkFailure })
        assertEquals(SyncRunResult.Transient, engine(failing).syncOnce())
        assertEquals(
            OutboxState.PENDING,
            database!!.outboxDao().findByEntity(
                com.expensetracker.domain.model.OutboxEntityType.TRANSACTION,
                transactionId.toString(),
            )!!.state,
        )
        close()

        // Second process run: the same row, same client id, accepted once.
        open()
        val accepting = RecordingSyncSender()
        assertEquals(SyncRunResult.Completed, engine(accepting).syncOnce())

        assertEquals(1, database!!.outboxDao().count())
        assertEquals(
            listOf(transactionId.toString()),
            accepting.batches.flatten().map { it.id.toString() },
        )
        assertEquals(
            OutboxState.SYNCED,
            database!!.outboxDao().findByEntity(
                com.expensetracker.domain.model.OutboxEntityType.TRANSACTION,
                transactionId.toString(),
            )!!.state,
        )

        // Running again sends nothing and creates no duplicate row.
        assertEquals(SyncRunResult.Completed, engine(RecordingSyncSender()).syncOnce())
        assertEquals(1, database!!.outboxDao().count())
        close()
    }

    private fun open() {
        database = Room.databaseBuilder(
            context,
            ExpensesDatabase::class.java,
            DATABASE_NAME,
        )
            .allowMainThreadQueries()
            .build()
    }

    private fun close() {
        database?.close()
        database = null
    }

    private suspend fun persistPending() {
        val db = database!!
        val repository = TransactionRepository(
            database = db,
            rawSmsDao = db.rawSmsDao(),
            transactionDao = db.transactionDao(),
            outboxDao = db.outboxDao(),
        )
        val result = repository.persist(
            rawSms = RawSmsDraft(
                fingerprint = "durability-$transactionId",
                sender = "CIB",
                body = "synthetic durability fixture",
                receivedAt = Instant.parse("2026-11-25T09:05:00Z"),
                subscriptionId = null,
                bankId = "CIB",
            ),
            transaction = syncTransactionDraft(
                id = transactionId,
                profileId = null,
                categoryId = null,
            ),
            now = SYNC_TEST_NOW,
        )
        assertTrue(result is PersistResult.Inserted)
    }

    private suspend fun engine(sender: SyncBatchSender): DefaultSyncEngine {
        val db = database!!
        val settings = SettingsRepository(InMemoryPreferencesDataStore())
        settings.setSyncBaseUrl(SYNC_TEST_BASE_URL)
        val secrets = FakeSecretStore()
        secrets.setSyncToken(SYNC_TEST_TOKEN)
        return DefaultSyncEngine(
            store = DatabaseSyncStore(
                database = db,
                transactionDao = db.transactionDao(),
                outboxDao = db.outboxDao(),
                profileDao = db.profileDao(),
                categoryDao = db.categoryDao(),
            ),
            settingsRepository = settings,
            secretStore = secrets,
            sender = sender,
            clock = { SYNC_TEST_NOW },
        )
    }

    private companion object {
        const val DATABASE_NAME = "sync-durability-test.db"
    }
}
