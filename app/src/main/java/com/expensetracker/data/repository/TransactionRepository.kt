package com.expensetracker.data.repository

import androidx.room.withTransaction
import com.expensetracker.data.local.ExpensesDatabase
import com.expensetracker.data.local.MerchantDao
import com.expensetracker.data.local.MerchantEntity
import com.expensetracker.data.local.OutboxDao
import com.expensetracker.data.local.OutboxEntity
import com.expensetracker.data.local.RawSmsDao
import com.expensetracker.data.local.SeedData
import com.expensetracker.data.local.TransactionDao
import com.expensetracker.data.local.toDomain
import com.expensetracker.data.local.toDraft
import com.expensetracker.data.local.toEntity
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.ManualTransaction
import com.expensetracker.domain.model.OutboxEntityType
import com.expensetracker.domain.model.OutboxItem
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ProfileFilter
import com.expensetracker.domain.model.RawSmsDraft
import com.expensetracker.domain.model.Transaction
import com.expensetracker.domain.model.TransactionDraft
import com.expensetracker.domain.model.TransactionEdit
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.model.TransactionSort
import com.expensetracker.domain.parse.MerchantKey
import com.expensetracker.domain.parse.SmsNormalizer
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Says where a row's category came from, which decides merchant precedence.
 *
 * [AUTOMATIC] is a parser-produced row: a known merchant's saved category wins
 * over the parser guess. [EXPLICIT] is a row the user authored or corrected:
 * the user's category wins for this row and the merchant mapping is never
 * rewritten.
 */
enum class MerchantCategoryMode {
    AUTOMATIC,
    EXPLICIT,
}

/**
 * Storage entry point for the ingestion pipeline.
 *
 * The raw SMS, canonical transaction, its merchant mapping, and the outbox row
 * are written in a single SQLite transaction. A duplicate SMS fingerprint is
 * detected inside that same transaction and reported without writing a
 * transaction or outbox row.
 *
 * Merchant rows are local-only: transactions keep the raw merchant text for
 * sync, while `merchantId` and the merchant's alias/category never enter the
 * sync payload.
 */
class TransactionRepository(
    private val database: ExpensesDatabase,
    private val rawSmsDao: RawSmsDao,
    private val transactionDao: TransactionDao,
    private val outboxDao: OutboxDao,
    private val merchantDao: MerchantDao = database.merchantDao(),
) : SetupStatusStore, TransactionFeedStore, TransactionEditor {

    suspend fun persist(
        rawSms: RawSmsDraft,
        transaction: TransactionDraft,
        now: Instant = Instant.now(),
    ): PersistResult = database.withTransaction {
        val rawSmsId = rawSmsDao.insert(rawSms.toEntity())
        if (rawSmsId == -1L) {
            return@withTransaction PersistResult.DuplicateRawSms
        }

        transactionDao.insert(
            transaction.withMerchant(MerchantCategoryMode.AUTOMATIC, now).toEntity(rawSmsId),
        )
        outboxDao.insert(
            OutboxEntity(
                entityType = OutboxEntityType.TRANSACTION,
                entityId = transaction.id.toString(),
                state = OutboxState.PENDING,
                attemptCount = 0,
                lastError = null,
                nextAttemptAt = null,
                createdAt = now,
            ),
        )
        PersistResult.Inserted(rawSmsId = rawSmsId, transactionId = transaction.id)
    }

    /**
     * Raw-first insert. Returns the new row id, or the id of the existing row
     * when the fingerprint was already stored. Keeping the lookup and the
     * insert in one transaction closes the race between two broadcasts.
     */
    suspend fun insertRawSms(rawSms: RawSmsDraft): RawSmsInsertResult = database.withTransaction {
        val insertedId = rawSmsDao.insert(rawSms.toEntity())
        if (insertedId != -1L) return@withTransaction RawSmsInsertResult.Inserted(insertedId)

        val existing = rawSmsDao.findByFingerprint(rawSms.fingerprint)
        checkNotNull(existing) {
            "Raw SMS fingerprint conflict without an existing row"
        }
        RawSmsInsertResult.Existing(existing.id)
    }

    /**
     * Atomically writes a transaction and its PENDING outbox row against an
     * already stored raw SMS row. The raw row is never inserted again, and a
     * transaction that already exists for the row is reported without writing.
     */
    suspend fun persistTransactionForRaw(
        rawSmsId: Long,
        transaction: TransactionDraft,
        now: Instant = Instant.now(),
        categoryMode: MerchantCategoryMode = MerchantCategoryMode.AUTOMATIC,
    ): RawTransactionPersistResult = database.withTransaction {
        if (rawSmsDao.findById(rawSmsId) == null) {
            return@withTransaction RawTransactionPersistResult.RawSmsMissing
        }

        transactionDao.findByRawSmsId(rawSmsId)?.let { existing ->
            return@withTransaction RawTransactionPersistResult.AlreadyExists(
                UUID.fromString(existing.id),
            )
        }

        transactionDao.insert(
            transaction.withMerchant(categoryMode, now).toEntity(rawSmsId),
        )
        outboxDao.insert(
            OutboxEntity(
                entityType = OutboxEntityType.TRANSACTION,
                entityId = transaction.id.toString(),
                state = OutboxState.PENDING,
                attemptCount = 0,
                lastError = null,
                nextAttemptAt = null,
                createdAt = now,
            ),
        )
        RawTransactionPersistResult.Inserted(transaction.id)
    }

    suspend fun findTransaction(id: UUID): Transaction? =
        transactionDao.findById(id.toString())?.toDomain()

    suspend fun findTransactionForRawSms(rawSmsId: Long): Transaction? =
        transactionDao.findByRawSmsId(rawSmsId)?.toDomain()

    suspend fun findRawSms(rawSmsId: Long): RawSmsDraft? =
        rawSmsDao.findById(rawSmsId)?.toDraft()

    suspend fun findRawSmsByFingerprint(fingerprint: String): RawSmsDraft? =
        rawSmsDao.findByFingerprint(fingerprint)?.toDraft()

    suspend fun pendingOutbox(
        now: Instant,
        limit: Int,
        entityType: OutboxEntityType = OutboxEntityType.TRANSACTION,
    ): List<OutboxItem> =
        outboxDao.pending(now = now, limit = limit, entityType = entityType)
            .map { it.toDomain() }

    suspend fun findOutbox(transactionId: UUID): OutboxItem? =
        outboxDao.findByEntity(OutboxEntityType.TRANSACTION, transactionId.toString())
            ?.toDomain()

    suspend fun markSynced(transactionId: UUID): Boolean =
        outboxDao.markSynced(OutboxEntityType.TRANSACTION, transactionId.toString()) > 0

    /**
     * Marks a transaction SYNCED and records the server-assigned id in one
     * database transaction. The outbox state is authoritative: if the outbox
     * row is gone, nothing is reported as synced.
     */
    suspend fun markSynced(
        transactionId: UUID,
        serverId: String?,
        now: Instant,
    ): Boolean = database.withTransaction {
        if (serverId != null) {
            transactionDao.updateServerId(transactionId.toString(), serverId, now)
        }
        outboxDao.markSynced(OutboxEntityType.TRANSACTION, transactionId.toString()) > 0
    }

    suspend fun markBlocked(transactionId: UUID, error: String?): Boolean =
        outboxDao.markBlocked(OutboxEntityType.TRANSACTION, transactionId.toString(), error) > 0

    suspend fun markRetry(
        transactionId: UUID,
        error: String?,
        nextAttemptAt: Instant?,
    ): Boolean = outboxDao.markRetry(
        OutboxEntityType.TRANSACTION,
        transactionId.toString(),
        error,
        nextAttemptAt,
    ) > 0

    suspend fun transactionCount(): Int = transactionDao.count()

    suspend fun rawSmsCount(): Int = rawSmsDao.count()

    suspend fun outboxCount(state: OutboxState): Int = outboxDao.countByState(state)

    override suspend fun setupCounts(): SetupCounts = SetupCounts(
        transactions = transactionDao.count(),
        rawSms = rawSmsDao.count(),
        pending = outboxDao.countByState(OutboxState.PENDING),
        synced = outboxDao.countByState(OutboxState.SYNCED),
        blocked = outboxDao.countByState(OutboxState.BLOCKED),
    )

    /**
     * Room invalidates this query whenever a transaction, its raw SMS sender,
     * or its outbox state changes, so parse and sync status stay live.
     */
    override fun observeTransactions(
        filter: TransactionFilter,
        limit: Int,
    ): Flow<List<TransactionListItem>> {
        require(limit > 0) { "limit must be positive" }
        val profileScope = filter.profileScope()
        return transactionDao.observePage(
            profileId = profileScope.profileId,
            unassignedProfileOnly = profileScope.unassignedOnly,
            categoryId = filter.categoryId,
            merchantId = filter.merchantId,
            minAmountMinor = filter.minAmountMinor,
            maxAmountMinor = filter.maxAmountMinor,
            syncState = filter.syncState,
            fromInstant = filter.fromInstant(),
            toExclusiveInstant = filter.toExclusiveInstant(),
            sort = filter.sort.sqlCode(),
            limit = limit,
        ).map { rows -> rows.map { it.toDomain() } }
    }

    override fun observeTransactionCount(filter: TransactionFilter): Flow<Int> {
        val profileScope = filter.profileScope()
        return transactionDao.observeFilteredCount(
            profileId = profileScope.profileId,
            unassignedProfileOnly = profileScope.unassignedOnly,
            categoryId = filter.categoryId,
            merchantId = filter.merchantId,
            minAmountMinor = filter.minAmountMinor,
            maxAmountMinor = filter.maxAmountMinor,
            syncState = filter.syncState,
            fromInstant = filter.fromInstant(),
            toExclusiveInstant = filter.toExclusiveInstant(),
        )
    }

    /**
     * Creates one manual transaction and its PENDING outbox row in a single
     * database transaction. The row has no raw SMS, no bank, origin MANUAL, and
     * full confidence because a human supplied it.
     */
    override suspend fun createManualTransaction(
        manual: ManualTransaction,
        now: Instant,
    ): Transaction = database.withTransaction {
        val draft = manual.toDraft(now)
        val entity = draft.withMerchant(MerchantCategoryMode.EXPLICIT, now).toEntity()
        transactionDao.insert(entity)
        outboxDao.insert(
            OutboxEntity(
                entityType = OutboxEntityType.TRANSACTION,
                entityId = draft.id.toString(),
                state = OutboxState.PENDING,
                attemptCount = 0,
                lastError = null,
                nextAttemptAt = null,
                createdAt = now,
            ),
        )
        entity.toDomain()
    }

    /**
     * Applies a user correction and re-queues the outbox row in one database
     * transaction. A row whose outbox entry was lost gets a fresh PENDING row,
     * so the correction is never stranded locally.
     */
    override suspend fun updateTransaction(
        id: UUID,
        edit: TransactionEdit,
        now: Instant,
    ): Boolean = database.withTransaction {
        val existing = transactionDao.findById(id.toString())
            ?: return@withTransaction false
        val updated = edit.applyTo(existing.toDomain(), now)
            .withMerchant(MerchantCategoryMode.EXPLICIT, now)
        if (transactionDao.update(updated.toEntity()) <= 0) {
            return@withTransaction false
        }
        if (outboxDao.requeue(OutboxEntityType.TRANSACTION, id.toString()) == 0) {
            outboxDao.insert(
                OutboxEntity(
                    entityType = OutboxEntityType.TRANSACTION,
                    entityId = id.toString(),
                    state = OutboxState.PENDING,
                    attemptCount = 0,
                    lastError = null,
                    nextAttemptAt = null,
                    createdAt = now,
                ),
            )
        }
        true
    }

    /**
     * Resolves the row's merchant mapping inside the enclosing database
     * transaction. Identity is [SmsNormalizer.normalizeMerchant], so spelling
     * and whitespace variants dedupe onto one row.
     *
     * A new merchant is seeded with the row category (or `category-other`) and
     * gets a stable id; an existing merchant is reused untouched. Under
     * [MerchantCategoryMode.AUTOMATIC] the merchant's saved category replaces
     * the parser guess on the row; under [MerchantCategoryMode.EXPLICIT] the
     * user's category stays on the row and the mapping is never rewritten.
     */
    private suspend fun TransactionDraft.withMerchant(
        mode: MerchantCategoryMode,
        now: Instant,
    ): TransactionDraft {
        val resolution = resolveMerchant(
            merchant = merchant,
            categoryId = categoryId,
            mode = mode,
            now = now,
        )
        return copy(
            merchant = resolution.merchantName,
            merchantNormalized = resolution.normalizedName,
            merchantId = resolution.merchantId,
            categoryId = resolution.categoryId,
        )
    }

    private suspend fun Transaction.withMerchant(
        mode: MerchantCategoryMode,
        now: Instant,
    ): Transaction {
        val resolution = resolveMerchant(
            merchant = merchant,
            categoryId = categoryId,
            mode = mode,
            now = now,
        )
        return copy(
            merchant = resolution.merchantName,
            merchantNormalized = resolution.normalizedName,
            merchantId = resolution.merchantId,
            categoryId = resolution.categoryId,
        )
    }

    private suspend fun resolveMerchant(
        merchant: String?,
        categoryId: String?,
        mode: MerchantCategoryMode,
        now: Instant,
    ): MerchantResolution {
        val merchantName = merchant
            ?.let(SmsNormalizer::collapseWhitespace)
            ?.takeIf { it.isNotEmpty() }
            ?: return MerchantResolution(null, null, null, categoryId)
        val normalizedName = SmsNormalizer.normalizeMerchant(merchantName)

        val merchantKey = MerchantKey.of(normalizedName)
        val existing = merchantDao.findActiveByNormalizedName(normalizedName)
            ?: merchantDao.findActiveByMerchantKey(merchantKey)
        if (existing != null) {
            return MerchantResolution(
                merchantName = merchantName,
                normalizedName = normalizedName,
                merchantId = existing.id,
                categoryId = if (mode == MerchantCategoryMode.AUTOMATIC) {
                    existing.categoryId
                } else {
                    categoryId
                },
            )
        }

        val seedCategoryId = categoryId ?: SeedData.categoryId(Category.OTHER)
        merchantDao.insertIgnore(
            MerchantEntity(
                id = SeedData.merchantId(normalizedName),
                name = merchantName,
                normalizedName = normalizedName,
                alias = null,
                categoryId = seedCategoryId,
                createdAt = now,
                updatedAt = now,
                merchantKey = merchantKey,
            ),
        )
        // A concurrent/conflicting insert resolves to the stored row. It is
        // read back so the transaction always links a real merchant id.
        val created = merchantDao.findActiveByNormalizedName(normalizedName)
        return MerchantResolution(
            merchantName = merchantName,
            normalizedName = normalizedName,
            merchantId = created?.id,
            categoryId = if (mode == MerchantCategoryMode.AUTOMATIC) {
                created?.categoryId ?: seedCategoryId
            } else {
                categoryId
            },
        )
    }

    private data class MerchantResolution(
        val merchantName: String?,
        val normalizedName: String?,
        val merchantId: String?,
        val categoryId: String?,
    )

    private fun TransactionFilter.fromInstant(): Instant? =
        effectiveFrom?.atStartOfDay(TransactionFilter.BANK_LOCAL_ZONE)?.toInstant()

    private fun TransactionFilter.toExclusiveInstant(): Instant? =
        effectiveToInclusive?.plusDays(1)?.atStartOfDay(TransactionFilter.BANK_LOCAL_ZONE)?.toInstant()

    /**
     * The DAO binds the order as an explicit integer code so one ORDER BY can
     * carry all five branches. The mapping stays here, next to the query, and
     * never depends on enum ordinals.
     */
    private fun TransactionSort.sqlCode(): Int = when (this) {
        TransactionSort.NEWEST -> 0
        TransactionSort.OLDEST -> 1
        TransactionSort.AMOUNT_DESC -> 2
        TransactionSort.AMOUNT_ASC -> 3
        TransactionSort.MERCHANT_ASC -> 4
    }

    /**
     * Translates the profile selection into the two SQL arguments the DAO
     * takes. Unassigned cannot be expressed as a nullable equality, so it is
     * its own flag.
     */
    private fun TransactionFilter.profileScope(): ProfileScope = when (val selection = profile) {
        ProfileFilter.All -> ProfileScope(profileId = null, unassignedOnly = false)
        ProfileFilter.Unassigned -> ProfileScope(profileId = null, unassignedOnly = true)
        is ProfileFilter.Selected -> ProfileScope(
            profileId = selection.profileId,
            unassignedOnly = false,
        )
    }

    private data class ProfileScope(val profileId: String?, val unassignedOnly: Boolean)

    /**
     * Room invalidates this query whenever raw SMS, transactions, or outbox
     * rows change, so the setup screen reflects ingestion and sync without an
     * explicit refresh while it is open.
     */
    override fun observeCounts(): Flow<SetupCounts> = combine(
        transactionDao.observeCount(),
        rawSmsDao.observeCount(),
        outboxDao.observeCountByState(OutboxState.PENDING),
        outboxDao.observeCountByState(OutboxState.SYNCED),
        outboxDao.observeCountByState(OutboxState.BLOCKED),
    ) { transactions, rawSms, pending, synced, blocked ->
        SetupCounts(
            transactions = transactions,
            rawSms = rawSms,
            pending = pending,
            synced = synced,
            blocked = blocked,
        )
    }

    companion object {
        const val DEFAULT_BATCH_SIZE: Int = 50
    }
}
