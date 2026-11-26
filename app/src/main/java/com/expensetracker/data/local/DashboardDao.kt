package com.expensetracker.data.local

import androidx.room.Dao
import androidx.room.Query
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** D8 totals for one currency/platform slice. */
data class DashboardTotalsRow(
    val debitMinor: Long,
    val debitCount: Int,
    val creditMinor: Long,
)

/**
 * One category's D8 spend. The category columns are null when the transaction
 * has no category row; the dashboard domain supplies a safe fallback name.
 */
data class DashboardCategoryRow(
    val categoryId: String?,
    val categoryName: String?,
    val categoryIcon: String?,
    val categoryColor: String?,
    val spendMinor: Long,
    val transactionCount: Int,
)

/** One Cairo day of D8 debit spend; grouped by the stored `occurredOn`. */
data class DashboardDaySpendRow(
    val day: LocalDate,
    val spendMinor: Long,
    val transactionCount: Int,
)

/** Earliest/latest `occurredOn` for the selected currency and profile slice. */
data class DashboardBoundsRow(
    val earliestDay: LocalDate?,
    val latestDay: LocalDate?,
)

/**
 * Read-only dashboard queries. No schema change: every column used here already
 * exists, and no SMS body/sender text is selected.
 *
 * All five read queries share the same profile predicate:
 * `unassignedOnly = 1` narrows to `profileId IS NULL`; otherwise a null
 * `profileId` means "all profiles". Windows are half-open instants already
 * converted from Africa/Cairo by the repository. D8 exclusions are passed as
 * enum names so the definition follows `Category`, not a copy in SQL.
 */
@Dao
interface DashboardDao {

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE
                WHEN direction = 'DEBIT'
                 AND category NOT IN (:excludedCategory, :excludedCategoryTwo)
                THEN amountMinor ELSE 0 END), 0) AS debitMinor,
            COUNT(CASE
                WHEN direction = 'DEBIT'
                 AND category NOT IN (:excludedCategory, :excludedCategoryTwo)
                THEN 1 END) AS debitCount,
            COALESCE(SUM(CASE
                WHEN direction = 'CREDIT'
                THEN amountMinor ELSE 0 END), 0) AS creditMinor
        FROM transactions
        WHERE currency = :currency
          AND (:fromInstant IS NULL OR occurredAt >= :fromInstant)
          AND (:toExclusiveInstant IS NULL OR occurredAt < :toExclusiveInstant)
          AND (
                (:unassignedOnly = 0 AND (:profileId IS NULL OR profileId = :profileId))
                OR (:unassignedOnly = 1 AND profileId IS NULL)
              )
        """,
    )
    fun observeTotals(
        profileId: String?,
        unassignedOnly: Boolean,
        currency: String,
        fromInstant: Instant?,
        toExclusiveInstant: Instant?,
        excludedCategory: String,
        excludedCategoryTwo: String,
    ): Flow<DashboardTotalsRow>

    /**
     * Per-category D8 spend. Debits only, transfers and cash withdrawals
     * excluded, so the rows always sum to the total debit spend for the same
     * slice. `LEFT JOIN` keeps an uncategorised row visible with a null name.
     */
    @Query(
        """
        SELECT
            t.categoryId AS categoryId,
            c.name AS categoryName,
            c.icon AS categoryIcon,
            c.color AS categoryColor,
            COALESCE(SUM(t.amountMinor), 0) AS spendMinor,
            COUNT(*) AS transactionCount
        FROM transactions t
        LEFT JOIN categories c ON c.id = t.categoryId
        WHERE t.direction = 'DEBIT'
          AND t.category NOT IN (:excludedCategory, :excludedCategoryTwo)
          AND t.currency = :currency
          AND (:fromInstant IS NULL OR t.occurredAt >= :fromInstant)
          AND (:toExclusiveInstant IS NULL OR t.occurredAt < :toExclusiveInstant)
          AND (
                (:unassignedOnly = 0 AND (:profileId IS NULL OR t.profileId = :profileId))
                OR (:unassignedOnly = 1 AND t.profileId IS NULL)
              )
        GROUP BY t.categoryId
        ORDER BY spendMinor DESC, categoryName ASC, t.categoryId ASC
        """,
    )
    fun observeCategorySpend(
        profileId: String?,
        unassignedOnly: Boolean,
        currency: String,
        fromInstant: Instant?,
        toExclusiveInstant: Instant?,
        excludedCategory: String,
        excludedCategoryTwo: String,
    ): Flow<List<DashboardCategoryRow>>

    /**
     * Per-day D8 spend grouped by `occurredOn` rather than `occurredAt`, so a
     * Cairo day is exact even if a row was stored with an instant near
     * midnight. The date window still filters `occurredAt`.
     */
    @Query(
        """
        SELECT
            occurredOn AS day,
            COALESCE(SUM(amountMinor), 0) AS spendMinor,
            COUNT(*) AS transactionCount
        FROM transactions
        WHERE direction = 'DEBIT'
          AND category NOT IN (:excludedCategory, :excludedCategoryTwo)
          AND currency = :currency
          AND (:fromInstant IS NULL OR occurredAt >= :fromInstant)
          AND (:toExclusiveInstant IS NULL OR occurredAt < :toExclusiveInstant)
          AND (
                (:unassignedOnly = 0 AND (:profileId IS NULL OR profileId = :profileId))
                OR (:unassignedOnly = 1 AND profileId IS NULL)
              )
        GROUP BY occurredOn
        ORDER BY occurredOn ASC
        """,
    )
    fun observeDailySpend(
        profileId: String?,
        unassignedOnly: Boolean,
        currency: String,
        fromInstant: Instant?,
        toExclusiveInstant: Instant?,
        excludedCategory: String,
        excludedCategoryTwo: String,
    ): Flow<List<DashboardDaySpendRow>>

    /**
     * Currencies that actually have rows in the selected profile slice. The
     * date filter is deliberately not applied so the currency list does not
     * shrink while the user changes the period.
     */
    @Query(
        """
        SELECT DISTINCT currency FROM transactions
        WHERE (
                (:unassignedOnly = 0 AND (:profileId IS NULL OR profileId = :profileId))
                OR (:unassignedOnly = 1 AND profileId IS NULL)
              )
        ORDER BY currency ASC
        """,
    )
    fun observeCurrencies(
        profileId: String?,
        unassignedOnly: Boolean,
    ): Flow<List<String>>

    /**
     * All-time D8 spend span for the selected currency/profile. Used to label
     * and bucket an All-time or one-sided custom range. Credits and excluded
     * transfer/cash rows do not extend the spending axis.
     */
    @Query(
        """
        SELECT
            MIN(occurredOn) AS earliestDay,
            MAX(occurredOn) AS latestDay
        FROM transactions
        WHERE direction = 'DEBIT'
          AND category NOT IN (:excludedCategory, :excludedCategoryTwo)
          AND currency = :currency
          AND (
                (:unassignedOnly = 0 AND (:profileId IS NULL OR profileId = :profileId))
                OR (:unassignedOnly = 1 AND profileId IS NULL)
              )
        """,
    )
    fun observeDataBounds(
        profileId: String?,
        unassignedOnly: Boolean,
        currency: String,
        excludedCategory: String,
        excludedCategoryTwo: String,
    ): Flow<DashboardBoundsRow>
}
