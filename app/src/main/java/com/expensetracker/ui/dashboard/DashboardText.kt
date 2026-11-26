package com.expensetracker.ui.dashboard

import com.expensetracker.domain.dashboard.DashboardBudgetSummary
import com.expensetracker.domain.dashboard.DashboardCategoryShare
import com.expensetracker.domain.dashboard.DashboardDateRange
import com.expensetracker.domain.dashboard.DashboardRangePreset
import com.expensetracker.domain.dashboard.DashboardTrend
import com.expensetracker.domain.dashboard.DashboardTrendBucket
import com.expensetracker.domain.dashboard.DashboardTrendGranularity
import com.expensetracker.domain.model.Profile
import com.expensetracker.domain.model.ProfileFilter
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Static copy and deterministic formatting for the Dashboard. Keeping it pure
 * makes the period labels, money strings, chart summary, and category shares
 * unit-testable without Compose or a database.
 */
object DashboardText {

    const val TITLE = "Dashboard"
    const val FILTER_ACTION = "Filters"
    const val FILTER_ACTION_ACTIVE = "Filters, active"
    const val FILTER_TITLE = "Filters"
    const val PERIOD_SECTION = "Period"
    const val PROFILE_SECTION = "Profile"
    const val CURRENCY_SECTION = "Currency"
    const val ALL_PROFILES = "All profiles"
    const val UNASSIGNED = "Unassigned"
    const val ALL_TIME = "All time"
    const val CUSTOM_RANGE = "Custom range"
    const val APPLY = "Apply"
    const val CANCEL = "Cancel"
    const val DONE = "Done"
    const val CLEAR_FILTERS = "Clear filters"

    const val TOTAL_SPEND = "Total spend"
    const val INCOME = "Income"
    const val INCOME_SUPPORT = "Credits, never subtracted from spend"
    const val D8_NOTE: String = DashboardUiState.D8_NOTE

    const val BUDGETS = "Budgets"
    const val BUDGETS_OPEN = "Open Budgets"
    const val BUDGET_ON_TRACK = "on track"
    const val BUDGET_NEAR = "near limit"
    const val BUDGET_OVER = "over"
    const val BUDGET_EMPTY = "No budgets in this currency yet. Set one in Budgets."
    const val BUDGET_NO_ACTIVE = "No active budgets in this currency."

    const val TREND_EMPTY = "No spending to chart for this period."
    const val CATEGORY_BREAKDOWN = "Category breakdown"
    const val CATEGORY_LEGEND_SUPPORT = "Top categories and their share of spending"
    const val TOP_CATEGORIES = "Top categories"
    const val OTHER = "Other"
    const val OTHER_CATEGORIES = "Other categories"

    const val EMPTY_TITLE: String = DashboardUiState.EMPTY_TITLE
    const val EMPTY_WITH_DATA_MESSAGE =
        "There is spending outside this period. Show all time to see it."
    const val EMPTY_NO_DATA_TITLE = "No spending yet"
    const val EMPTY_NO_DATA_MESSAGE =
        "Debit card spending appears here after an SMS import or manual entry. " +
            "Transfers and cash withdrawals never count."
    const val SHOW_ALL_TIME: String = DashboardUiState.SHOW_ALL_TIME

    const val LOAD_ERROR_TITLE = "Dashboard unavailable"
    const val RETRY = "Retry"
    const val LOADING = "Reading transactions…"
    const val REFRESHING = "Refreshing…"

    private val DATE_ONLY: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

    fun periodPresetLabel(preset: DashboardRangePreset): String = when (preset) {
        DashboardRangePreset.THIS_MONTH -> "This month"
        DashboardRangePreset.LAST_MONTH -> "Last month"
        DashboardRangePreset.LAST_30_DAYS -> "Last 30 days"
        DashboardRangePreset.THIS_YEAR -> "This year"
        DashboardRangePreset.ALL_TIME -> ALL_TIME
        DashboardRangePreset.CUSTOM -> CUSTOM_RANGE
    }

    fun dateLabel(date: LocalDate): String = date.format(DATE_ONLY)

    /** Full-date period label; never a bare day number. */
    fun rangeLabel(range: DashboardDateRange): String {
        val from = range.from
        val to = range.toInclusive
        return when {
            from == null && to == null -> ALL_TIME
            from != null && to == null -> "From ${dateLabel(from)}"
            from == null && to != null -> "Until ${dateLabel(to)}"
            from == to -> dateLabel(from!!)
            else -> "${dateLabel(from!!)} – ${dateLabel(to!!)}"
        }
    }

    /** The chip names the preset, or the exact dates for a custom window. */
    fun periodChipLabel(
        preset: DashboardRangePreset,
        range: DashboardDateRange,
    ): String = if (preset == DashboardRangePreset.CUSTOM) {
        rangeLabel(range)
    } else {
        periodPresetLabel(preset)
    }

    fun profileChipLabel(
        filter: ProfileFilter,
        profiles: List<Profile>,
    ): String? = when (filter) {
        ProfileFilter.All -> null
        ProfileFilter.Unassigned -> UNASSIGNED
        is ProfileFilter.Selected -> profiles
            .firstOrNull { it.id == filter.profileId }
            ?.name
            // A deleted/merged profile still needs a truthful chip; never call
            // it Unassigned.
            ?: PROFILE_SECTION
    }

    fun debitCountLabel(count: Int): String = when (count) {
        1 -> "1 debit transaction"
        else -> "$count debit transactions"
    }

    fun transactionCountLabel(count: Int): String = when (count) {
        1 -> "1 transaction"
        else -> "$count transactions"
    }

    fun formatMoney(amountMinor: Long, currency: String): String {
        val exponent = com.expensetracker.domain.parse.CurrencyCodes.exponent(currency)
        val value = BigDecimal.valueOf(amountMinor)
            .movePointLeft(exponent)
            .setScale(exponent)
        val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = exponent
            maximumFractionDigits = exponent
        }
        return "$currency ${formatter.format(value)}"
    }

    /**
     * Compact Y-axis label. The chart header states the currency in full, so a
     * short value keeps the axis readable at font scale 1.3.
     */
    fun axisAmount(amountMinor: Long, currency: String): String {
        val exponent = com.expensetracker.domain.parse.CurrencyCodes.exponent(currency)
        val whole = BigDecimal.valueOf(amountMinor).movePointLeft(exponent)
        val absolute = whole.abs()
        return when {
            absolute >= BigDecimal(1_000_000) ->
                "${whole.divide(BigDecimal(1_000_000)).setScale(1, java.math.RoundingMode.HALF_UP)}m"

            absolute >= BigDecimal(1_000) ->
                "${whole.divide(BigDecimal(1_000)).setScale(1, java.math.RoundingMode.HALF_UP)}k"

            else -> whole.setScale(0, java.math.RoundingMode.HALF_UP).toPlainString()
        }
    }

    fun shareLabel(share: Float, spendMinor: Long): String {
        val percent = (share.coerceIn(0f, 1f) * 100f).roundToInt()
        return when {
            percent <= 0 && spendMinor > 0L -> "<1%"
            else -> "$percent%"
        }
    }

    fun trendTitle(granularity: DashboardTrendGranularity): String =
        when (granularity) {
            DashboardTrendGranularity.DAILY -> "Daily trend"
            DashboardTrendGranularity.WEEKLY -> "Weekly trend"
            DashboardTrendGranularity.MONTHLY -> "Monthly trend"
        }

    /**
     * Accessible trend summary. It names the bucket size, the full-date span,
     * the total, and the peak bucket so the chart is useful without seeing the
     * bars or distinguishing their color.
     */
    fun trendSummary(trend: DashboardTrend, currency: String): String {
        if (trend.isEmpty) return TREND_EMPTY
        val first = trend.buckets.first()
        val last = trend.buckets.last()
        val total = trend.buckets.sumOf { it.spendMinor }
        val peak = trend.buckets.maxByOrNull { it.spendMinor } ?: return TREND_EMPTY
        val unit = when (trend.granularity) {
            DashboardTrendGranularity.DAILY -> "Daily"
            DashboardTrendGranularity.WEEKLY -> "Weekly"
            DashboardTrendGranularity.MONTHLY -> "Monthly"
        }
        return "$unit spending from ${dateLabel(first.start)} to ${dateLabel(last.endInclusive)}. " +
            "Total ${formatMoney(total, currency)}. " +
            "Peak ${dateLabel(peak.start)} at ${formatMoney(peak.spendMinor, currency)}."
    }

    /** Three evenly spaced bucket labels keep a crowded axis readable. */
    fun axisLabels(buckets: List<DashboardTrendBucket>): List<String> {
        if (buckets.isEmpty()) return emptyList()
        if (buckets.size <= 3) return buckets.map { it.label }
        val middle = buckets[buckets.lastIndex / 2]
        return listOf(buckets.first().label, middle.label, buckets.last().label)
    }

    /** One band segment: a top category or the aggregated remainder. */
    data class BandSegment(
        val key: String,
        val name: String,
        val spendMinor: Long,
        val count: Int,
        val share: Float,
        val colorHex: String?,
        val isOther: Boolean,
    )

    /**
     * The top five categories plus an "Other" segment for the rest, so the band
     * always accounts for the whole selected period. The legend repeats every
     * name and amount, never relying on the segment color.
     */
    fun bandSegments(
        categories: List<DashboardCategoryShare>,
        limit: Int = 5,
    ): List<BandSegment> {
        val top = categories.take(limit.coerceAtLeast(0))
        val rest = categories.drop(top.size)
        val segments = top.map { share ->
            BandSegment(
                key = share.key,
                name = share.name,
                spendMinor = share.spendMinor,
                count = share.count,
                share = share.share,
                colorHex = share.color,
                isOther = false,
            )
        }
        if (rest.isEmpty()) return segments
        val otherSpend = rest.sumOf { it.spendMinor }
        val otherCount = rest.sumOf { it.count }
        val otherShare = rest.sumOf { it.share.toDouble() }.toFloat()
        val label = if (top.any { it.name.equals(OTHER, ignoreCase = true) }) {
            OTHER_CATEGORIES
        } else {
            OTHER
        }
        return segments + BandSegment(
            key = "band_other",
            name = label,
            spendMinor = otherSpend,
            count = otherCount,
            share = otherShare,
            colorHex = null,
            isOther = true,
        )
    }

    fun budgetCountsLabel(summary: DashboardBudgetSummary): String {
        if (summary.isEmpty) return BUDGET_EMPTY
        if (summary.activeCount == 0) return BUDGET_NO_ACTIVE
        return "${summary.onTrackCount} ${BUDGET_ON_TRACK} · " +
            "${summary.nearLimitCount} ${BUDGET_NEAR} · " +
            "${summary.exceededCount} ${BUDGET_OVER}"
    }

    fun budgetTotalsLabel(summary: DashboardBudgetSummary): String =
        "${formatMoney(summary.totalSpentMinor, summary.currency)} spent of " +
            formatMoney(summary.totalLimitMinor, summary.currency)
}
