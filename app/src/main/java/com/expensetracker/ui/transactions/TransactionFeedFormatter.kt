package com.expensetracker.ui.transactions

import com.expensetracker.domain.model.Direction
import com.expensetracker.domain.model.OutboxState
import com.expensetracker.domain.model.ParseStatus
import com.expensetracker.domain.model.TimePrecision
import com.expensetracker.domain.model.TransactionFilter
import com.expensetracker.domain.model.TransactionListItem
import com.expensetracker.domain.model.TransactionSort
import java.time.LocalDate
import java.util.UUID

/**
 * One item in the precomputed transactions feed: either a date group header or
 * a transaction row. Keys are stable so LazyColumn can keep item state.
 */
sealed interface TransactionFeedEntry {
    val key: String

    data class DateHeader(
        val date: LocalDate,
        val label: String,
    ) : TransactionFeedEntry {
        override val key: String get() = "header-$date"
    }

    data class Row(
        val display: TransactionRowDisplay,
    ) : TransactionFeedEntry {
        override val key: String get() = "row-${display.id}"
    }
}

/** The one status a feed row needs to show; synced rows show nothing. */
enum class TransactionRowStatus(val label: String?) {
    BLOCKED("Blocked"),
    REVIEW("Review"),
    PENDING("Pending"),
    NONE(null),
}

/**
 * Everything a transaction row renders, formatted once per Room emission
 * instead of during scrolling. [item] is kept whole because tapping a row
 * opens the editor with the original parsed values.
 */
data class TransactionRowDisplay(
    val id: UUID,
    val item: TransactionListItem,
    val merchant: String,
    val detail: String,
    val amount: String,
    val time: String,
    val timePrecisionInferred: Boolean,
    val status: TransactionRowStatus,
    val isCredit: Boolean,
)

/**
 * Turns one page of transactions into a feed with all display strings already
 * formatted. Pure and unit-testable.
 *
 * Date headers exist only for the date orders ([TransactionSort.NEWEST] and
 * [TransactionSort.OLDEST]); amount and merchant orders render a flat list,
 * because a repeated or out-of-date header would contradict the order. Rows
 * already carry their own date and time.
 */
object TransactionFeedFormatter {

    /** Parses below this confidence are marked "Review". */
    const val REVIEW_CONFIDENCE: Double = 0.6

    fun build(
        items: List<TransactionListItem>,
        sort: TransactionSort = TransactionSort.NEWEST,
        today: LocalDate = LocalDate.now(TransactionFilter.BANK_LOCAL_ZONE),
    ): List<TransactionFeedEntry> {
        if (items.isEmpty()) return emptyList()
        val entries = ArrayList<TransactionFeedEntry>(items.size + 8)
        if (!sort.groupsByDate) {
            items.forEach { item -> entries += TransactionFeedEntry.Row(display(item)) }
            return entries
        }
        var currentDate: LocalDate? = null
        items.forEach { item ->
            val date = item.transaction.occurredOn
            if (date != currentDate) {
                entries += TransactionFeedEntry.DateHeader(
                    date = date,
                    label = TransactionsText.headerLabel(date, today),
                )
                currentDate = date
            }
            entries += TransactionFeedEntry.Row(display(item))
        }
        return entries
    }

    private val TransactionSort.groupsByDate: Boolean
        get() = this == TransactionSort.NEWEST || this == TransactionSort.OLDEST

    fun display(item: TransactionListItem): TransactionRowDisplay {
        val transaction = item.transaction
        return TransactionRowDisplay(
            id = transaction.id,
            item = item,
            merchant = TransactionsText.merchantOrCategory(item),
            detail = TransactionsText.feedDetail(item),
            amount = TransactionsText.formatAmount(item),
            time = TransactionsText.shortTime(transaction.occurredTime, transaction.timePrecision),
            timePrecisionInferred = transaction.timePrecision != TimePrecision.EXACT,
            status = statusOf(item),
            isCredit = transaction.direction == Direction.CREDIT,
        )
    }

    /**
     * Exactly one status wins: a blocked outbox row beats a doubtful parse,
     * which beats a pending upload. Synced, clean rows show nothing.
     */
    fun statusOf(item: TransactionListItem): TransactionRowStatus {
        val transaction = item.transaction
        return when {
            item.syncState == OutboxState.BLOCKED -> TransactionRowStatus.BLOCKED
            transaction.parseStatus != ParseStatus.PARSED ||
                transaction.confidence < REVIEW_CONFIDENCE -> TransactionRowStatus.REVIEW
            item.syncState == OutboxState.PENDING -> TransactionRowStatus.PENDING
            else -> TransactionRowStatus.NONE
        }
    }
}
