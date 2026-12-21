package com.expensetracker.ui.budgets

import com.expensetracker.domain.budget.BudgetPeriod
import com.expensetracker.domain.budget.BudgetProgress
import com.expensetracker.domain.budget.BudgetStanding
import com.expensetracker.domain.model.Budget
import com.expensetracker.domain.model.BudgetPeriodType
import com.expensetracker.domain.parse.CurrencyCodes
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Static copy and deterministic formatting for the budgets surface. Pure so the
 * period labels, money strings, and standing copy are unit-testable without
 * Compose.
 */
object BudgetsText {

    const val TITLE = "Budgets"
    const val ADD = "Add budget"
    const val ACTIVE_SECTION = "Active"
    const val ENDED_SECTION = "Ended"
    const val EMPTY_TITLE = "No budgets yet"
    const val EMPTY_MESSAGE = "Set a category limit to see spending progress here."
    const val EMPTY_ACTION = "Add budget"
    const val LOAD_ERROR = "Could not read budgets."
    const val EDIT_ACTION = "Edit budget"
    const val DELETE = "Delete budget"
    const val DELETE_TITLE = "Delete this budget?"
    const val DELETE_MESSAGE = "The limit is removed. Transactions and their categories stay."
    const val DELETE_CONFIRM = "Delete"
    const val CANCEL = "Cancel"
    const val SAVE = "Save budget"
    const val SAVING = "Saving..."

    const val ADD_TITLE = "Add budget"
    const val EDIT_TITLE = "Edit budget"

    const val AMOUNT_LABEL = "Amount"
    const val CURRENCY_LABEL = "Currency"
    const val CATEGORY_LABEL = "Category"
    const val PERIOD_LABEL = "Period"
    const val INTERVAL_LABEL = "Days per period"
    const val START_LABEL = "Start date"
    const val END_LABEL = "End date"
    const val RANGE_LABEL = "Period range"
    const val RANGE_PLACEHOLDER = "Choose both dates"
    const val RANGE_SEPARATOR = " – "
    const val THRESHOLD_LABEL = "Alert threshold (%)"

    const val PICK_CATEGORY = "Choose a category"
    const val ALREADY_BUDGETED = "Already budgeted"
    const val THRESHOLD_SUPPORT = "Alerts at this percentage of the limit."
    const val WEEKLY_SUPPORT = "Repeats Monday to Sunday."
    const val MONTHLY_SUPPORT = "Repeats every calendar month."
    const val EVERY_N_SUPPORT = "Each period starts on the budget start date."
    const val FIXED_SUPPORT = "One-off range; it does not repeat."

    private val DATE_ONLY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
    private val DAY_ONLY: DateTimeFormatter = DateTimeFormatter.ofPattern("d", Locale.US)
    private val MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

    fun formatMoney(amountMinor: Long, currency: String): String {
        val exponent = CurrencyCodes.exponent(currency)
        val value = BigDecimal.valueOf(amountMinor)
            .movePointLeft(exponent)
            .setScale(exponent)
        val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = exponent
            maximumFractionDigits = exponent
        }
        return "$currency ${formatter.format(value)}"
    }

    fun periodTypeLabel(type: BudgetPeriodType): String = when (type) {
        BudgetPeriodType.WEEKLY -> "Weekly"
        BudgetPeriodType.MONTHLY -> "Monthly"
        BudgetPeriodType.EVERY_N_DAYS -> "Every N days"
        BudgetPeriodType.FIXED -> "Fixed range"
    }

    /** One line explaining how the selected period recurs. */
    fun periodSupport(type: BudgetPeriodType): String = when (type) {
        BudgetPeriodType.WEEKLY -> WEEKLY_SUPPORT
        BudgetPeriodType.MONTHLY -> MONTHLY_SUPPORT
        BudgetPeriodType.EVERY_N_DAYS -> EVERY_N_SUPPORT
        BudgetPeriodType.FIXED -> FIXED_SUPPORT
    }

    /** "Weekly · 23-29 Nov 2026" or "Monthly · November 2026". */
    fun periodLabel(budget: Budget, period: BudgetPeriod?): String {
        if (period == null) {
            return when (budget.periodType) {
                BudgetPeriodType.EVERY_N_DAYS -> "Every ${budget.intervalDays} days"
                BudgetPeriodType.FIXED -> "Fixed range"
                else -> periodTypeLabel(budget.periodType)
            }
        }
        return when (period.type) {
            BudgetPeriodType.WEEKLY ->
                "Weekly · ${shortRange(period.startDate, period.endDateInclusive)}"

            BudgetPeriodType.MONTHLY ->
                "Monthly · ${period.startDate.format(MONTH_YEAR)}"

            BudgetPeriodType.EVERY_N_DAYS ->
                "Every ${budget.intervalDays} days · " +
                    shortRange(period.startDate, period.endDateInclusive)

            BudgetPeriodType.FIXED ->
                shortRange(period.startDate, period.endDateInclusive)
        }
    }

    /** One short status sentence; the tone is chosen by the screen. */
    fun statusLabel(progress: BudgetProgress): String = when (progress.standing) {
        BudgetStanding.EXCEEDED ->
            "Over by ${formatMoney(progress.overByMinor, progress.budget.currency)}"

        BudgetStanding.NEAR_LIMIT ->
            "Near limit · ${formatMoney(progress.remainingMinor, progress.budget.currency)} left"

        BudgetStanding.ON_TRACK ->
            "${formatMoney(progress.remainingMinor, progress.budget.currency)} left"

        BudgetStanding.ENDED -> {
            val end = progress.budget.endDate
            if (end != null) "Ended ${end.format(DATE_ONLY)}" else "Ended"
        }

        BudgetStanding.UPCOMING ->
            "Starts ${progress.budget.startDate.format(DATE_ONLY)}"
    }

    fun thresholdLabel(progress: BudgetProgress): String =
        "Alert at ${progress.budget.thresholdPercent}%"

    fun creditsLabel(progress: BudgetProgress): String? =
        if (progress.creditsMinor > 0L) {
            "${formatMoney(progress.creditsMinor, progress.budget.currency)} credited this period"
        } else {
            null
        }

    /** "23-29 Nov 2026", or "28 Dec 2026 - 3 Jan 2027" across month/year. */
    fun shortRange(start: LocalDate, endInclusive: LocalDate): String = when {
        start == endInclusive -> start.format(DATE_ONLY)
        start.year == endInclusive.year && start.month == endInclusive.month ->
            "${start.format(DAY_ONLY)}-${endInclusive.format(DATE_ONLY)}"

        else -> "${start.format(DATE_ONLY)} - ${endInclusive.format(DATE_ONLY)}"
    }
}
