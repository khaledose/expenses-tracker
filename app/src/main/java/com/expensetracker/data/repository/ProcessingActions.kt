package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.sync.SyncScheduler
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.ingest.SmsWorkScheduler
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of one Sync status detail action. */
enum class ProcessingActionResult {
    DONE,
    MISSING,
}

/**
 * Write actions owned by the Sync status detail. Kept behind an interface so
 * the ViewModel can be tested without Room, WorkManager, or a network.
 *
 * Deleting a received message keeps its parsed transaction: the transaction's
 * foreign key is SET NULL, so only the message copy and any review item go.
 */
interface ProcessingActions {

    suspend fun deleteMessage(rawSmsId: Long): ProcessingActionResult

    /** Deletes the local transaction and its outbox row together. */
    suspend fun deleteTransaction(transactionId: String): ProcessingActionResult

    /** Re-enqueues the SMS parsing worker for an already-received message. */
    suspend fun reprocessMessage(rawSmsId: Long): ProcessingActionResult

    /** Queues an immediate sync run; pending rows keep their own retry state. */
    suspend fun retrySync(): ProcessingActionResult

    /** Drops one outbox row without touching the local transaction. */
    suspend fun removeFromSyncQueue(outboxId: Long): ProcessingActionResult
}

@Singleton
class RoomProcessingActions @Inject constructor(
    private val database: ExpensesDatabase,
    private val rawSmsDao: RawSmsDao,
    private val transactionDao: TransactionDao,
    private val outboxDao: OutboxDao,
    private val smsWorkScheduler: SmsWorkScheduler,
    private val syncScheduler: SyncScheduler,
) : ProcessingActions {

    override suspend fun deleteMessage(rawSmsId: Long): ProcessingActionResult =
        if (rawSmsDao.deleteById(rawSmsId) > 0) {
            ProcessingActionResult.DONE
        } else {
            ProcessingActionResult.MISSING
        }

    override suspend fun deleteTransaction(transactionId: String): ProcessingActionResult =
        database.withTransaction {
            outboxDao.deleteByEntity(OutboxEntityType.TRANSACTION, transactionId)
            val removed = transactionDao.deleteById(transactionId) > 0
            if (removed) ProcessingActionResult.DONE else ProcessingActionResult.MISSING
        }

    override suspend fun reprocessMessage(rawSmsId: Long): ProcessingActionResult {
        if (rawSmsDao.findById(rawSmsId) == null) return ProcessingActionResult.MISSING
        smsWorkScheduler.enqueue(rawSmsId)
        return ProcessingActionResult.DONE
    }

    override suspend fun retrySync(): ProcessingActionResult {
        syncScheduler.scheduleNow()
        return ProcessingActionResult.DONE
    }

    override suspend fun removeFromSyncQueue(outboxId: Long): ProcessingActionResult =
        if (outboxDao.deleteById(outboxId) > 0) {
            ProcessingActionResult.DONE
        } else {
            ProcessingActionResult.MISSING
        }
}
