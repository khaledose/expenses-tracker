package com.expensetracker.data.repository

import com.expensetracker.data.local.OutboxEntity
import com.expensetracker.data.local.rawSmsEntity
import com.expensetracker.data.local.seededInMemoryDatabase
import com.expensetracker.data.local.testTransaction
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.ingest.SmsWorkScheduler
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Real Room semantics for the status detail actions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProcessingActionsTest {

    private val database = seededInMemoryDatabase()
    private val workScheduler = ActionWorkScheduler()
    private val syncScheduler = ActionSyncScheduler()

    @After
    fun tearDown() {
        database.close()
    }

    private fun actions() = RoomProcessingActions(
        database = database,
        rawSmsDao = database.rawSmsDao(),
        transactionDao = database.transactionDao(),
        outboxDao = database.outboxDao(),
        smsWorkScheduler = workScheduler,
        syncScheduler = syncScheduler,
    )

    @Test
    fun deletingAMessageKeepsTheParsedTransaction() = runTest {
        val rawId = database.rawSmsDao().insert(rawSmsEntity(fingerprint = "keep-tx"))
        val transaction = testTransaction(rawSmsId = rawId)
        database.transactionDao().insert(transaction)

        val result = actions().deleteMessage(rawId)

        assertEquals(ProcessingActionResult.DONE, result)
        assertNull(database.rawSmsDao().findById(rawId))
        assertNotNull(database.transactionDao().findById(transaction.id))
        assertNull(database.transactionDao().findById(transaction.id)?.rawSmsId)
    }

    @Test
    fun deletingAMissingMessageReportsMissing() = runTest {
        assertEquals(
            ProcessingActionResult.MISSING,
            actions().deleteMessage(404L),
        )
    }

    @Test
    fun deletingATransactionAlsoDropsItsOutboxRow() = runTest {
        val transaction = testTransaction()
        database.transactionDao().insert(transaction)
        database.outboxDao().insert(
            OutboxEntity(
                entityType = OutboxEntityType.TRANSACTION,
                entityId = transaction.id,
                state = OutboxState.PENDING,
                createdAt = Instant.parse("2026-11-25T09:00:00Z"),
            ),
        )

        val result = actions().deleteTransaction(transaction.id)

        assertEquals(ProcessingActionResult.DONE, result)
        assertNull(database.transactionDao().findById(transaction.id))
        assertNull(
            database.outboxDao().findByEntity(OutboxEntityType.TRANSACTION, transaction.id),
        )
    }

    @Test
    fun reprocessingEnqueuesTheWorkerForAnExistingMessage() = runTest {
        val rawId = database.rawSmsDao().insert(rawSmsEntity(fingerprint = "reprocess"))

        assertEquals(ProcessingActionResult.DONE, actions().reprocessMessage(rawId))
        assertEquals(listOf(rawId), workScheduler.enqueued)

        assertEquals(
            ProcessingActionResult.MISSING,
            actions().reprocessMessage(999L),
        )
        assertEquals(listOf(rawId), workScheduler.enqueued)
    }

    @Test
    fun retrySyncQueuesOnePass() = runTest {
        assertEquals(ProcessingActionResult.DONE, actions().retrySync())
        assertEquals(1, syncScheduler.scheduleNowCalls)
    }

    @Test
    fun removingAnOutboxRowLeavesTheTransactionLocal() = runTest {
        val transaction = testTransaction()
        database.transactionDao().insert(transaction)
        val outboxId = database.outboxDao().insert(
            OutboxEntity(
                entityType = OutboxEntityType.TRANSACTION,
                entityId = transaction.id,
                state = OutboxState.BLOCKED,
                createdAt = Instant.parse("2026-11-25T09:00:00Z"),
            ),
        )

        assertEquals(
            ProcessingActionResult.DONE,
            actions().removeFromSyncQueue(outboxId),
        )
        assertNull(database.outboxDao().findById(outboxId))
        assertNotNull(database.transactionDao().findById(transaction.id))
    }
}

private class ActionWorkScheduler : SmsWorkScheduler {
    val enqueued = mutableListOf<Long>()

    override fun enqueue(rawSmsId: Long) {
        enqueued += rawSmsId
    }
}

private class ActionSyncScheduler : SyncScheduler {
    var scheduleNowCalls: Int = 0

    override suspend fun scheduleNow() {
        scheduleNowCalls += 1
    }

    override fun ensurePeriodic() = Unit

    override fun cancelAll() = Unit
}
