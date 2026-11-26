package com.expensetracker.ingest

import com.expensetracker.notifications.NotificationCoordinator
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Notification seam for review routing. The payload contains only local ids,
 * the parsed merchant label, and an aggregate count; it has no sender, amount,
 * or raw body so it can never leak SMS content through a notification.
 */
interface ReviewEventSink {
    suspend fun onReviewAdded(event: ReviewAddedEvent)

    suspend fun onParserFailure(event: ParserFailureEvent)
}

data class ReviewAddedEvent(
    val reviewItemId: String,
    val merchantLabel: String?,
    val pendingCount: Int,
)

data class ParserFailureEvent(
    val reviewItemId: String,
    val pendingCount: Int,
)

/** Used only where notifications are deliberately absent (unit seams). */
object NoOpReviewEventSink : ReviewEventSink {
    override suspend fun onReviewAdded(event: ReviewAddedEvent) = Unit

    override suspend fun onParserFailure(event: ParserFailureEvent) = Unit
}

/**
 * Production binding: delegates to T08's coordinator, which already applies
 * per-type toggles, permission checks, dedupe, and best-effort error handling.
 */
@Singleton
class NotificationReviewEventSink @Inject constructor(
    private val coordinator: NotificationCoordinator,
) : ReviewEventSink {

    override suspend fun onReviewAdded(event: ReviewAddedEvent) {
        coordinator.notifyReviewAdded(
            reviewItemId = event.reviewItemId,
            merchantLabel = event.merchantLabel,
            pendingCount = event.pendingCount,
        )
    }

    override suspend fun onParserFailure(event: ParserFailureEvent) {
        coordinator.notifyParserFailure(
            reviewItemId = event.reviewItemId,
            pendingCount = event.pendingCount,
        )
    }
}
