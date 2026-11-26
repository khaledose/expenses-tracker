package com.expensetracker.notifications

import com.expensetracker.data.repository.BudgetRepository
import com.expensetracker.data.repository.BudgetSpendStore
import com.expensetracker.data.repository.CategoryRepository
import com.expensetracker.domain.budget.BudgetCalendar
import com.expensetracker.domain.budget.BudgetMath
import com.expensetracker.domain.budget.BudgetPeriods
import com.expensetracker.domain.budget.BudgetProgress
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.Transaction
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** What one budget alert evaluation decided. */
enum class BudgetAlertKind {
    NO_ACTIVE_PERIOD,
    BELOW_THRESHOLD,
    NEAR_LIMIT,
    EXCEEDED,
}

/**
 * Outcome of evaluating one budget. [fired] is true only when the coordinator
 * actually posted; a duplicate for the same budget + period + kind, a disabled
 * toggle, or denied notification permission leaves it false without an error.
 */
data class BudgetAlertOutcome(
    val kind: BudgetAlertKind,
    val periodKey: String? = null,
    val spentMinor: Long = 0L,
    val limitMinor: Long = 0L,
    val fired: Boolean = false,
)

/**
 * Computes D8 progress and asks [NotificationCoordinator] to post a near-limit
 * or exceeded alert. Exactly one of the two can be requested per evaluation
 * (exceed wins), and the coordinator owns per-period dedupe, toggles, permission,
 * and copy.
 *
 * Two entry points:
 * - [evaluateAll] is the automatic daily pass, bound into the T08 evaluator set.
 * - [evaluateTransaction] is the post-persistence hook. It is exposed and
 *   tested here; ingestion/editor call sites (T05/T06/T12/T18) can invoke it
 *   after a commit for immediate alerts. Until then the daily worker is the
 *   only wired trigger.
 */
@Singleton
class BudgetAlertEvaluator @Inject constructor(
    private val budgetRepository: BudgetRepository,
    private val categoryRepository: CategoryRepository,
    private val spendStore: BudgetSpendStore,
    private val coordinator: NotificationCoordinator,
) {

    /** Evaluates every stored budget; used by the daily notification worker. */
    suspend fun evaluateAll(today: LocalDate = BudgetCalendar.today()) {
        budgetRepository.listBudgets().forEach { budget -> evaluate(budget, today) }
    }

    /**
     * Evaluates one budget for the cycle containing [today]. A fixed budget
     * after its end has no active cycle and never alerts.
     */
    suspend fun evaluate(budget: Budget, today: LocalDate): BudgetAlertOutcome {
        val period = BudgetPeriods.periodFor(budget, today)
            ?: return BudgetAlertOutcome(kind = BudgetAlertKind.NO_ACTIVE_PERIOD)
        if (BudgetPeriods.isEnded(budget, today) || BudgetPeriods.isUpcoming(budget, today)) {
            return BudgetAlertOutcome(
                kind = BudgetAlertKind.NO_ACTIVE_PERIOD,
                periodKey = period.key,
            )
        }
        val category = categoryRepository.findById(budget.categoryId)
            ?: return BudgetAlertOutcome(
                kind = BudgetAlertKind.NO_ACTIVE_PERIOD,
                periodKey = period.key,
            )
        val spend = spendStore.spend(
            categoryId = budget.categoryId,
            fromInstant = period.startInstant,
            toExclusiveInstant = period.endExclusiveInstant,
        )
        val progress = BudgetMath.progress(
            budget = budget,
            today = today,
            spentMinor = spend.debitMinor,
            creditsMinor = spend.creditMinor,
        )
        return alert(progress, category.name)
    }

    /**
     * Post-persistence hook: a debit in a budgeted category can alert
     * immediately, evaluated on the transaction's own Cairo date rather than
     * "today" so a late-arriving message lands in the right cycle.
     *
     * Returns null for things that can never affect a budget: credits, the
     * transfer and cash-withdrawal categories, unresolved categories, and
     * categories without a budget.
     */
    suspend fun evaluateTransaction(transaction: Transaction): BudgetAlertOutcome? {
        if (transaction.direction != Direction.DEBIT) return null
        if (transaction.category == Category.TRANSFER ||
            transaction.category == Category.CASH_WITHDRAWAL
        ) {
            return null
        }
        val categoryId = transaction.categoryId ?: return null
        val budget = budgetRepository.findByCategory(categoryId) ?: return null
        return evaluate(budget, BudgetCalendar.dateOf(transaction.occurredAt))
    }

    private suspend fun alert(progress: BudgetProgress, categoryName: String): BudgetAlertOutcome {
        val period = progress.period
            ?: return BudgetAlertOutcome(kind = BudgetAlertKind.NO_ACTIVE_PERIOD)
        return when (progress.standing) {
            BudgetStanding.EXCEEDED -> {
                val fired = coordinator.notifyBudgetExceeded(
                    budgetId = progress.budget.id,
                    periodKey = period.key,
                    categoryName = categoryName,
                    spentMinor = progress.spentMinor,
                    limitMinor = progress.limitMinor,
                    currency = progress.budget.currency,
                )
                BudgetAlertOutcome(
                    kind = BudgetAlertKind.EXCEEDED,
                    periodKey = period.key,
                    spentMinor = progress.spentMinor,
                    limitMinor = progress.limitMinor,
                    fired = fired,
                )
            }

            BudgetStanding.NEAR_LIMIT -> {
                val fired = coordinator.notifyBudgetNearLimit(
                    budgetId = progress.budget.id,
                    periodKey = period.key,
                    categoryName = categoryName,
                    spentMinor = progress.spentMinor,
                    limitMinor = progress.limitMinor,
                    currency = progress.budget.currency,
                )
                BudgetAlertOutcome(
                    kind = BudgetAlertKind.NEAR_LIMIT,
                    periodKey = period.key,
                    spentMinor = progress.spentMinor,
                    limitMinor = progress.limitMinor,
                    fired = fired,
                )
            }

            BudgetStanding.ON_TRACK,
            BudgetStanding.ENDED,
            BudgetStanding.UPCOMING,
            -> BudgetAlertOutcome(
                kind = BudgetAlertKind.BELOW_THRESHOLD,
                periodKey = period.key,
                spentMinor = progress.spentMinor,
                limitMinor = progress.limitMinor,
            )
        }
    }
}

/**
 * T08 [DailyNotificationEvaluator] binding for budgets. The daily worker asks
 * every bound evaluator once; this one reuses [BudgetAlertEvaluator] and adds no
 * dedupe or channel logic of its own.
 */
class DailyBudgetNotificationEvaluator @Inject constructor(
    private val evaluator: BudgetAlertEvaluator,
) : DailyNotificationEvaluator {

    override suspend fun evaluate(today: LocalDate) {
        evaluator.evaluateAll(today)
    }
}
