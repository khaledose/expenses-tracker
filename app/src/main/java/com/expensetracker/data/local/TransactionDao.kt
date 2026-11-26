package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * Read model for the transactions page. The transaction columns stay embedded
 * so this query needs no schema change; the joined columns are aliased to
 * names that do not collide with [TransactionEntity].
 */
data class TransactionWithSyncRow(
    @Embedded val transaction: TransactionEntity,
    val sender: String?,
    val syncState: OutboxState?,
    val syncAttemptCount: Int?,
    val syncLastError: String?,
    val syncNextAttemptAt: Instant?,
    /** Joined display names; null profileId means Unassigned. */
    val profileName: String? = null,
    val categoryName: String? = null,
    /** Local merchant mapping (never synced); alias wins for display. */
    val merchantName: String? = null,
    val merchantAlias: String? = null,
)

/** Transactions currently assigned to one category, for the category list. */
data class CategoryUsageRow(
    val categoryId: String,
    val count: Int,
)

/** Transactions currently attached to one merchant, for the Merchants list. */
data class MerchantUsageRow(
    val merchantId: String,
    val count: Int,
)

/**
 * Live transaction count for one wallet, for the Profiles list. Unassigned
 * rows have no profileId and are excluded. Nothing here is user-authored text.
 */
data class ProfileUsageRow(
    val profileId: String,
    val count: Int,
)

/**
 * Processing-status projection. Excludes notes and raw SMS links; only the
 * parsed merchant, time, parse state, and sync state are safe to list.
 */
data class TransactionStatusRow(
    val id: String,
    val merchant: String?,
    val occurredAt: Instant,
    val parseStatus: ParseStatus,
    val syncState: OutboxState?,
)

/**
 * Budget spend aggregate for one category and one period window.
 *
 * [debitMinor] is the D8 spend figure (debits only, transfers and cash
 * withdrawals excluded by name); [creditMinor] is income in the same category,
 * shown separately because credits never reduce spend.
 */
data class BudgetSpendRow(
    val debitMinor: Long,
    val creditMinor: Long,
)

@Dao
interface TransactionDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TransactionEntity)

    /** Used by the manual-edit path; all non-editable columns are preserved. */
    @Update
    suspend fun update(entity: TransactionEntity): Int

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun findById(id: String): TransactionEntity?

    @Query("UPDATE transactions SET serverId = :serverId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateServerId(id: String, serverId: String, updatedAt: Instant): Int

    @Query("SELECT * FROM transactions WHERE rawSmsId = :rawSmsId ORDER BY createdAt DESC LIMIT 1")
    suspend fun findByRawSmsId(rawSmsId: Long): TransactionEntity?

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM transactions")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM transactions WHERE parseStatus = :parseStatus")
    suspend fun countByParseStatus(parseStatus: ParseStatus): Int

    /**
     * Newest parsed transactions with their sync state, for the Processing &
     * sync status list. Deliberately omits notes and all raw SMS columns.
     */
    @Query(
        """
        SELECT t.id AS id,
               t.merchant AS merchant,
               t.occurredAt AS occurredAt,
               t.parseStatus AS parseStatus,
               o.state AS syncState
        FROM transactions t
        LEFT JOIN outbox o
               ON o.entityType = 'TRANSACTION' AND o.entityId = t.id
        ORDER BY t.occurredAt DESC, t.createdAt DESC, t.id DESC
        LIMIT :limit
        """,
    )
    fun observeStatusRows(limit: Int): Flow<List<TransactionStatusRow>>

    /**
     * One page of the filtered feed, newest first. LEFT JOINs keep a
     * transaction visible if its raw row was purged, its profile was deleted,
     * or its outbox row is unexpectedly missing; the profile and category
     * names are joined here so the feed never needs an N+1 lookup.
     *
     * Null filter arguments mean "no constraint". [unassignedProfileOnly]
     * narrows to rows whose profile is null, which is why the profile clause
     * is a disjunction rather than a plain nullable equality.
     *
     * Pages are expressed as a growing LIMIT rather than OFFSET so the first
     * page stays cheap on a large history; [androidx.room.Query] ordering is
     * stable because the client UUID breaks ties. All filters are indexed
     * columns and the range uses the existing `occurredAt` index.
     */
    @Query(
        """
        SELECT t.*,
               r.sender AS sender,
               o.state AS syncState,
               o.attemptCount AS syncAttemptCount,
               o.lastError AS syncLastError,
               o.nextAttemptAt AS syncNextAttemptAt,
               p.name AS profileName,
               c.name AS categoryName,
               m.name AS merchantName,
               m.alias AS merchantAlias
        FROM transactions t
        LEFT JOIN raw_sms r ON r.id = t.rawSmsId
        LEFT JOIN outbox o ON o.entityType = 'TRANSACTION' AND o.entityId = t.id
        LEFT JOIN profiles p ON p.id = t.profileId
        LEFT JOIN categories c ON c.id = t.categoryId
        LEFT JOIN merchants m ON m.id = t.merchantId
        WHERE (:bankId IS NULL OR t.bankId = :bankId)
          AND (:categoryId IS NULL OR t.categoryId = :categoryId)
          AND (
                (:unassignedProfileOnly = 0 AND (:profileId IS NULL OR t.profileId = :profileId))
                OR (:unassignedProfileOnly = 1 AND t.profileId IS NULL)
              )
          AND (:fromInstant IS NULL OR t.occurredAt >= :fromInstant)
          AND (:toExclusiveInstant IS NULL OR t.occurredAt < :toExclusiveInstant)
        ORDER BY t.occurredAt DESC, t.createdAt DESC, t.id DESC
        LIMIT :limit
        """,
    )
    fun observePage(
        bankId: String?,
        profileId: String?,
        unassignedProfileOnly: Boolean,
        categoryId: String?,
        fromInstant: Instant?,
        toExclusiveInstant: Instant?,
        limit: Int,
    ): Flow<List<TransactionWithSyncRow>>

    /** Total rows matching the same filter, used for "Showing X of Y". */
    @Query(
        """
        SELECT COUNT(*) FROM transactions t
        WHERE (:bankId IS NULL OR t.bankId = :bankId)
          AND (:categoryId IS NULL OR t.categoryId = :categoryId)
          AND (
                (:unassignedProfileOnly = 0 AND (:profileId IS NULL OR t.profileId = :profileId))
                OR (:unassignedProfileOnly = 1 AND t.profileId IS NULL)
              )
          AND (:fromInstant IS NULL OR t.occurredAt >= :fromInstant)
          AND (:toExclusiveInstant IS NULL OR t.occurredAt < :toExclusiveInstant)
        """,
    )
    fun observeFilteredCount(
        bankId: String?,
        profileId: String?,
        unassignedProfileOnly: Boolean,
        categoryId: String?,
        fromInstant: Instant?,
        toExclusiveInstant: Instant?,
    ): Flow<Int>

    /** Banks that actually have rows, so the filter never offers an empty option. */
    @Query("SELECT DISTINCT bankId FROM transactions WHERE bankId IS NOT NULL ORDER BY bankId ASC")
    fun observeBankIds(): Flow<List<String>>

    /**
     * Changes whenever a transaction is inserted or corrected. Budget progress
     * observes this so a new or edited debit moves the bar without polling.
     */
    @Query("SELECT MAX(updatedAt) FROM transactions")
    fun observeLastUpdatedAt(): Flow<Instant?>

    /**
     * D8 spend window: `[fromInstant, toExclusiveInstant)` in bank-local time,
     * debit-only, for one category. Transfers and cash withdrawals are excluded
     * because cash is counted when it is spent. Enum names are passed as bind
     * arguments so the exclusion follows [com.expensetracker.domain.model.Category]
     * rather than a copy of the names in SQL.
     */
    @Query(
        """
        SELECT
            COALESCE(SUM(CASE
                WHEN direction = 'DEBIT'
                 AND category NOT IN (:excludedCategory, :excludedCategoryTwo)
                THEN amountMinor ELSE 0 END), 0) AS debitMinor,
            COALESCE(SUM(CASE
                WHEN direction = 'CREDIT'
                THEN amountMinor ELSE 0 END), 0) AS creditMinor
        FROM transactions
        WHERE categoryId = :categoryId
          AND occurredAt >= :fromInstant
          AND occurredAt < :toExclusiveInstant
        """,
    )
    suspend fun budgetSpend(
        categoryId: String,
        fromInstant: Instant,
        toExclusiveInstant: Instant,
        excludedCategory: String,
        excludedCategoryTwo: String,
    ): BudgetSpendRow

    /** Transaction ids currently assigned to a profile; used for tombstone re-queue. */
    @Query("SELECT id FROM transactions WHERE profileId = :profileId")
    suspend fun idsForProfile(profileId: String): List<String>

    /** Transaction ids currently assigned to a category; used for reassign re-queue. */
    @Query("SELECT id FROM transactions WHERE categoryId = :categoryId")
    suspend fun idsForCategory(categoryId: String): List<String>

    /** Rows with no profile, shown as the Unassigned summary on Profiles. */
    @Query("SELECT COUNT(*) FROM transactions WHERE profileId IS NULL")
    fun observeUnassignedProfileCount(): Flow<Int>

    /**
     * Category removal: re-parent every transaction in one statement. The
     * parser `category` enum column is deliberately untouched; it remains the
     * parser/LLM vocabulary and never depended on the user-facing row.
     */
    @Query(
        "UPDATE transactions SET categoryId = :destinationId, updatedAt = :updatedAt " +
            "WHERE categoryId = :categoryId",
    )
    suspend fun reassignCategory(
        categoryId: String,
        destinationId: String,
        updatedAt: Instant,
    ): Int

    /** Usage count per category for the Categories list. */
    @Query(
        "SELECT categoryId, COUNT(*) AS count FROM transactions " +
            "WHERE categoryId IS NOT NULL GROUP BY categoryId",
    )
    fun observeCategoryUsage(): Flow<List<CategoryUsageRow>>

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId = :categoryId")
    suspend fun countForCategory(categoryId: String): Int

    /**
     * Usage count per merchant for the Merchants list. Counts only the local
     * `merchantId` link, so the projection never touches a merchant name or an
     * SMS body.
     */
    @Query(
        "SELECT merchantId, COUNT(*) AS count FROM transactions " +
            "WHERE merchantId IS NOT NULL GROUP BY merchantId",
    )
    fun observeMerchantUsage(): Flow<List<MerchantUsageRow>>

    /**
     * Usage count per wallet for the Profiles list. Groups by `profileId` and
     * ignores Unassigned (`profileId IS NULL`) rows; wallets with no rows do
     * not appear, so callers treat a missing id as zero.
     */
    @Query(
        "SELECT profileId, COUNT(*) AS count FROM transactions " +
            "WHERE profileId IS NOT NULL GROUP BY profileId",
    )
    fun observeProfileUsage(): Flow<List<ProfileUsageRow>>

    /**
     * Safety check used by delete/reassign tests and validation: no transaction
     * may point at a category that is missing or tombstoned.
     */
    @Query(
        "SELECT COUNT(*) FROM transactions WHERE categoryId IS NOT NULL " +
            "AND categoryId NOT IN " +
            "(SELECT id FROM categories WHERE deletedAt IS NULL)",
    )
    suspend fun countOrphanCategoryReferences(): Int
}
