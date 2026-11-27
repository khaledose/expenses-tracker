package com.expensetracker.ui.transactions

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.InstrumentType
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.model.TransactionOrigin
import com.expensetracker.domain.model.TransactionSort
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
            "\"Import messages\"."
    const val EMPTY_FILTERED_STATE =
        "No transactions match the selected bank and date range."
    const val PENDING_NOTE =
        "Pending rows stay in the encrypted outbox and retry automatically when the network is available."
    const val LOAD_MORE = "Load more"
    const val LOADING_MORE = "Loading..."
    const val EDIT_ACTION = "Edit"

    const val EMPTY_TITLE = "No transactions yet"
    const val EMPTY_MESSAGE = "CIB and HSBC messages appear here automatically."
    const val EMPTY_MONTH_TITLE = "No transactions this month"
    const val EMPTY_MONTH_MESSAGE =
        "New CIB and HSBC messages appear here automatically. Import older messages from Settings."
    const val EMPTY_FILTERED_TITLE = "No matching transactions"
    const val EMPTY_FILTERED_MESSAGE =
        "Try a different wallet, category, merchant, amount, or date range."
    const val OPEN_SETTINGS = "Open settings"

    const val FILTERS_TITLE = "Filters"
    const val ALL_WALLETS = "All wallets"
    const val ALL_CATEGORIES = "All categories"
    const val ALL_MERCHANTS = "All merchants"
    const val ALL = "All"
    const val UNASSIGNED = "Unassigned"
    const val ALL_TIME = "All time"
    const val THIS_MONTH = "This month"
    const val LAST_30_DAYS = "Last 30 days"
    const val LAST_3_MONTHS = "Last 3 months"
    const val THIS_YEAR = "This year"
    const val CUSTOM_RANGE = "Custom range"
    const val CLEAR_FILTERS = "Clear filters"
    const val CLEAR_ALL = "Clear all"
    const val CLEAR_SHORT = "Clear"
    const val DONE = "Done"
    const val CLOSE = "Close"
    const val WALLET_SECTION = "Wallet"
    const val CATEGORY_SECTION = "Category"
    const val MERCHANT_SECTION = "Merchant"
    const val PERIOD_SECTION = "Period"
    const val AMOUNT_SECTION = "Amount"
    const val SYNC_SECTION = "Sync status"
    const val SORT_SECTION = "Sort"
    const val AMOUNT_EGP_NOTE = "Applies to EGP transactions."
    const val APPLY_RANGE = "Apply range"
    const val INVALID_AMOUNT = "Enter a valid amount"
    const val MAX_BELOW_MIN = "Max must be at least min"
    const val MERCHANT_SEARCH = "Search merchants"
    const val NO_MERCHANT_MATCH = "No merchants match."
    const val INVOICE_CYCLE_LABEL = "Invoice cycle"
    const val SET_BILLING_CYCLE = "Set billing cycle"
    const val FILTER_ACTION = "Filters"
    const val FILTER_ACTION_ACTIVE = "Filters, active"
    const val SYNC_NOW = "Sync now"
    const val ADD_TRANSACTION = "Add transaction"
    const val EDIT_TRANSACTION = "Edit transaction"
    const val REMOVE_WALLET_FILTER = "Remove wallet filter"
    const val REMOVE_CATEGORY_FILTER = "Remove category filter"
    const val REMOVE_MERCHANT_FILTER = "Remove merchant filter"
    const val REMOVE_AMOUNT_FILTER = "Remove amount filter"
    const val REMOVE_SYNC_FILTER = "Remove sync status filter"
    const val REMOVE_DATE_FILTER = "Remove date filter"
    const val REMOVE_INVOICE_FILTER = "Remove invoice period filter"
    const val REVIEW_BANNER_ACTION = "Open the review queue"
    const val ORIGIN_SMS = "SMS"
    const val ORIGIN_MANUAL = "Manual"
    const val KNOWN_MERCHANT_LABEL = "Known merchant category"

    private val DATE_TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.US)
    private val DATE_ONLY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
    private val DATE_LONG = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.US)
    private val TIME_ONLY = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun merchantOrCategory(item: TransactionListItem): String =
        merchantDisplayName(item) ?: categoryLabel(item)

    /**
     * The merchant alias when one is set, otherwise the raw merchant stored on
     * the transaction, otherwise the joined merchant name. Null when the row
     * has no merchant at all.
     */
    fun merchantDisplayName(item: TransactionListItem): String? =
        item.merchantAlias?.takeIf { it.isNotBlank() }
            ?: item.transaction.merchant?.takeIf { it.isNotBlank() }
            ?: item.merchantName?.takeIf { it.isNotBlank() }

    /** Short helper under the merchant field for a known mapping. */
    fun knownMerchantHint(categoryName: String): String =
        "$KNOWN_MERCHANT_LABEL · $categoryName"

    /** Joined category name when available, else the parser-enum vocabulary. */
    fun categoryLabel(item: TransactionListItem): String =
        item.categoryName?.takeIf { it.isNotBlank() }
            ?: categoryLabel(item.transaction.category)

    fun categoryLabel(category: Category): String = category.name
        .split('_')
        .joinToString(" ") { word -> word.lowercase(Locale.US) }
        .replaceFirstChar { it.uppercase(Locale.US) }

    /** "Unassigned" is a real label, never a blank cell. */
    fun profileLabel(name: String?): String =
        name?.takeIf { it.isNotBlank() } ?: UNASSIGNED

    fun originLabel(origin: TransactionOrigin): String = when (origin) {
        TransactionOrigin.SMS -> ORIGIN_SMS
        TransactionOrigin.MANUAL -> ORIGIN_MANUAL
    }

    fun directionLabel(direction: Direction): String = when (direction) {
        Direction.DEBIT -> "Expense"
        Direction.CREDIT -> "Income"
        // The editor never offers UNKNOWN; a legacy unknown row shows Expense.
        Direction.UNKNOWN -> "Expense"
    }

    /**
     * Form vocabulary: DEBIT is Expense and CREDIT is Income. UNKNOWN is only a
     * parser outcome, so the editor treats it as Expense.
     */
    fun editorDirection(direction: Direction): Direction =
        if (direction == Direction.UNKNOWN) Direction.DEBIT else direction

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

    /** Count copy for the normal This month view; the period is explicit. */
    fun defaultMonthCountLabel(count: Int): String = when (count) {
        0 -> "0 transactions this month"
        1 -> "1 transaction this month"
        else -> "$count transactions this month"
    }

    /** Clock time for a feed row, "~" prefixed when the time was inferred. */
    fun shortTime(time: LocalTime, precision: TimePrecision): String {
        val formatted = time.format(TIME_ONLY)
        return if (precision == TimePrecision.EXACT) formatted else "~$formatted"
    }

    /** Supporting line on a feed row: "Category · Profile · Origin". */
    fun feedDetail(item: TransactionListItem): String = listOf(
        categoryLabel(item),
        profileLabel(item.profileName),
        originLabel(item.transaction.origin),
    ).joinToString(" · ")

    /** One-line review banner copy, singular/plural. */
    fun reviewBannerLabel(count: Int): String = when {
        count <= 0 -> ""
        count == 1 -> "1 message needs review"
        else -> "$count messages need review"
    }

    fun walletChipLabel(name: String?): String = "$WALLET_SECTION: ${profileLabel(name)}"

    fun categoryChipLabel(name: String?): String =
        if (name.isNullOrBlank()) CATEGORY_SECTION else "$CATEGORY_SECTION: $name"

    fun merchantChipLabel(name: String?): String =
        if (name.isNullOrBlank()) MERCHANT_SECTION else "$MERCHANT_SECTION: $name"

    fun syncChipLabel(state: OutboxState?): String = when (state) {
        null -> SYNC_SECTION
        else -> "$SYNC_SECTION: ${syncLabel(state)}"
    }

    /**
     * Amount range chip, e.g. "Amount: EGP 50.00 - EGP 500.00". Formatted with
     * the same minor-unit money formatter as the feed, no float conversion.
     */
    fun amountChipLabel(minMinor: Long?, maxMinor: Long?): String {
        val min = minMinor?.let { formatAmount(it, "EGP", Direction.UNKNOWN) }
        val max = maxMinor?.let { formatAmount(it, "EGP", Direction.UNKNOWN) }
        val value = when {
            min != null && max != null -> "$min - $max"
            min != null -> "At least $min"
            max != null -> "Up to $max"
            else -> return AMOUNT_SECTION
        }
        return "$AMOUNT_SECTION: $value"
    }

    fun invoiceChipLabel(label: String): String = "Invoice period: $label"

    fun invoiceSetupMessage(profileName: String): String =
        "$profileName needs a billing cycle."

    /** Supporting line under the invoice chips, e.g. "Due 15 Dec 2026". */
    fun invoiceDueLabel(dueDate: LocalDate): String = "Due ${dueDate.format(DATE_LONG)}"

    /** Label for one feed order; also the sort menu's item text. */
    fun sortLabel(sort: TransactionSort): String = when (sort) {
        TransactionSort.NEWEST -> "Newest first"
        TransactionSort.OLDEST -> "Oldest first"
        TransactionSort.AMOUNT_DESC -> "Highest amount"
        TransactionSort.AMOUNT_ASC -> "Lowest amount"
        TransactionSort.MERCHANT_ASC -> "Merchant A–Z"
    }

    /** Date group header: Today, Yesterday, or "25 November 2026". */
    fun headerLabel(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DATE_LONG)
    }
}
