package com.expensetracker.ui.review

import com.expensetracker.data.repository.ReviewDetail
import com.expensetracker.data.repository.ReviewQueueEntry
import com.expensetracker.domain.model.ReviewReason
import com.expensetracker.domain.model.TransactionFilter
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Static copy and deterministic formatting for the review queue. Pure so the
 * labels can be unit-tested without Compose.
 *
 * There is deliberately no helper that returns SMS text: the body is rendered
 * only inside [ReviewDetailScreen] from [ReviewDetail.body].
 */
object ReviewText {

    const val QUEUE_TITLE = "Review queue"
    const val DETAIL_TITLE = "Review message"

    const val EMPTY_TITLE = "Nothing to review"
    const val EMPTY_MESSAGE =
        "Low-confidence and failed parses appear here. Approve one to add it to " +
            "your transactions."

    const val MISSING_TITLE = "Review item not found"
    const val MISSING_MESSAGE = "It may already have been approved or rejected."

    const val ORIGINAL_MESSAGE = "Original message"
    const val TRANSACTION_DETAILS = "Transaction details"
    const val REJECT = "Reject"
    const val APPROVE = "Approve"
    const val APPROVING = "Approving..."
    const val REJECT_DIALOG_TITLE = "Reject this message?"
    const val REJECT_DIALOG_MESSAGE =
        "The message and its review item will be deleted permanently. " +
            "Rejected messages cannot be viewed or restored."
    const val REJECT_CONFIRM = "Reject message"
    const val CANCEL = "Cancel"
    const val LOW_CONFIDENCE_HINT =
        "The parser was not confident enough to save this as a transaction. " +
            "Check the fields and approve, or reject the message."
    const val PARSE_FAILURE_HINT =
        "The parser could not read a transaction from this message. Fill in the " +
            "details and approve, or reject the message."

    const val SAVED = "Transaction added and queued for sync."
    const val ALREADY_APPROVED = "This message was already approved."
    const val REJECTED = "Message rejected and removed."
    const val MISSING_NOTICE = "This review item no longer exists."
    const val APPROVE_FAILED = "Could not approve this message."
    const val REJECT_FAILED = "Could not reject this message."

    private val DATE_TIME: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.US)

    fun queueCountLabel(count: Int): String = when {
        count == 0 -> "No messages waiting"
        count == 1 -> "1 message needs review"
        else -> "$count messages need review"
    }

    fun reasonLabel(reason: ReviewReason): String = when (reason) {
        ReviewReason.LOW_CONFIDENCE -> "Low confidence"
        ReviewReason.PARSE_FAILURE -> "Parse failure"
    }

    fun confidenceLabel(confidence: Double): String {
        val safe = if (confidence.isNaN()) 0.0 else confidence.coerceIn(0.0, 1.0)
        return "${(safe * 100).roundToInt()}% confidence"
    }

    fun receivedLabel(entry: ReviewQueueEntry): String =
        entry.receivedAt.atZone(TransactionFilter.BANK_LOCAL_ZONE).format(DATE_TIME)
}
