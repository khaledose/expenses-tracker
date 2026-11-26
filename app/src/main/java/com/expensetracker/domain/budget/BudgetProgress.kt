package com.expensetracker.domain.budget

import com.expensetracker.domain.model.Budget
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** How a budget is doing in its current cycle. Text always accompanies color. */
enum class BudgetStanding {
    /** Spend is under the near-limit threshold. */
    ON_TRACK,

    /** Spend crossed the budget's threshold but is still below the amount. */
    NEAR_LIMIT,

    /** Spend reached or passed the amount. Exceed wins over near. */
    EXCEEDED,

    /** A fixed budget whose range is over; it does not repeat. */
    ENDED,

    /** A fixed/every-N budget that has not started yet. */
    UPCOMING,
}

/**
 * Evaluated budget progress for one cycle. All money is minor units; the only
 * floating point is [usedFraction], a presentation ratio that never feeds a
 * stored amount.
 */
data class BudgetProgress(
    val budget: Budget,
    val period: BudgetPeriod?,
    val spentMinor: Long,
    val creditsMinor: Long,
    val thresholdMinor: Long,
    val standing: BudgetStanding,
) {
    val limitMinor: Long get() = budget.amountMinor

    /** Spend as a proportion of the limit, clamped for the progress bar. */
    val usedFraction: Float get() = ratioOf(spentMinor, limitMinor)

    /** Threshold as a proportion of the limit, clamped for the marker label. */
    val thresholdFraction: Float get() = ratioOf(thresholdMinor, limitMinor)

    /** Positive when over budget, otherwise zero. */
    val overByMinor: Long get() = (spentMinor - limitMinor).coerceAtLeast(0L)

    /** Positive when under budget, otherwise zero. */
    val remainingMinor: Long get() = (limitMinor - spentMinor).coerceAtLeast(0L)

    val isEnded: Boolean get() = standing == BudgetStanding.ENDED

    private fun ratioOf(value: Long, limit: Long): Float {
        if (limit <= 0L) return 0f
        return (value.toDouble() / limit.toDouble()).coerceIn(0.0, 1.0).toFloat()
    }
}

/** Pure budget evaluation shared by the list and the alert evaluator. */
object BudgetMath {

    /**
     * Near-limit amount rounded up to the next minor unit, so a threshold of
     * 80% on 10,000.00 is reached at exactly 8,000.00 and never a piastre late.
     * BigDecimal keeps the calculation exact for large limits.
     */
    fun thresholdMinor(limitMinor: Long, thresholdPercent: Int): Long {
        if (limitMinor <= 0L || thresholdPercent <= 0) return 0L
        return BigDecimal.valueOf(limitMinor)
            .multiply(BigDecimal.valueOf(thresholdPercent.toLong()))
            .divide(BigDecimal.valueOf(100L), 0, RoundingMode.CEILING)
            .toLong()
    }

    /**
     * D8 evaluation. Exceed wins: a budget at or over its amount is never also
     * reported as near-limit for the same cycle. Spend is supplied by the
     * caller from the debit-only, transfer/cash-withdrawal-excluded query.
     */
    fun progress(
        budget: Budget,
        today: LocalDate,
        spentMinor: Long,
        creditsMinor: Long = 0L,
    ): BudgetProgress {
        val period = BudgetPeriods.periodFor(budget, today)
        val threshold = thresholdMinor(budget.amountMinor, budget.thresholdPercent)
        val standing = when {
            BudgetPeriods.isEnded(budget, today) -> BudgetStanding.ENDED
            BudgetPeriods.isUpcoming(budget, today) -> BudgetStanding.UPCOMING
            period == null -> BudgetStanding.ENDED
            spentMinor >= budget.amountMinor -> BudgetStanding.EXCEEDED
            spentMinor >= threshold -> BudgetStanding.NEAR_LIMIT
            else -> BudgetStanding.ON_TRACK
        }
        return BudgetProgress(
            budget = budget,
            period = period,
            spentMinor = spentMinor,
            creditsMinor = creditsMinor,
            thresholdMinor = threshold,
            standing = standing,
        )
    }
}
