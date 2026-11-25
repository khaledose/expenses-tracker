package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.OutboxEntity
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.OutboxItem
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionDraft
import java.time.Instant
import java.util.UUID

/**
 * Storage entry point for the ingestion pipeline.
 *
 * The raw SMS, canonical transaction, and outbox row are written in a single
 * SQLite transaction. A duplicate SMS fingerprint is detected inside that same
 * transaction and reported without writing a transaction or outbox row.
 */
class TransactionRepository(
    private val database: ExpensesDatabase,
    private val rawSmsDao: RawSmsDao,
    private val transactionDao: TransactionDao,
    private val outboxDao: OutboxDao,
) {

    suspend fun persist(
        rawSms: RawSmsDraft,
        transaction: TransactionDraft,
        now: Instant = Instant.now(),
    ): PersistResult = database.withTransaction {
        val rawSmsId = rawSmsDao.insert(rawSms.toEntity())
        if (rawSmsId == -1L) {
            return@withTransaction PersistResult.DuplicateRawSms
        }

        transactionDao.insert(transaction.toEntity(rawSmsId))
        outboxDao.insert(
            OutboxEntity(
                transactionId = transaction.id.toString(),
                state = OutboxState.PENDING,
                attemptCount = 0,
                lastError = null,
                nextAttemptAt = null,
                createdAt = now,
            ),
        )
        PersistResult.Inserted(rawSmsId = rawSmsId, transactionId = transaction.id)
    }

    suspend fun findTransaction(id: UUID): Transaction? =
        transactionDao.findById(id.toString())?.toDomain()

    suspend fun findTransactionForRawSms(rawSmsId: Long): Transaction? =
        transactionDao.findByRawSmsId(rawSmsId)?.toDomain()

    suspend fun pendingOutbox(now: Instant = Instant.now(), limit: Int = DEFAULT_BATCH_SIZE): List<OutboxItem> =
        outboxDao.pending(now = now, limit = limit).map { it.toDomain() }

    suspend fun findOutbox(transactionId: UUID): OutboxItem? =
        outboxDao.findByTransactionId(transactionId.toString())?.toDomain()

    suspend fun markSynced(transactionId: UUID): Boolean =
        outboxDao.markSynced(transactionId.toString()) > 0

    suspend fun markBlocked(transactionId: UUID, error: String?): Boolean =
        outboxDao.markBlocked(transactionId.toString(), error) > 0

    suspend fun markRetry(
        transactionId: UUID,
        error: String?,
        nextAttemptAt: Instant?,
    ): Boolean = outboxDao.markRetry(transactionId.toString(), error, nextAttemptAt) > 0

    suspend fun transactionCount(): Int = transactionDao.count()

    suspend fun rawSmsCount(): Int = rawSmsDao.count()

    suspend fun outboxCount(state: OutboxState): Int = outboxDao.countByState(state)

    companion object {
        const val DEFAULT_BATCH_SIZE: Int = 50
    }
}
