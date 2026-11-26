package com.expensetracker.ui.transactions

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.parse.CurrencyCodes
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Static copy and deterministic formatting for the transactions page. Pure so
 * the money, date, and status labels can be unit-tested without Compose.
 */
object TransactionsText {

    const val TITLE = "Transactions"
    const val SUBTITLE = "Parsed bank messages and their sync status"

    const val EMPTY_STATE =
        "No parsed transactions match here yet. New CIB or HSBC messages are processed " +
            "automatically. To parse older inbox messages, open Settings and choose " +
            "\"Import existing messages\"."
    const val EMPTY_FILTERED_STATE =
        "No transactions match the selected bank and date range."
    const val PENDING_NOTE =
        "Pending rows stay in the encrypted outbox and retry automatically when the network is available."
    const val LOAD_MORE = "Load more"
    const val LOADING_MORE = "Loading..."
    const val EDIT_ACTION = "Edit"

    const val EMPTY_TITLE = "No transactions yet"
    const val EMPTY_MESSAGE = "CIB and HSBC messages appear here automatically."
    const val EMPTY_FILTERED_TITLE = "No matching transactions"
    const val EMPTY_FILTERED_MESSAGE = "Try a different bank or date range."
    const val OPEN_SETTINGS = "Open settings"

    const val FILTERS_TITLE = "Filters"
    const val ALL_BANKS = "All banks"
    const val ALL_TIME = "All time"
    const val THIS_MONTH = "This month"
    const val LAST_30_DAYS = "Last 30 days"
    const val THIS_YEAR = "This year"
    const val CUSTOM_RANGE = "Custom range"
    const val CLEAR_FILTERS = "Clear filters"
    const val CLEAR_ALL = "Clear all"
    const val CLEAR_SHORT = "Clear"
    const val DONE = "Done"
    const val BANK_SECTION = "Bank"
    const val PERIOD_SECTION = "Period"
    const val FILTER_ACTION = "Filters"
    const val FILTER_ACTION_ACTIVE = "Filters, active"
    const val SYNC_NOW = "Sync now"
    const val EDIT_TRANSACTION = "Edit transaction"
    const val REMOVE_BANK_FILTER = "Remove bank filter"
    const val REMOVE_DATE_FILTER = "Remove date filter"

    private val DATE_TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.US)
    private val DATE_ONLY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
    private val DATE_LONG = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.US)
    private val TIME_ONLY = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun merchantOrCategory(item: TransactionListItem): String =
        item.transaction.merchant?.takeIf { it.isNotBlank() }
            ?: categoryLabel(item.transaction.category)

    fun categoryLabel(category: Category): String = category.name
        .split('_')
        .joinToString(" ") { word -> word.lowercase(Locale.US) }
        .replaceFirstChar { it.uppercase(Locale.US) }

    fun directionLabel(direction: Direction): String = when (direction) {
        Direction.DEBIT -> "Debit"
        Direction.CREDIT -> "Credit"
        Direction.UNKNOWN -> "Unknown"
    }

    fun instrumentTypeLabel(type: InstrumentType): String = when (type) {
        InstrumentType.CREDIT_CARD -> "Credit card"
        InstrumentType.DEBIT_CARD -> "Debit card"
        InstrumentType.ACCOUNT -> "Account"
    }

    fun formatAmount(item: TransactionListItem): String =
        formatAmount(
            amountMinor = item.transaction.amountMinor,
            currency = item.transaction.currency,
            direction = item.transaction.direction,
        )

    fun formatAmount(
        amountMinor: Long,
        currency: String,
        direction: Direction,
    ): String {
        val exponent = CurrencyCodes.exponent(currency)
        val value = BigDecimal.valueOf(amountMinor)
            .movePointLeft(exponent)
            .setScale(exponent)
        val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = exponent
            maximumFractionDigits = exponent
        }
        val sign = when (direction) {
            Direction.DEBIT -> "-"
            Direction.CREDIT -> "+"
            Direction.UNKNOWN -> ""
        }
        return "$sign$currency ${formatter.format(value)}"
    }

    fun dateTime(item: TransactionListItem): String =
        item.transaction.occurredOn
            .atTime(item.transaction.occurredTime)
            .format(DATE_TIME)

    fun timeNote(precision: TimePrecision): String? = when (precision) {
        TimePrecision.EXACT -> null
        TimePrecision.RECEIVED_TIME -> "time from SMS receipt"
        TimePrecision.RECEIVED_TIMESTAMP -> "timestamp from SMS receipt"
    }

    fun instrument(item: TransactionListItem): String {
        val type = instrumentTypeLabel(item.transaction.instrumentType)
        val last4 = item.transaction.instrumentLast4
        return if (last4 != null) "$type ****$last4" else type
    }

    fun syncLabel(state: OutboxState?): String = when (state) {
        OutboxState.PENDING -> "Pending"
        OutboxState.SYNCED -> "Synced"
        OutboxState.BLOCKED -> "Blocked"
        null -> "Not queued"
    }

    fun parseLabel(status: ParseStatus): String = when (status) {
        ParseStatus.PARSED -> "Parsed"
        ParseStatus.PARTIAL -> "Partial"
        ParseStatus.FAILED -> "Failed"
    }

    fun confidenceLabel(confidence: Double): String {
        val safe = if (confidence.isNaN()) 0.0 else confidence.coerceIn(0.0, 1.0)
        return "${(safe * 100).roundToInt()}%"
    }

    /** "Showing 50 of 412" until the user reaches the end. */
    fun showingLabel(shown: Int, total: Int): String = when {
        total == 0 -> "No transactions"
        shown >= total -> "Showing all $total transaction(s)"
        else -> "Showing $shown of $total transaction(s)"
    }

    fun dateRangeLabel(from: LocalDate?, toInclusive: LocalDate?): String = when {
        from == null && toInclusive == null -> ALL_TIME
        from != null && toInclusive != null && from == toInclusive ->
            from.format(DATE_ONLY)

        from != null && toInclusive != null ->
            "${from.format(DATE_ONLY)} - ${toInclusive.format(DATE_ONLY)}"

        from != null -> "From ${from.format(DATE_ONLY)}"
        else -> "Until ${requireNotNull(toInclusive).format(DATE_ONLY)}"
    }

    /**
     * "31 transactions", "1 transaction", or an empty-state label. A filtered
     * zero says "No matches" so it does not contradict the empty-state panel.
     */
    fun countLabel(count: Int, filtered: Boolean = false): String = when {
        count == 0 -> if (filtered) "No matches" else "No transactions"
        count == 1 -> "1 transaction"
        else -> "$count transactions"
    }

    /** Clock time for a feed row, "~" prefixed when the time was inferred. */
    fun shortTime(time: LocalTime, precision: TimePrecision): String {
        val formatted = time.format(TIME_ONLY)
        return if (precision == TimePrecision.EXACT) formatted else "~$formatted"
    }

    /** Supporting line on a feed row: "Category · Instrument". */
    fun feedDetail(item: TransactionListItem): String =
        "${categoryLabel(item.transaction.category)} · ${instrument(item)}"

    /** Date group header: Today, Yesterday, or "25 November 2026". */
    fun headerLabel(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DATE_LONG)
    }
}
